import { test, expect, Locator, Page } from "../../../helpers/test-base";
import { SiteInformationPage } from "../../../fixtures/esig-admin";
import { createSampleOrder } from "../../../helpers/seed-tat-data";
import {
  LONG_TIMEOUT,
  NAV_TIMEOUT,
  UI_TIMEOUT,
} from "../../../helpers/timeouts";

/**
 * Save all on the unified Results page: one control saves every
 * row changed on the page, each through the prompts its own Save asks, a row
 * that is not saved keeps its value and says why, leaving with changed rows
 * unsaved warns, and with electronic signatures on one ceremony signs every
 * row with a signature of its own.
 *
 * Two numeric tests on one order, each normal 20 to 80, valid 0 to 100, critical
 * < 10 or > 90.
 */

const API = "/api/OpenELIS-Global";
const CATALOG = `${API}/rest/test-catalog`;
const SERUM_SAMPLE_TYPE_ID = "2";
const PASSWORD = process.env.TEST_PASS || "adminADMIN!";
const USERNAME = process.env.TEST_USER || "admin";

async function createRangedTest(page: Page, name: string): Promise<string> {
  const result = await page.evaluate(
    async ({ catalog, name, sampleTypeId }) => {
      const headers = {
        "Content-Type": "application/json",
        "X-CSRF-Token": localStorage.getItem("CSRF") || "",
      };
      const call = (url: string, method: string, body?: unknown) =>
        fetch(url, {
          method,
          credentials: "include",
          headers,
          body: body === undefined ? undefined : JSON.stringify(body),
        });
      const labUnits = await (await call(`${catalog}/lab-units`, "GET")).json();
      const created = await call(`${catalog}/tests`, "POST", {
        name,
        reportingName: name,
        code: name.replace(/\W/g, "").slice(-12),
        labUnitId: Array.isArray(labUnits) && labUnits[0]?.id,
        sampleTypeIds: [sampleTypeId],
        domain: "CLINICAL",
        orderable: true,
      });
      if (!created.ok) {
        return { error: `create ${created.status}` };
      }
      const testId = (await created.json()).testId as string;
      const configured = await call(
        `${catalog}/tests/${testId}/sample-results`,
        "PUT",
        {
          testId,
          components: [
            {
              code: "PRIMARY",
              label: name,
              displayOrder: 0,
              resultType: "N",
              isPrimary: true,
              showOnReport: true,
              interpretations: [],
              options: [],
            },
          ],
        },
      );
      if (!configured.ok) {
        return { error: `sample-results ${configured.status}` };
      }
      const components = await configured.json();
      const ranges = await call(`${catalog}/tests/${testId}/ranges`, "PUT", {
        testId,
        ranges: [
          {
            componentId: components.components[0].id,
            gender: null,
            minAge: 0,
            maxAge: null,
            lowNormal: 20,
            highNormal: 80,
            lowCritical: 10,
            highCritical: 90,
            lowValid: 0,
            highValid: 100,
          },
        ],
      });
      if (!ranges.ok) {
        return { error: `ranges ${ranges.status}` };
      }
      const activated = await call(
        `${catalog}/tests/${testId}/activate`,
        "POST",
        {},
      );
      return activated.ok
        ? { testId }
        : { error: `activate ${activated.status}` };
    },
    { catalog: CATALOG, name, sampleTypeId: SERUM_SAMPLE_TYPE_ID },
  );
  expect(result.error, `${name} setup must succeed`).toBeUndefined();
  return result.testId as string;
}

/** An order holding two fresh ranged tests, opened on the Results page. */
async function openTwoRowOrder(page: Page) {
  await page.goto("/", { waitUntil: "domcontentloaded" });
  const stamp = Date.now().toString().slice(-8);
  const names = [`Save all A ${stamp}`, `Save all B ${stamp}`];
  const testIds = [
    await createRangedTest(page, names[0]),
    await createRangedTest(page, names[1]),
  ];
  const now = new Date();
  const pad = (n: number) => String(n).padStart(2, "0");
  const accession = await createSampleOrder(page, {
    labNo: "",
    receivedDate: `${now.getUTCFullYear()}-${pad(now.getUTCMonth() + 1)}-${pad(now.getUTCDate())}`,
    receivedTime: `${pad(now.getUTCHours())}:${pad(now.getUTCMinutes())}`,
    sampleTypeId: SERUM_SAMPLE_TYPE_ID,
    testIds: testIds.join(","),
  });
  await page.goto(`/Results?accessionNumber=${encodeURIComponent(accession)}`, {
    waitUntil: "domcontentloaded",
  });
  const main = page.getByRole("main");
  const rows = names.map((name) =>
    main.getByRole("row").filter({ hasText: name }).first(),
  );
  await expect(rows[0]).toBeVisible({ timeout: NAV_TIMEOUT });
  await expect(rows[1]).toBeVisible({ timeout: NAV_TIMEOUT });
  return {
    accession,
    names,
    rows,
    inputs: rows.map((row) => row.locator('input[id^="unifiedResultValue-"]')),
    saveAll: main.getByTestId("save-all"),
  };
}

