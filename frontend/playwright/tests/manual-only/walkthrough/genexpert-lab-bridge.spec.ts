import type { Locator, Page } from "@playwright/test";
import { expect, test } from "../../../helpers/test-base";
import { AnalyzerListPage } from "../../../fixtures/analyzer-list";
import { AnalyzerSetupPage } from "../../../fixtures/analyzer-setup";
import { writeFileSync } from "node:fs";
import { worklistFor, type Analyzer } from "../../../helpers/analyzer-api";
import { activeTestId } from "../../../helpers/analyzer-catalog-api";
import { createClinicalOrder } from "../../../helpers/analyzer-clinical-order";
import { acceptAll } from "../../../helpers/analyzer-review";
import {
  createDemoPresentation,
  type DemoPresentation,
} from "../../../helpers/demo-presentation";

// The browser chapters of the walkthrough "Connect a GeneXpert through an
// Analyzer Bridge on the lab network", recorded against an operator-managed
// instance that pairs with more than one Bridge. The terminal and GeneXpert
// chapters are recorded separately and joined with scripts/video-storyboard.mjs.
// Run one chapter at a time with --grep, in the harness-walkthrough-video
// project. Keep the pairing code out of shared recordings: the storyboard
// masks it.

const bridgeName = process.env.LAB_BRIDGE_NAME || "Lab Bridge, TB room";
const typeName =
  process.env.GENEXPERT_TYPE || "Cepheid GeneXpert (ASTM Mode), Indonesia";
const analyzerName = process.env.GENEXPERT_NAME || "GeneXpert TB lab, bench 1";
const labUnit = process.env.LAB_UNIT || "Molecular Biology";

type Story = { page: Page; demo: DemoPresentation };

function required(name: string) {
  const value = process.env[name];
  test.skip(!value, `Set ${name} for this chapter`);
  return value!;
}

async function click({ demo }: Story, control: Locator) {
  await demo.point(control);
  await control.click();
}

async function type({ demo }: Story, field: Locator, text: string) {
  await demo.point(field);
  await field.click();
  await field.press("ControlOrMeta+A");
  await field.pressSequentially(text, { delay: demo.isVideo ? 60 : 0 });
}

test("chapter 4: pair OpenELIS with the lab's Bridge", async ({
  page,
}, testInfo) => {
  const url = required("LAB_BRIDGE_URL");
  const code = required("LAB_BRIDGE_CODE");
  const pin = required("LAB_BRIDGE_PIN");
  const demo = createDemoPresentation(page, testInfo);
  const story = { page, demo };
  const list = new AnalyzerListPage(page);
  await list.goto();
  await list.expectLoaded();
  const bundled = page.getByTestId("bridge-pairing-paired");
  await expect(bundled).toContainText("Paired with the Analyzer Bridge");
  await demo.point(bundled);
  await demo.caption(
    "Analyzers List: the Bridge that runs with OpenELIS is paired and listed first.",
  );
  await demo.pause(2500);

  await demo.caption("Add the lab's Bridge.");
  await click(story, page.getByRole("button", { name: "Add Bridge" }));
  const dialog = page.getByRole("dialog", { name: "Add Bridge" });
  await demo.caption(
    "Name it for where it runs, then the address OpenELIS uses to reach it.",
  );
  await type(story, dialog.getByLabel("Bridge name"), bridgeName);
  await type(story, dialog.getByLabel("Bridge HTTPS address"), url);
  await demo.caption(
    "Then the pairing code and certificate fingerprint, read from the Bridge's log on the lab computer.",
  );
  await type(story, dialog.getByLabel("Pairing code", { exact: true }), code);
  const fingerprint = dialog.getByLabel("Bridge certificate fingerprint");
  const wrong = pin.replace(/.$/, (c) => (c === "0" ? "1" : "0"));
  await type(story, fingerprint, wrong);
  const pair = dialog.getByRole("button", { name: "Pair", exact: true });
  await click(story, pair);
  const refused = dialog.getByTestId("bridge-pairing-error");
  await expect(refused).toBeVisible({ timeout: 30_000 });
  await demo.point(refused);
  await demo.caption(
    "A wrong fingerprint is refused: OpenELIS pairs only with the computer whose fingerprint you read.",
  );
  await demo.pause(3000);

  await type(story, fingerprint, pin);
  await click(story, pair);
  await expect(dialog).toBeHidden({ timeout: 30_000 });
  const remote = page
    .locator(".bridge-pairing__remote")
    .filter({ hasText: bridgeName });
  await expect(remote.getByRole("status")).toHaveText(
    "Paired with the Analyzer Bridge",
    { timeout: 30_000 },
  );
  await demo.point(remote);
  await demo.caption(
    "With the right fingerprint the lab's Bridge is paired, beside the one that runs with OpenELIS.",
  );
  await demo.highlight(remote);
  await demo.pause(3000);
});

