import type { Page } from "@playwright/test";
import { randomUUID } from "node:crypto";
import { copyFile, mkdir, rename } from "node:fs/promises";
import { join } from "node:path";
import { expect, test } from "../../../helpers/test-base";
import { LONG_TIMEOUT } from "../../../helpers/timeouts";
import { AnalyzerListPage } from "../../../fixtures/analyzer-list";
import { AnalyzerSetupPage } from "../../../fixtures/analyzer-setup";
import {
  analyzerByName,
  worklistFor,
  type WorklistRow,
} from "../../../helpers/analyzer-api";
import { API } from "../../../helpers/analyzer-profile-api";
import { activateShippedGeneXpert } from "../../../helpers/analyzer-setup-flow";
import { activeTestId } from "../../../helpers/analyzer-catalog-api";
import { createClinicalOrder } from "../../../helpers/analyzer-clinical-order";
import { acceptAll } from "../../../helpers/analyzer-review";
import { deactivateAnalyzerByName } from "../../../helpers/deactivate-analyzer";
import {
  sendGeneXpertFixture,
  sendUnassignedGeneXpertFixture,
} from "../../../helpers/analyzer-native-traffic";
import { GENEXPERT, QUANTSTUDIO } from "../../../helpers/shipped-profiles";

// Operator-managed test instance only. Keep the pairing code out of recordings.
test.use({ trace: "off", screenshot: "off", video: "off" });
const url = process.env.STANDALONE_BRIDGE_URL;
const pin = process.env.STANDALONE_BRIDGE_PIN;
const name = "Standalone test Bridge";

async function checkPairing(page: Page, offline = false) {
  await expect(page.getByTestId("bridge-pairing-paired")).toHaveText(
    /Paired with the Analyzer Bridge/,
    { timeout: LONG_TIMEOUT },
  );
  const remote = page
    .locator(".bridge-pairing__remote")
    .filter({ hasText: url });
  await expect(remote.locator("code")).toHaveText(pin!, { ignoreCase: true });
  await expect(remote.getByRole("status")).toHaveText(
    offline
      ? "OpenELIS could not reach the Analyzer Bridge."
      : "Paired with the Analyzer Bridge",
    { timeout: LONG_TIMEOUT },
  );
}

async function startReception(page: Page) {
  const reception = page.getByTestId("analyzer-setup-reception");
  await reception
    .getByRole("button", { name: "Start receiving setup samples" })
    .click();
  await expect(
    reception.getByRole("button", { name: "Stop setup reception" }),
  ).toBeVisible();
}

test("pair a second Bridge without replacing the bundled one", async ({
  page,
}) => {
  const code = process.env.STANDALONE_BRIDGE_CODE;
  test.skip(
    !code || !pin || !url,
    "Requires a fresh standalone Bridge and its host credentials",
  );
  const list = new AnalyzerListPage(page);
  await list.goto();
  const bundled = page.getByTestId("bridge-pairing-paired");
  await expect(bundled).toBeVisible({ timeout: LONG_TIMEOUT });
  const original = await bundled.locator("code").innerText();
  await page.getByRole("button", { name: "Add Bridge" }).click();
  const dialog = page.getByRole("dialog", { name: "Add Bridge" });
  await dialog.getByLabel("Bridge name").fill(name);
  await dialog.getByLabel("Bridge HTTPS address").fill(url!);
  await dialog.getByLabel("Pairing code", { exact: true }).fill(code!);
  const fingerprint = dialog.getByLabel("Bridge certificate fingerprint", {
    exact: true,
  });
  const pair = dialog.getByRole("button", { name: "Pair", exact: true });
  await fingerprint.fill(
    pin!.replace(/^[a-f0-9]/i, (c) => (c === "0" ? "1" : "0")),
  );
  await pair.click();
  await expect(dialog.getByTestId("bridge-pairing-error")).toContainText(
    "could not verify",
  );
  await fingerprint.fill(pin!);
  await pair.click();
  await expect(dialog).toBeHidden({ timeout: 15000 });
  await page.reload();
  await checkPairing(page);
  await expect(bundled.locator("code")).toHaveText(original);
});