async function setEsig(page: Page, on: boolean) {
  const siteInfo = new SiteInformationPage(page);
  await siteInfo.goto();
  await siteInfo.setBooleanSetting("electronicSignatureEnabled", on);
}

async function esigWasOn(page: Page): Promise<boolean> {
  const response = await page.request.get(`${API}/rest/esig/enabled`);
  return Boolean((await response.json()).enabled);
}

/**
 * Opens the Save all signature ceremony, certifies the user if asked, and
 * returns the rows it lists for signing.
 */
async function openCeremony(page: Page, saveAll: Locator) {
  await saveAll.click();
  const dialog = page.getByRole("dialog");
  await expect(dialog).toBeVisible({ timeout: UI_TIMEOUT });
  const certification = dialog.locator(
    'label[for="certification-acknowledgement"]',
  );
  await expect(
    dialog
      .locator(
        'label[for="certification-acknowledgement"], #signature-password',
      )
      .first(),
  ).toBeVisible({ timeout: UI_TIMEOUT });
  if ((await certification.count()) > 0) {
    await certification.click();
    await dialog.locator('input[type="password"]').fill(PASSWORD);
    await dialog.getByRole("button", { name: /certify|continue/i }).click();
  }
  return {
    dialog,
    listed: page.getByTestId("esig-results").getByRole("listitem"),
  };
}

/** Signs the open ceremony with the test user's password. */
async function signCeremony(page: Page, dialog: Locator) {
  const username = dialog.locator("#signature-username");
  if ((await username.count()) > 0) {
    await username.fill(USERNAME);
  }
  await page.locator("#signature-password").fill(PASSWORD);
  const signed = page.waitForResponse(
    (response) => response.url().includes("/rest/esig/sign-results"),
    { timeout: LONG_TIMEOUT },
  );
  await dialog.getByRole("button", { name: /^sign$/i }).click();
  await signed;
}

async function authoredSignatures(page: Page, analysisId: string) {
  const response = await page.request.get(
    `${API}/rest/esig/signatures?recordType=RESULT&recordId=${analysisId}`,
  );
  const signatures = await response.json();
  return signatures.filter(
    (signature: { signatureMeaning: string }) =>
      signature.signatureMeaning === "AUTHORED",
  );
}