test("chapter 6: add the GeneXpert on the lab's Bridge", async ({
  page,
}, testInfo) => {
  const systemName = required("GENEXPERT_SYSTEM_NAME");
  const demo = createDemoPresentation(page, testInfo);
  const story = { page, demo };
  const list = new AnalyzerListPage(page);
  const setup = new AnalyzerSetupPage(page);
  const button = (label: string) => page.getByRole("button", { name: label });
  await list.goto();
  await list.expectLoaded();
  await demo.caption("Add Analyzer opens setup.");
  await click(story, list.addButton);
  await setup.expectOpen();

  const bridge = page.getByRole("combobox", { name: "Bridge" });
  await demo.point(bridge);
  await demo.caption(
    "Choose the lab's Bridge first: the analyzer types offered come from that Bridge.",
  );
  await bridge.selectOption({ label: bridgeName });
  await demo.pause(1500);

  await demo.caption(
    "The Indonesia GeneXpert type is offered because it is installed on that Bridge.",
  );
  await type(story, setup.typePicker, typeName);
  await click(story, setup.profileOption(typeName));
  await expect(setup.nameInput).toBeEditable();
  await demo.caption(
    "Name it so staff can tell instruments apart, and give it a lab unit.",
  );
  await type(story, setup.nameInput, analyzerName);
  await type(story, setup.labUnitPicker, labUnit);
  const unit = setup.labUnitOption(labUnit);
  await click(story, unit);
  await setup.surface
    .getByRole("heading", { level: 1, name: "Set up a new analyzer" })
    .click();
  await expect(unit).not.toBeVisible();
  await demo.point(button("Continue to Connect"));
  await setup.continueToConnect();

  await demo.point(setup.currentStep);
  await demo.caption(
    "Connect: enter the System Name from the GeneXpert, then test the connection.",
  );
  await type(story, setup.senderIdInput, systemName);
  await click(story, button("Test connection"));
  const ready = page.getByText("Connection ready");
  await expect(ready).toBeVisible({ timeout: 30_000 });
  await demo.point(ready);
  await demo.caption(
    "Connection ready: the lab's Bridge is listening for this GeneXpert.",
  );
  await demo.pause(3000);
  await demo.point(button("Continue to Assays"));
  await setup.continueToAssays();

  await demo.point(setup.currentStep);
  await demo.caption(
    "Assays: leave on only what this instrument runs. A result for an assay that is off is held, never lost.",
  );
  await demo.pause(2500);
  await click(story, button("Continue to Verify"));
  await expect(page).toHaveURL(
    (url) => url.searchParams.get("setup") === "verify",
  );
  await demo.point(setup.currentStep);
  await demo.caption(
    "Verify: every code the GeneXpert can send, with the test it maps to in this lab's catalog.",
  );
  await demo.pause(4000);
});

async function analyzerId(page: Page, name: string) {
  const response = await page.request.get(
    "/api/OpenELIS-Global/rest/analyzer/analyzers",
  );
  expect(response.ok()).toBe(true);
  const body = await response.json();
  const analyzers: { id: string; name: string }[] = Array.isArray(body)
    ? body
    : body.analyzers;
  const analyzer = analyzers.find((candidate) => candidate.name === name);
  expect(analyzer, `analyzer ${name}`).toBeDefined();
  return analyzer!.id;
}