test("receive the standalone package workbook as a retained setup sample", async ({
  page,
}, info) => {
  test.setTimeout(120000);
  const directory = process.env.STANDALONE_IMPORT_DIRECTORY;
  const workbook = process.env.STANDALONE_WORKBOOK;
  test.skip(
    !directory || !workbook || !url || !pin,
    "Requires the paired standalone Bridge, mounted import directory and package workbook",
  );
  const run = randomUUID().slice(0, 8);
  const analyzerName = "Remote QS " + run;
  const drop = join(directory!, run);
  await mkdir(drop);
  const list = new AnalyzerListPage(page);
  await list.goto();
  await checkPairing(page);
  await list.clickAdd();
  const setup = new AnalyzerSetupPage(page);
  const bridge = page.locator("#analyzer-setup-bridge");
  await bridge.selectOption({ label: name });
  await expect(bridge).toHaveValue(/.+/);
  const bridgeId = await bridge.inputValue();
  await setup.selectProfile(QUANTSTUDIO.displayName, QUANTSTUDIO);
  await setup.fillName(analyzerName);
  await setup.selectLabUnit(QUANTSTUDIO.labUnit);
  await setup.continueToConnect();
  const analyzer = await analyzerByName(
    page,
    analyzerName,
    QUANTSTUDIO.profileId,
  );
  expect(analyzer.bridgeId).toBe(bridgeId);
  await setup.fillImportDirectory("/data/analyzer-imports/" + run);
  await setup.testConnection();
  await startReception(page);
  const rows = () =>
    worklistFor<
      WorklistRow & { readOnly: boolean; instrumentSampleFlags?: string }
    >(page, analyzer.id, "BRIDGE-DEMO-001");
  expect(await rows()).toHaveLength(0);
  await copyFile(workbook!, join(drop, "sample.tmp"));
  await rename(join(drop, "sample.tmp"), join(drop, "sample.xlsx"));
  await expect
    .poll(async () => (await rows()).length, { timeout: 45000 })
    .toBe(1);
  const [sample] = await rows();
  expect(sample).toMatchObject({
    rawTestCode: "VIH-1",
    rawResultValue: "1009.64",
    readOnly: true,
    importIssueReason: "setup_capture",
  });
  expect(sample.instrumentSampleFlags || "").toBe("");
  expect(sample.testId ?? null).toBeNull();
  await setup.continueToVerify();
  const received = page.getByRole("table", {
    name: "Received values for VIH-1",
  });
  await expect(received).toContainText("1009.64");
  await page.reload();
  // The workbook has no units column. Keep the configured unit distinct from the received value.
  await expect(received.getByRole("row").nth(1).getByRole("cell")).toHaveText([
    "1009.64",
    "Number",
    "1009.64",
    "",
  ]);
  const response = await page.request.get(
    API + "/analyzer/analyzers/" + analyzer.id + "/mapping",
  );
  expect((await response.json()).tests).toContainEqual(
    expect.objectContaining({
      rawCode: "VIH-1",
      unit: "copies/mL",
    }),
  );
  expect(await rows()).toEqual([sample]);
  await received.screenshot({ path: info.outputPath("standalone-sample.png") });
  if (process.env.STANDALONE_WITH_GX_MOCK !== "1") return;

  // Use the identical specimen ID on the default Bridge with a different
  // assay. Either a swap or a leak across connections must fail this check.
  await list.goto();
  await list.clickAdd();
  await setup.selectProfile(GENEXPERT.displayName, GENEXPERT);
  const bundledName = "Bundled GX " + run;
  await setup.fillName(bundledName);
  await setup.selectLabUnit(GENEXPERT.labUnit);
  await setup.continueToConnect();
  const local = await analyzerByName(page, bundledName, GENEXPERT.profileId);
  expect(local.bridgeId ?? null).toBeNull();
  const sender = "GX-" + run;
  await setup.fillSenderId(sender);
  await startReception(page);
  await sendUnassignedGeneXpertFixture(
    page,
    "BRIDGE-DEMO-001",
    { assay: "hivvl", outcome: "quantified" },
    sender,
  );
  const localRows = () =>
    worklistFor<WorklistRow & { readOnly: boolean }>(
      page,
      local.id,
      "BRIDGE-DEMO-001",
    );
  await expect
    .poll(async () => (await localRows()).length, { timeout: 30000 })
    .toBe(6);
  const results = await localRows();
  expect(
    results.every(
      (row) => row.readOnly && row.importIssueReason === "setup_capture",
    ),
  ).toBe(true);
  expect(results.map((row) => row.rawTestCode)).not.toContain("VIH-1");
  expect(results).toContainEqual(
    expect.objectContaining({
      rawTestCode: "HIVVL",
      rawResultValue: "1009.64",
    }),
  );
  expect(await rows()).toEqual([sample]);
  await setup.continueToVerify();
  const evidence = page.getByRole("table").filter({ hasText: "1009.64" });
  await expect(evidence).toContainText("copies/mL");
  await evidence.screenshot({ path: info.outputPath("bundled-sample.png") });
});

// The operator controls network interruption and recreation outside the browser.
// Use a new run ID for preparation and the same one for verification.
const recovery = process.env.STANDALONE_RECOVERY_ID;
const gxName = "Remote GX " + recovery;
const sender = "GX-" + recovery;
const batch = process.env.STANDALONE_BATCH_ID || recovery;
const remoteSample = "REMOTE-" + batch;
const localSample = "LOCAL-" + batch;
const bundledName = "Bundled GX " + recovery;

