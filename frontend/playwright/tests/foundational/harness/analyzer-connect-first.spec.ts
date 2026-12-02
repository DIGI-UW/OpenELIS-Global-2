import { randomUUID } from "node:crypto";
import { expect as baseExpect, test } from "../../../helpers/test-base";
import { AnalyzerListPage } from "../../../fixtures/analyzer-list";
import { AnalyzerSetupPage } from "../../../fixtures/analyzer-setup";
import {
  analyzerByName,
  worklistFor,
  type WorklistRow,
} from "../../../helpers/analyzer-api";
import { activeTestId } from "../../../helpers/analyzer-catalog-api";
import { createClinicalOrder } from "../../../helpers/analyzer-clinical-order";
import {
  sendGeneXpertFixture,
  sendUnassignedGeneXpertFixture,
} from "../../../helpers/analyzer-native-traffic";
import { acceptAll, savedValue } from "../../../helpers/analyzer-review";
import { GENEXPERT } from "../../../helpers/shipped-profiles";
import { csrfToken } from "../../../helpers/api-session";
import { API } from "../../../helpers/analyzer-profile-api";

const expect = baseExpect.configure({ timeout: 20000 });
type SetupRow = WorklistRow & {
  readOnly: boolean;
  instrumentFlags?: string;
  instrumentSampleFlags?: string;
  assayName?: string;
  assayVersion?: string;
  instrumentOperator?: string | null;
};
let adoptedAnalyzerId: string | undefined;

test.afterEach(async ({ page }) => {
  if (!adoptedAnalyzerId) return;
  const id = adoptedAnalyzerId;
  adoptedAnalyzerId = undefined;
  const response = await page.request.get(`${API}/analyzer/analyzers/${id}`);
  const analyzer = await response.json();
  if (analyzer.connection?.actualRuntimeState !== "ACTIVE") return;
  // Adoption binds the shared mock's address. Release that runtime binding so
  // later sender-only fixtures are not excluded by address-first routing.
  // Normal deactivation preserves the setup samples and saved routine results.
  await page.request.post(`${API}/analyzer/analyzers/${id}/deactivate`, {
    headers: { "X-CSRF-Token": await csrfToken(page) },
    data: {},
  });
  const list = new AnalyzerListPage(page);
  await list.goto();
  await list.search(analyzer.name);
  await expect(list.getStatusBadge(id)).toHaveText("Inactive");
});