test.describe("OGC-1766: Save all on the unified Results page", () => {
  test.describe.configure({ timeout: 300_000 });
  let esigBefore = false;

  test.beforeEach(async ({ page }) => {
    esigBefore = await esigWasOn(page);
  });

  test.afterEach(async ({ page }) => {
    if ((await esigWasOn(page)) !== esigBefore) {
      await setEsig(page, esigBefore);
    }
  });

  test("saves the changed rows, keeps one sent back for correction, and warns before leaving it unsaved", async ({
    page,
  }) => {
    if (esigBefore) {
      await setEsig(page, false);
    }
    const order = await openTwoRowOrder(page);
    const modal = page.locator(".cds--modal.is-visible");

    await test.step("counts the changed rows; none changed means disabled", async () => {
      await expect(order.saveAll).toHaveText("Save all (0)");
      await expect(order.saveAll).toBeDisabled();
      await order.inputs[0].fill("50");
      await order.inputs[1].fill("95");
      await expect(order.saveAll).toHaveText("Save all (2)");
      await expect(order.saveAll).toBeEnabled();
      await order.inputs[1].fill("");
      await expect(order.saveAll).toHaveText("Save all (1)");
      await expect(
        order.rows[1].getByRole("button", { name: "Save", exact: true }),
      ).toHaveCount(0);
      await order.inputs[1].fill("95");
      await expect(order.saveAll).toHaveText("Save all (2)");
    });

    await test.step("leaving with the rows unsaved asks first; staying keeps them", async () => {
      const messages: string[] = [];
      page.once("dialog", (dialog) => {
        messages.push(dialog.message());
        void dialog.dismiss();
      });
      await page.getByRole("link", { name: "Home" }).first().click();
      await expect
        .poll(() => messages, { timeout: UI_TIMEOUT })
        .toEqual([
          "Results you changed on this page are not saved (2). Leave without saving them?",
        ]);
      await expect(page).toHaveURL(/\/Results/);
      await expect(order.inputs[0]).toHaveValue("50");
      await expect(order.inputs[1]).toHaveValue("95");
    });

    await test.step("a new search with the rows unsaved asks first; staying keeps them", async () => {
      const messages: string[] = [];
      page.once("dialog", (dialog) => {
        messages.push(dialog.message());
        void dialog.dismiss();
      });
      await page.locator("#unifiedResultsSearch").press("Enter");
      await expect
        .poll(() => messages, { timeout: UI_TIMEOUT })
        .toEqual([
          "Results you changed on this page are not saved (2). Continue without saving them?",
        ]);
      await expect(order.inputs[0]).toHaveValue("50");
      await expect(order.inputs[1]).toHaveValue("95");
      await expect(order.saveAll).toHaveText("Save all (2)");
    });

    await test.step("the critical value is asked about; corrected, it stays unsaved while the other saves", async () => {
      const saved = page.waitForResponse(
        (response) =>
          response.url().includes("/rest/results-entry/analysis/") &&
          response.request().method() === "POST",
        { timeout: LONG_TIMEOUT },
      );
      await order.saveAll.click();
      const alerted = page.getByTestId("result-alert-item");
      await expect(alerted).toHaveCount(1, { timeout: UI_TIMEOUT });
      await expect(alerted).toContainText(order.names[1]);
      await expect(alerted).toHaveText(/: 95$/);
      await modal.getByRole("button", { name: "Correct the value" }).click();
      await saved;
      await expect(
        order.rows[0].getByRole("button", { name: /^edit$/i }),
      ).toBeVisible({ timeout: LONG_TIMEOUT });
      await expect(
        page.getByText("Not saved: correct this value, then save it."),
      ).toBeVisible();
      await expect(order.inputs[1]).toHaveValue("95");
      await expect(order.saveAll).toHaveText("Save all (1)");
      await expect(
        page.getByText("Save all: 1 saved, 1 need attention."),
      ).toBeVisible({ timeout: UI_TIMEOUT });
    });

    await test.step("acknowledged, the critical value saves", async () => {
      await order.saveAll.click();
      await modal.getByRole("button", { name: /Acknowledge and save/ }).click();
      await expect(
        order.rows[1].getByRole("button", { name: /^edit$/i }),
      ).toBeVisible({ timeout: LONG_TIMEOUT });
      await expect(
        order.rows[1].locator('[data-testid="flag-CRITICAL"]'),
      ).toBeVisible();
      await expect(order.saveAll).toHaveText("Save all (0)");
      await expect(order.saveAll).toBeDisabled();
    });

    await test.step("with nothing unsaved, leaving does not ask", async () => {
      let asked = false;
      page.on("dialog", (dialog) => {
        asked = true;
        void dialog.dismiss();
      });
      await page.getByRole("link", { name: "Home" }).first().click();
      await expect(page).not.toHaveURL(/\/Results/, { timeout: NAV_TIMEOUT });
      expect(asked).toBe(false);
    });
  });

  test("with electronic signatures on, one ceremony signs every row and each result keeps its own signature", async ({
    page,
  }) => {
    if (!esigBefore) {
      await setEsig(page, true);
    }
    const order = await openTwoRowOrder(page);
    const analysisIds = await Promise.all(
      order.inputs.map(
        async (input) => String(await input.getAttribute("id")).split("-")[1],
      ),
    );

    await order.inputs[0].fill("40");
    await order.inputs[1].fill("60");
    const { dialog, listed } = await openCeremony(page, order.saveAll);
    await expect(listed).toHaveCount(2, { timeout: UI_TIMEOUT });
    for (const name of order.names) {
      const item = listed.filter({ hasText: `${order.accession} - ${name}` });
      await expect(item).toHaveCount(1);
      await expect(item).toHaveText(/: Authored$/);
    }
    await signCeremony(page, dialog);

    for (const row of order.rows) {
      await expect(row.getByRole("button", { name: /^edit$/i })).toBeVisible({
        timeout: LONG_TIMEOUT,
      });
    }
    for (const analysisId of analysisIds) {
      expect(
        await authoredSignatures(page, analysisId),
        `analysis ${analysisId} keeps one Authored signature of its own`,
      ).toHaveLength(1);
    }
  });

  test("with electronic signatures on, a row whose referral is incomplete is neither signed nor saved, and says why", async ({
    page,
  }) => {
    if (!esigBefore) {
      await setEsig(page, true);
    }
    const order = await openTwoRowOrder(page);
    const analysisIds = await Promise.all(
      order.inputs.map(
        async (input) => String(await input.getAttribute("id")).split("-")[1],
      ),
    );
    const main = page.getByRole("main");

    await order.inputs[0].fill("40");
    await order.inputs[1].fill("60");
    await order.rows[0]
      .getByRole("button", { name: "Expand row", exact: true })
      .click();
    await main.getByRole("button", { name: "Refer this test" }).click();
    const { dialog, listed } = await openCeremony(page, order.saveAll);
    await expect(listed).toHaveCount(1, { timeout: UI_TIMEOUT });
    await expect(listed).toContainText(
      `${order.accession} - ${order.names[1]}`,
    );
    await expect(listed).toHaveText(/: Authored$/);
    await signCeremony(page, dialog);

    await expect(
      order.rows[1].getByRole("button", { name: /^edit$/i }),
    ).toBeVisible({ timeout: LONG_TIMEOUT });
    await expect(
      main.getByText(
        "Choose the reference laboratory and the referral reason, or discard the referral, before saving this row.",
      ),
    ).toBeVisible({ timeout: UI_TIMEOUT });
    await expect(order.inputs[0]).toHaveValue("40");
    await expect(order.saveAll).toHaveText("Save all (1)");
    expect(
      await authoredSignatures(page, analysisIds[0]),
      "the row with the incomplete referral is not signed",
    ).toHaveLength(0);
    expect(
      await authoredSignatures(page, analysisIds[1]),
      "the other row keeps one Authored signature of its own",
    ).toHaveLength(1);
  });

  test("with electronic signatures on, a row saved elsewhere meanwhile is refused and gains no signature", async ({
    page,
  }) => {
    if (!esigBefore) {
      await setEsig(page, true);
    }
    const order = await openTwoRowOrder(page);
    const analysisIds = await Promise.all(
      order.inputs.map(
        async (input) => String(await input.getAttribute("id")).split("-")[1],
      ),
    );
    await order.inputs[0].fill("40");
    await order.inputs[1].fill("60");

    await test.step("another page saves the first row under its own signature", async () => {
      const other = await page.context().newPage();
      await other.goto(page.url(), { waitUntil: "domcontentloaded" });
      const row = other
        .getByRole("main")
        .getByRole("row")
        .filter({ hasText: order.names[0] })
        .first();
      const input = row.locator('input[id^="unifiedResultValue-"]');
      await expect(input).toBeVisible({ timeout: NAV_TIMEOUT });
      await input.fill("33");
      const { dialog, listed } = await openCeremony(
        other,
        row.getByRole("button", { name: /^save$/i }),
      );
      await expect(listed).toHaveCount(1, { timeout: UI_TIMEOUT });
      await signCeremony(other, dialog);
      await expect(row.getByRole("button", { name: /^edit$/i })).toBeVisible({
        timeout: LONG_TIMEOUT,
      });
      await other.close();
      expect(await authoredSignatures(page, analysisIds[0])).toHaveLength(1);
    });

    await test.step("Save all signs both, saves the second, and refuses the first as stale", async () => {
      const { dialog, listed } = await openCeremony(page, order.saveAll);
      await expect(listed).toHaveCount(2, { timeout: UI_TIMEOUT });
      await signCeremony(page, dialog);
      await expect(
        order.rows[1].getByRole("button", { name: /^edit$/i }),
      ).toBeVisible({ timeout: LONG_TIMEOUT });
      await expect(order.saveAll).toHaveText("Save all (1)", {
        timeout: UI_TIMEOUT,
      });
      await expect(order.inputs[0]).toHaveValue("40");
    });

    expect(
      await authoredSignatures(page, analysisIds[0]),
      "the refused save adds no signature to the first row",
    ).toHaveLength(1);
    expect(
      await authoredSignatures(page, analysisIds[1]),
      "the saved row keeps one signature of its own",
    ).toHaveLength(1);
  });
});
