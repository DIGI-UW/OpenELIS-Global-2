import type { Locator, Page } from "@playwright/test";
import { expect, test } from "../../../helpers/test-base";
import { AnalyzerListPage } from "../../../fixtures/analyzer-list";
import { AnalyzerSetupPage } from "../../../fixtures/analyzer-setup";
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