test(
  "receives typed setup evidence before mapping approval and keeps it isolated after activation and retransmission",
  {
    tag: ["@astm", "@evidence", "@setup"],
  },
  async ({ page }, testInfo) => {
    test.setTimeout(180000);
    const run = randomUUID().slice(0, 8);
    const name = `Connect first ${run}`;
    const sender = `GX-${run}`;
    const list = new AnalyzerListPage(page);
    const setup = new AnalyzerSetupPage(page);
    const testId = await activeTestId(page, "HIV-1 Viral Load", "Plasma");
    // A real matching order makes this stronger than holding an unknown accession.
    const setupOrder = await createClinicalOrder(page, {
      testIds: [testId],
      specimenName: "Plasma",
    });
    await list.goto();
    await list.clickAdd();
    await setup.selectProfile(GENEXPERT.displayName, GENEXPERT);
    await setup.fillName(name);
    await setup.selectLabUnit(GENEXPERT.labUnit);
    await setup.continueToConnect();
    const analyzer = await analyzerByName(page, name, GENEXPERT.profileId);
    adoptedAnalyzerId = analyzer.id;
    const reception = page.getByTestId("analyzer-setup-reception");
    await sendUnassignedGeneXpertFixture(
      page,
      setupOrder.accession,
      { assay: "hivvl", outcome: "quantified" },
      sender,
      {},
      undefined,
      "20261028160000",
    );
    const sources = page.getByTestId("analyzer-received-sources");
    // The Bridge lists a sender a moment after the instrument's last frame, so
    // the check is repeated until it does.
    await expect(async () => {
      await sources
        .getByRole("button", { name: "Check for received senders" })
        .click();
      await expect(sources.getByText(sender, { exact: false })).toBeVisible({
        timeout: 1000,
      });
    }).toPass({ timeout: 20000 });
    const receivedSource = sources
      .locator('[data-testid^="analyzer-received-source-"]')
      .filter({ hasText: sender });
    await expect(receivedSource).toContainText(`${sender}^GeneXpert^1.0`);
    await receivedSource
      .getByRole("button", { name: "This is my analyzer" })
      .click();
    await expect(page.getByText(/Setup sample queued/)).toBeVisible();
    await expect(
      reception.getByRole("button", { name: "Stop setup reception" }),
    ).toBeVisible();
    expect((await analyzerByName(page, name, GENEXPERT.profileId)).status).toBe(
      "VALIDATION",
    );
    const captured = () =>
      worklistFor<SetupRow>(page, analyzer.id, setupOrder.accession);
    // The vendor fixture contains six retained assay records and result metadata.
    await expect.poll(async () => (await captured()).length).toBe(6);
    const originalRows = await captured();
    for (const row of originalRows) {
      expect(row).toMatchObject({
        readOnly: true,
        importIssueReason: "setup_capture",
      });
      expect(row.testId ?? null).toBeNull();
    }
    const original = originalRows.find(
      (row) => row.rawResultValue === "1009.64",
    )!;
    expect(original).toBeDefined();
    expect(original).toMatchObject({
      readOnly: true,
      rawResultValue: "1009.64",
      instrumentFlags: "N",
      assayName: "Xpert HIV-1 Viral Load XC",
      assayVersion: "3",
    });
    expect(original.instrumentOperator ?? null).toBeNull();
    await reception
      .getByRole("button", { name: "Check for setup samples" })
      .click();
    await expect(
      reception.getByText(/received values? (?:is|are) available in Verify/),
    ).toBeVisible();
    await page.screenshot({
      path: testInfo.outputPath("connect-setup-reception.png"),
      fullPage: true,
      animations: "disabled",
    });
    await reception
      .getByRole("button", { name: "Stop setup reception" })
      .click();
    await expect(
      reception.getByRole("button", { name: "Start receiving setup samples" }),
    ).toBeVisible();
    expect((await captured()).map((row) => row.id).sort()).toEqual(
      originalRows.map((row) => row.id).sort(),
    );
    await reception
      .getByRole("button", { name: "Start receiving setup samples" })
      .click();
    await expect(
      reception.getByRole("button", { name: "Stop setup reception" }),
    ).toBeVisible();
    await setup.continueToVerify();
    const code = page
      .getByRole("button")
      .filter({ has: page.getByText("HIVVL", { exact: true }) });
    if ((await code.getAttribute("aria-expanded")) === "false")
      await code.click();
    const received = page.getByRole("table").filter({ hasText: "1009.64" });
    await expect(received).toContainText("Number");
    await expect(received).toContainText("copies/mL");
    const confirm = page.getByRole("button", {
      name: "Confirm mappings",
      exact: true,
    });
    if (await confirm.isVisible()) {
      await expect(confirm).toBeEnabled();
      await confirm.click();
      await expect(page.getByText("Mappings confirmed")).toBeVisible();
    }
    await page.screenshot({
      path: testInfo.outputPath("verify-typed-setup-evidence.png"),
      fullPage: true,
      animations: "disabled",
    });
    await page.getByRole("button", { name: "Finish and activate" }).click();
    await expect(setup.surface).not.toBeVisible();
    expect((await analyzerByName(page, name, GENEXPERT.profileId)).status).toBe(
      "ACTIVE",
    );
    await sendGeneXpertFixture(
      page,
      analyzer.id,
      setupOrder.accession,
      { assay: "hivvl", outcome: "quantified" },
      sender,
      {},
      undefined,
      "20261028160000",
    );
    const afterActivation = await captured();
    expect(afterActivation.map((row) => row.id).sort()).toEqual(
      originalRows.map((row) => row.id).sort(),
    );
    for (const row of afterActivation) {
      expect(row).toMatchObject({
        readOnly: true,
        importIssueReason: "setup_capture",
      });
      expect(row.testId ?? null).toBeNull();
    }
    await page.goto("/qa/qc/dashboard");
    await page.getByTestId("instruments-search").fill(name);
    const qcInstrument = page.getByTestId(`instrument-row-${analyzer.id}`);
    await expect(qcInstrument).toContainText(name);
    await expect(qcInstrument).toContainText("Not configured");
    await page.goto(`/AnalyzerResults?id=${analyzer.id}`);
    await expect(
      page.getByText(/analyzer results? need attention/),
    ).toHaveCount(0);
    const setupEvidence = page.getByTestId("analyzer-setup-evidence");
    await setupEvidence
      .getByRole("button", { name: "Retained setup samples (6)" })
      .click();
    const held = setupEvidence.getByTestId(
      `held-analyzer-result-${original.id}`,
    );
    await expect(held).toBeVisible();
    await expect(held).toContainText("Setup sample");
    await expect(held.getByRole("checkbox")).toHaveCount(0);
    const metadata = setupEvidence.getByTestId(
      `instrument-reported-${original.id}`,
    );
    await expect(metadata).toContainText("Flag: N");
    await expect(metadata).toContainText(
      "Assay: Xpert HIV-1 Viral Load XC, version 3",
    );
    await page.screenshot({
      path: testInfo.outputPath("retained-setup-evidence-after-activation.png"),
      fullPage: true,
      animations: "disabled",
    });
    const routineOrder = await createClinicalOrder(page, {
      testIds: [testId],
      specimenName: "Plasma",
    });
    await sendGeneXpertFixture(
      page,
      analyzer.id,
      routineOrder.accession,
      { assay: "hivvl", outcome: "quantified" },
      sender,
    );
    await expect
      .poll(async () =>
        (await worklistFor(page, analyzer.id, routineOrder.accession)).some(
          (row) =>
            row.rawResultValue === "1009.64" &&
            row.testId === testId &&
            !row.importIssueReason,
        ),
      )
      .toBe(true);
    await acceptAll(page, analyzer, [routineOrder.accession]);
    await expect
      .poll(() => savedValue(page, routineOrder, testId, "HIV-1 viral load"))
      .not.toBe("");
    const saved = await savedValue(
      page,
      routineOrder,
      testId,
      "HIV-1 viral load",
    );
    // This checks the setup/routine boundary. Numeric reporting precision is tracked in OGC-1574.
    expect(
      (await captured()).find((row) => row.id === original.id),
    ).toMatchObject({
      id: original.id,
      readOnly: true,
      importIssueReason: "setup_capture",
    });
    await testInfo.attach("setup-and-routine-evidence", {
      body: JSON.stringify(
        {
          analyzer: await analyzerByName(page, name, GENEXPERT.profileId),
          setupAccession: setupOrder.accession,
          setupRow: original,
          routineAccession: routineOrder.accession,
          savedRoutineValue: saved,
        },
        null,
        2,
      ),
      contentType: "application/json",
    });
  },
);
