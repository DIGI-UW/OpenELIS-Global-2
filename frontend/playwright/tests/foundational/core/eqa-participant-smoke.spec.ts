import { test, expect, type Page } from "../../../helpers/test-base";
import {
  SHORT_TIMEOUT,
  UI_TIMEOUT,
  LONG_TIMEOUT,
  NAV_TIMEOUT,
} from "../../../helpers/timeouts";
import {
  seedParticipantCycle,
  ParticipantCycleSeed,
} from "../../../helpers/seed-eqa-data";
import { enterResults, validateResults } from "../../../helpers/seed-tat-data";
import { chooseCarbonOption } from "../../../helpers/carbon-select";
import {
  acceptanceMode,
  prepareAndRelease,
} from "../../../helpers/prepare-and-release";

/**
 * EQA participant lane smoke (OGC-613).
 *
 * The lab is enrolled in a scheme with a PLANNED cycle (seeded). The spec
 * drives the participant-facing surfaces end to end:
 *
 *   My Cycles (Planned) → a new order with the EQA box (scheme, cycle,
 *   panel receipt, which flips the cycle to Panel received in the same
 *   transaction) → Prepare Samples and release (OGC-1239: the retired Add
 *   Order created the sample at once) → results entered + validated (REST,
 *   mirroring the UI save; the result-entry UI itself is covered by other
 *   foundational specs) →
 *   live progress 1 / 1 → the scheduler's sweep readies the cycle →
 *   "Review & submit" in the UI → Submitted.
 *
 * The PANEL_RECEIVED → TESTING → READY_TO_SUBMIT walk is the scheduler's
 * sweep (EQADeadlineAlertScheduler), which also bridges each validated
 * analysis into the cycle's own result rows — the rows Review & submit
 * sends. A stand-in transition would leave nothing to send, so the spec
 * waits for the real sweep; the E2E stack runs it every ten seconds rather
 * than the production five minutes.
 */

const RUN = Date.now().toString(36);

const escapeRegExp = (text: string) =>
  text.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");

/**
 * Picks the first sample type, among the common ones, that offers an orderable
 * test on Enter Order, and ticks its first test. Not every type has tests on
 * every deployment (Skin has none).
 */
async function chooseFirstOrderableTest(page: Page) {
  const section = page.getByTestId("order-sample-test-section");
  const sampleType = section.getByRole("combobox", { name: /^Sample Type/ });
  const firstTest = section.locator('label[for^="test-0-"]').first();
  for (const typeName of ["Serum", "Plasma", "Whole Blood", "Urine"]) {
    await chooseCarbonOption(sampleType, typeName);
    try {
      await expect(firstTest).toBeVisible({ timeout: SHORT_TIMEOUT });
      await firstTest.click();
      return;
    } catch {
      // this type offers no tests on this deployment: try the next
    }
  }
  throw new Error("No probed sample type offers an orderable test");
}

/** Two sweeps plus the reloads between them, at the E2E stack's cadence. */
const SWEEP_TIMEOUT = 2 * LONG_TIMEOUT;

let seed: ParticipantCycleSeed;
/** The order the laboratory creates, validated and reviewed later by someone
 * who holds the privileges for it. */
let accession = "";