test("chapter 7: receive a setup sample from the GeneXpert", async ({
  page,
}, testInfo) => {
  test.setTimeout(20 * 60_000);
  const demo = createDemoPresentation(page, testInfo);
  const story = { page, demo };
  const setup = new AnalyzerSetupPage(page);
  const id = await analyzerId(page, analyzerName);
  await page.goto(`/analyzers?setup=connect&analyzerId=${id}`);
  await setup.expectOpen();
  const reception = page.getByTestId("analyzer-setup-reception");
  await reception.scrollIntoViewIfNeeded();
  await demo.point(reception);
  await demo.caption(
    "Before going live, receive one real result to check what the GeneXpert actually sends.",
  );
  await demo.pause(2500);
  await click(
    story,
    reception.getByRole("button", { name: "Start receiving setup samples" }),
  );
  const stop = reception.getByRole("button", { name: "Stop setup reception" });
  await expect(stop).toBeVisible({ timeout: 30_000 });
  await demo.point(stop);
  await demo.caption(
    "Setup reception is on. A setup sample is kept for checking the mapping, never saved to a patient.",
  );
  await demo.pause(3000);

  await demo.caption("On the GeneXpert, upload a finished result.");
  const check = reception.getByRole("button", {
    name: "Check for setup samples",
  });
  const arrived = reception.getByText(
    /received values? (?:is|are) available in Verify/,
  );
  await expect(async () => {
    await check.click();
    await expect(arrived).toBeVisible({ timeout: 2000 });
  }).toPass({ timeout: 15 * 60_000, intervals: [5000] });
  await demo.point(arrived);
  await demo.caption(
    "The sample arrived through the lab's Bridge. Its values are ready in Verify.",
  );
  await demo.pause(3500);

  await setup.continueToVerify();
  const received = page
    .getByRole("table", { name: /^Received values for / })
    .first();
  await received.scrollIntoViewIfNeeded();
  await demo.point(received);
  await demo.caption(
    "Verify shows each value the GeneXpert sent beside the test it maps to.",
  );
  await demo.highlight(received);
  await demo.pause(4000);
});

test("chapter 8: change a mapping, confirm and activate", async ({
  page,
}, testInfo) => {
  const demo = createDemoPresentation(page, testInfo);
  const story = { page, demo };
  const types = page.getByRole("combobox", { name: "Bridge" });
  await page.goto("/analyzers/types");
  await expect(types).toBeVisible();
  await demo.point(types);
  await demo.caption(
    "Analyzer Types, on the lab's Bridge: the types installed there, including the Indonesia profile.",
  );
  await types.selectOption({ label: bridgeName });
  const type = page.getByRole("row").filter({ hasText: typeName });
  await expect(type).toBeVisible();
  await demo.point(type);
  await demo.caption(
    "To change the type itself, duplicate it: the copy is edited as a draft and published as a new revision.",
  );
  await demo.highlight(type);
  await demo.pause(3000);

  const id = await analyzerId(page, analyzerName);
  await page.goto(`/analyzers?setup=verify&analyzerId=${id}`);
  const tab = (name: RegExp) => page.getByRole("tab", { name });
  await expect(tab(/^Mapped \(\d+\)$/)).toBeVisible();
  await demo.caption("In Verify, filter the codes by state.");
  await click(story, tab(/^Needs mapping \(\d+\)$/));
  await demo.pause(1500);
  await click(story, tab(/^Mapped \(\d+\)$/));
  await demo.pause(1500);

  const code = "HIVVL HIV-1&Delta Ct";
  const exclude = page.locator(`label[for="exclude-test-${code}"]`);
  await exclude.scrollIntoViewIfNeeded();
  await demo.point(exclude);
  await demo.caption(
    "A value the lab does not report can be left out: Do not receive.",
  );
  await exclude.click();
  await expect(page.locator(`[id="exclude-test-${code}"]`)).toBeChecked();
  await click(story, page.getByRole("button", { name: "Save mapping" }));
  await click(story, page.getByRole("button", { name: "Save changes" }));
  await expect(page.getByText("Mappings saved")).toBeVisible();
  await click(story, tab(/^Not received \(\d+\)$/));
  await demo.caption("It is listed under Not received.");
  await demo.pause(2500);

  await click(story, tab(/^All \(\d+\)$/));
  const sars = page
    .getByTestId("analyzer-type-mapping-row")
    .filter({ has: page.getByText("SARSCOV2 SARS-CoV-2", { exact: true }) });
  const values = sars.getByRole("button", { name: "Show values" });
  await values.scrollIntoViewIfNeeded();
  await click(story, values);
  await demo.caption(
    "Each result the GeneXpert sends, such as POS or NEG, maps to an answer in this lab's catalog.",
  );
  await demo.point(sars);
  await demo.pause(3500);

  const confirm = page.getByRole("button", {
    name: "Confirm mapping",
    exact: true,
  });
  await expect(confirm).toBeEnabled();
  await demo.caption("Confirming records who checked the mapping and when.");
  await click(story, confirm);
  await expect(page.getByText("Mappings confirmed")).toBeVisible();
  await demo.pause(2000);
  const finish = page.getByRole("button", { name: "Finish and activate" });
  await expect(finish).toBeEnabled();
  await click(story, finish);
  const row = page.getByTestId(`analyzer-row-${id}`);
  await expect(row).toContainText("Active");
  await demo.point(row);
  await demo.caption("The GeneXpert is active on the lab's Bridge.");
  await demo.highlight(row);
  await demo.pause(3000);
});