test("prepare two independent ASTM listeners for the outage rehearsal", async ({
  page,
}) => {
  test.skip(
    !recovery || !url || !pin,
    "Requires a unique recovery ID and a paired standalone Bridge",
  );
  test.setTimeout(60000);
  const list = new AnalyzerListPage(page);
  const setup = new AnalyzerSetupPage(page);
  for (const instrument of [bundledName, gxName]) {
    await list.goto();
    await checkPairing(page);
    await list.clickAdd();
    const bridge = page.locator("#analyzer-setup-bridge");
    if (instrument === gxName) await bridge.selectOption({ label: name });
    const owner = await bridge.inputValue();
    expect(Boolean(owner)).toBe(instrument === gxName);
    await setup.selectProfile(GENEXPERT.displayName, GENEXPERT);
    await setup.fillName(instrument);
    await setup.selectLabUnit(GENEXPERT.labUnit);
    await setup.continueToConnect();
    const analyzer = await analyzerByName(
      page,
      instrument,
      GENEXPERT.profileId,
    );
    expect(analyzer.bridgeId || "").toBe(owner);
    await setup.fillSenderId(sender);
    await setup.testConnection();
    await startReception(page);
  }
});

test("verify isolated ASTM delivery during outage or after recovery", async ({
  page,
}, info) => {
  const phase = process.env.STANDALONE_RECOVERY_PHASE;
  test.skip(
    !recovery || !url || !pin || !phase,
    "Requires the prepared listeners and an operator-selected phase",
  );
  test.setTimeout(90000);
  expect(["offline", "restored"]).toContain(phase);
  const offline = phase === "offline";
  const list = new AnalyzerListPage(page);
  await list.goto();
  await checkPairing(page, offline);
  const local = await analyzerByName(page, bundledName, GENEXPERT.profileId);
  const other = await analyzerByName(page, gxName, GENEXPERT.profileId);
  if (offline)
    await sendUnassignedGeneXpertFixture(
      page,
      localSample,
      { assay: "hivvl", outcome: "quantified" },
      sender,
    );
  for (const [instrument, accession, foreign] of [
    [local, localSample, remoteSample],
    [other, remoteSample, localSample],
  ] as const) {
    const rows = () =>
      worklistFor<WorklistRow & { readOnly: boolean }>(
        page,
        instrument.id,
        accession,
      );
    const expected = offline && instrument === other ? 0 : 6;
    if (expected === 0) expect(await rows()).toHaveLength(0);
    else
      await expect
        .poll(async () => (await rows()).length, { timeout: 30000 })
        .toBe(expected);
    expect(await worklistFor(page, instrument.id, foreign)).toHaveLength(0);
    if (!expected) continue;
    const results = await rows();
    expect(
      results.every(
        (row) => row.readOnly && row.importIssueReason === "setup_capture",
      ),
    ).toBe(true);
    expect(results).toContainEqual(
      expect.objectContaining({
        rawTestCode: "HIVVL",
        rawResultValue: "1009.64",
      }),
    );
    await page.goto("/analyzers?setup=verify&analyzerId=" + instrument.id);
    await expect(page.getByTestId("analyzer-setup")).toContainText(
      instrument.name,
    );
    const evidence = page.getByRole("table").filter({ hasText: "1009.64" });
    await expect(evidence).toContainText("copies/mL");
    // The rows regroup once when the catalog's components arrive.
    await expect(async () => {
      await evidence.screenshot({
        path: info.outputPath(
          instrument === other ? "remote.png" : "bundled.png",
        ),
      });
    }).toPass({ timeout: 15000 });
  }
});

test("accept a standalone ASTM result onto a synthetic order without changing its measurement", async ({
  page,
}) => {
  test.skip(
    process.env.STANDALONE_ROUTINE !== "1" ||
      !process.env.ANALYZER_GENEXPERT_SOURCE ||
      !pin ||
      !url,
    "Requires an isolated test site and mock source targeting the standalone listener",
  );
  test.setTimeout(120000);
  const list = new AnalyzerListPage(page);
  await list.goto();
  await checkPairing(page);
  const run = randomUUID().slice(0, 8);
  const senderId = "GX-" + run;
  const instrument = "Standalone routine " + run;
  const analyzer = await activateShippedGeneXpert(page, instrument, senderId, {
    bridgeName: name,
  });
  try {
    expect(analyzer.bridgeId).toBeTruthy();
    const testId = await activeTestId(page, "HIV-1 Viral Load", "Plasma");
    const order = await createClinicalOrder(page, {
      testIds: [testId],
      specimenName: "Plasma",
    });
    await sendGeneXpertFixture(
      page,
      analyzer.id,
      order.accession,
      { assay: "hivvl", outcome: "quantified" },
      senderId,
    );
    await expect
      .poll(() => worklistFor(page, analyzer.id, order.accession), {
        timeout: 30000,
      })
      .toContainEqual(
        expect.objectContaining({
          rawTestCode: "HIVVL",
          rawResultValue: "1009.64",
        }),
      );
    await acceptAll(page, analyzer, [order.accession]);
    const response = await page.request.get(
      API +
        "/accession-results?accessionNumber=" +
        encodeURIComponent(order.accession),
    );
    const data = await response.json();
    expect(data.lastName).toBe(order.patientLastName);
    expect(data.testResult).toContainEqual(
      expect.objectContaining({
        testId,
        testName: expect.stringMatching(/ — HIV-1 viral load$/),
        rawResultValue: "1009.64",
        result: expect.objectContaining({
          id: expect.anything(),
          value: "1009.64",
        }),
      }),
    );
  } finally {
    await deactivateAnalyzerByName(page, instrument);
  }
});