// Serial, and split by who is signed in. The second test reviews the results
// the first one produced, so they are one journey deliberately expressed as
// two sessions rather than two independent tests.
test.describe.serial("EQA participant lane", () => {
  test.beforeAll(() => {
    seed = seedParticipantCycle(RUN);
  });

  test.afterAll(() => {
    seed?.restore();
  });

  test.describe("as the participating laboratory", () => {
    // A bench user, not an administrator. Everything below is work a real
    // laboratory does for itself, and running it as an administrator would
    // hide any permission it actually lacks.
    test.use({ storageState: "playwright/.auth/participant.json" });

    test("a planned cycle is received through a new order, tested and reported", async ({
      page,
    }) => {
      test.setTimeout(240_000);
      const mode = await acceptanceMode(page);
      test.skip(
        mode === "MANDATORY",
        "a mandatory acceptance checklist needs answers this walk does not give",
      );
      const row = () => page.getByTestId(`cycle-row-${seed.cycleId}`);

      await test.step("My Cycles shows the planned cycle", async () => {
        await page.goto("/qa/eqa/my-cycles", { timeout: NAV_TIMEOUT });
        await expect(
          page.getByRole("heading", { name: "My EQA Cycles" }),
        ).toBeVisible({ timeout: UI_TIMEOUT });
        for (const tile of [
          "kpi-active",
          "kpi-ready",
          "kpi-awaiting",
          "kpi-nce",
        ]) {
          await expect(page.getByTestId(tile)).toBeVisible();
        }
        await expect(row()).toBeVisible({ timeout: UI_TIMEOUT });
        await expect(row().getByText("Planned")).toBeVisible();

        await row().click();
        const expanded = page.getByTestId(`cycle-expanded-${seed.cycleId}`);
        const receive = expanded.getByRole("button", {
          name: "Receive panel: open a new order",
        });
        await expect(receive).toBeVisible();
        await receive.click();
      });

      await test.step("a new order records the panel receipt", async () => {
        await expect(page).toHaveURL(
          new RegExp(
            `/order/clinical/enter\\?eqa=true&cycleId=${seed.cycleId}$`,
          ),
          { timeout: UI_TIMEOUT },
        );
        // The link arms the EQA box and picks the cycle and the enrollment
        // whose scheme runs it, so a user arriving from "Receive panel" fills
        // in only the receipt itself. The cycle id and this run's own scheme
        // name are asserted, not just that the controls are filled: any other
        // cycle or enrollment landing here would pass a weaker check.
        await expect(page.locator("#isEQASample")).toBeChecked({
          timeout: UI_TIMEOUT,
        });
        await expect(page.locator("select#eqaCycleId")).toHaveValue(
          seed.cycleId,
          { timeout: UI_TIMEOUT },
        );
        await expect(page.locator("#eqaProgramId")).toHaveValue(
          new RegExp(`^${escapeRegExp(seed.programName)}`),
        );
        await page.locator("#eqaProviderSampleId").fill(`PS-${RUN}`);
        // A scheme and a cycle being chosen is what reveals the receipt.
        await expect(
          page
            .getByTestId("eqa-receipt")
            .getByRole("heading", { name: "Panel Receipt" }),
        ).toBeVisible();
        await page.locator("#eqaReceivedTempC").fill("22");

        // A sample type that offers tests, first test on offer: which test it
        // is does not matter, only that the order carries one analysis.
        await chooseFirstOrderableTest(page);

        const labNumber = page.locator("#labNumber");
        await expect(labNumber).not.toHaveValue("", { timeout: UI_TIMEOUT });
        accession = (await labNumber.inputValue()).trim();
        const saved = page.waitForResponse(
          (response) =>
            response.url().includes("/rest/SamplePatientEntry") &&
            response.request().method() === "POST",
          { timeout: LONG_TIMEOUT },
        );
        await page
          .getByRole("button", { name: "Save and exit", exact: true })
          .click();
        expect((await saved).status()).toBe(200);
        await expect(page.locator("tr.order-highlighted")).toContainText(
          accession,
          { timeout: LONG_TIMEOUT },
        );
      });

      await test.step("the panel sample is prepared and released for testing", async () => {
        await page
          .locator("tr.order-highlighted")
          .getByRole("button", { name: "Continue" })
          .click();
        await prepareAndRelease(page, mode);
      });

      await test.step("receipt flipped the cycle to Panel received", async () => {
        await page.goto("/qa/eqa/my-cycles", { timeout: NAV_TIMEOUT });
        await expect(row()).toBeVisible({ timeout: UI_TIMEOUT });
        await expect(row().getByText("Panel received")).toBeVisible();
        await expect(row().getByText("0 / 1")).toBeVisible();
      });

      await test.step("the laboratory enters its results", async () => {
        // A bench user can't validate (401), so the results stay awaiting
        // validation, which counts as entered.
        await enterResults(page, accession);
        await page.reload({ timeout: NAV_TIMEOUT });
        await expect(row()).toBeVisible({ timeout: UI_TIMEOUT });
        await expect(row().getByText("1 / 1")).toBeVisible();
        await row().click();
        await expect(
          page
            .getByTestId(`cycle-expanded-${seed.cycleId}`)
            .getByText("Entered", { exact: true }),
        ).toBeVisible();
      });
    });
  });

  test.describe("as a user who may validate and submit", () => {
    // Two privileges the bench roles do not carry, both established by
    // running the phase above as a real laboratory user: result validation
    // answers 401, and the cycle transition behind "Review & submit" answers
    // 403 because it requires the manage-EQA permission. Whether a
    // participating laboratory should be able to submit its own cycle is a
    // question for the product — it is reported with this branch — but the
    // handoff is real either way, so this phase runs as someone who holds
    // both. Asserting the refusals instead would pin today's behaviour in
    // place.
    test("validation marks the sample validated and the review gate submits", async ({
      page,
    }) => {
      test.setTimeout(180_000);
      test.skip(!accession, "the laboratory phase did not create an order");
      const row = () => page.getByTestId(`cycle-row-${seed.cycleId}`);

      await test.step("validated results show as validated", async () => {
        // Load a page first: the REST helpers read the session token from the
        // app's own storage, which a blank tab does not have.
        await page.goto("/qa/eqa/my-cycles", { timeout: NAV_TIMEOUT });
        await validateResults(page, accession);
        await page.reload({ timeout: NAV_TIMEOUT });
        await expect(row()).toBeVisible({ timeout: UI_TIMEOUT });
        await expect(row().getByText("1 / 1")).toBeVisible();
        await row().click();
        await expect(
          page
            .getByTestId(`cycle-expanded-${seed.cycleId}`)
            .getByTitle("Validated", { exact: true }),
        ).toBeVisible();
      });

      await test.step("the sweep bridges the validated result and readies the cycle", async () => {
        // Nothing else creates the rows Review & submit sends, so this is the
        // real scheduler at the E2E stack's ten-second cadence
        // (ORG_OPENELISGLOBAL_EQA_ALERT_POLL_FREQUENCY in
        // build.docker-compose.yml). The page reads the status on load only.
        await expect(async () => {
          await page.reload({ timeout: NAV_TIMEOUT });
          await expect(row().getByText("Ready to submit")).toBeVisible({
            timeout: SHORT_TIMEOUT,
          });
        }).toPass({ timeout: SWEEP_TIMEOUT, intervals: [SHORT_TIMEOUT] });
      });

      await test.step("Review & submit moves the cycle to Submitted", async () => {
        await row().click();
        const expanded = page.getByTestId(`cycle-expanded-${seed.cycleId}`);
        await expect(
          expanded.getByText("Pre-submission summary"),
        ).toBeVisible();
        await expanded.getByRole("button", { name: "Review & submit" }).click();
        await expect(
          page
            .getByText("Cycle submitted to provider — awaiting scores.")
            .first(),
        ).toBeVisible({ timeout: UI_TIMEOUT });
        // A submitted cycle leaves the default Active bucket — flip the filter
        // to see it land in Awaiting scores.
        await page
          .locator("select#cycle-bucket-filter")
          .selectOption({ value: "awaiting" });
        await expect(row().getByText("Submitted", { exact: true })).toBeVisible(
          {
            timeout: SHORT_TIMEOUT,
          },
        );
      });
    });
  });
});