test("chapter 9: a result on its order", async ({ page }, testInfo) => {
  test.setTimeout(20 * 60_000);
  const handoff = required("ORDER_HANDOFF_FILE");
  const demo = createDemoPresentation(page, testInfo);
  const story = { page, demo };
  const id = await analyzerId(page, analyzerName);
  const analyzer = { id } as Analyzer;
  const testId = await activeTestId(
    page,
    "SARS-CoV-2 PCR",
    "Nasopharyngeal Swab",
  );
  const order = await createClinicalOrder(page, {
    testIds: [testId],
    specimenName: "Nasopharyngeal Swab",
  });
  writeFileSync(handoff, order.accession);

  await page.goto(
    `/Results?accessionNumber=${encodeURIComponent(order.accession)}`,
    { waitUntil: "domcontentloaded" },
  );
  const ordered = page
    .getByRole("row", { name: new RegExp(order.accession) })
    .first();
  await expect(ordered).toBeVisible({ timeout: 30_000 });
  await demo.point(ordered);
  await demo.caption(
    `An order for SARS-CoV-2 PCR, entered as usual. Its Lab Number ${order.accession} is the sample ID on the GeneXpert.`,
  );
  await demo.pause(4000);
  await demo.caption(
    "Simulated run: the demo has no cartridge, so a recorded GeneXpert message with this Lab Number is sent to the lab's Bridge.",
  );
  await expect
    .poll(async () => (await worklistFor(page, id, order.accession)).length, {
      timeout: 15 * 60_000,
      intervals: [5000],
    })
    .toBeGreaterThan(0);

  const list = new AnalyzerListPage(page);
  await list.goto();
  await list.expectLoaded();
  await demo.caption("Its row's menu opens the results the GeneXpert sent.");
  await click(
    story,
    page.getByTestId(`analyzer-actions-${id}`).getByRole("button"),
  );
  await click(story, page.getByTestId(`analyzer-action-view-results-${id}`));
  const accept = page.locator('label[for$=".isAccepted"]').first();
  await expect(accept).toBeVisible();
  await demo.caption(
    "The result is matched to its order. Check the value, accept it and save.",
  );
  await demo.point(accept);
  await acceptAll(page, analyzer, [order.accession], { onScreen: true, demo });
  await demo.caption("Saved: the result leaves this screen for its order.");
  await demo.pause(2000);

  await page.goto(
    `/Results?accessionNumber=${encodeURIComponent(order.accession)}`,
    { waitUntil: "domcontentloaded" },
  );
  const landed = page
    .getByRole("row", { name: new RegExp(order.accession) })
    .filter({ hasText: analyzerName })
    .first();
  await expect(landed).toBeVisible({ timeout: 30_000 });
  await demo.point(landed);
  await demo.caption(
    "On the order, the result names the GeneXpert it came from, ready for validation like any other result.",
  );
  await demo.highlight(landed, 4000);
});
