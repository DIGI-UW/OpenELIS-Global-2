import { randomUUID } from "node:crypto";
import type { Locator, Page } from "@playwright/test";
import { expect, test } from "../../../helpers/test-base";
import { AnalyzerListPage } from "../../../fixtures/analyzer-list";
import { AnalyzerSetupPage } from "../../../fixtures/analyzer-setup";
import {
  analyzerByName,
  worklistFor,
  type Analyzer,
  type WorklistRow,
} from "../../../helpers/analyzer-api";
import { activeTestId } from "../../../helpers/analyzer-catalog-api";
import { createClinicalOrder } from "../../../helpers/analyzer-clinical-order";
import {
  sendBc5380Fixture,
  sendGeneXpertFixture,
  writeResultsFile,
} from "../../../helpers/analyzer-native-traffic";
import { API } from "../../../helpers/analyzer-profile-api";
import { acceptAll, savedValue } from "../../../helpers/analyzer-review";
import { BC5380_CBC, orderCbc } from "../../../helpers/bc5380-cbc";
import {
  createDemoPresentation,
  type DemoPresentation,
} from "../../../helpers/demo-presentation";
import {
  BC5380,
  GENEXPERT,
  QUANTSTUDIO,
  type ShippedProfile,
} from "../../../helpers/shipped-profiles";

type Story = { page: Page; demo: DemoPresentation };

/** Use a control with the pointer on it first, so a viewer sees where the click lands. */
async function click({ demo }: Story, control: Locator) {
  await demo.point(control);
  await control.click();
}

/** Type into a field as a person does; a recording shows each character. */
async function type({ demo }: Story, field: Locator, text: string) {
  await demo.point(field);
  await field.click();
  await field.press("ControlOrMeta+A");
  await field.pressSequentially(text, { delay: demo.isVideo ? 60 : 0 });
}

/**
 * Add an analyzer on a shipped type through the four setup steps, narrating
 * each: Analyzer, Connect, Assays, Verify. `connect` is what the Connect step
 * asks of this kind of analyzer.
 */
async function setUp(
  story: Story,
  profile: ShippedProfile,
  name: string,
  connect: {
    say: string;
    field: (setup: AnalyzerSetupPage) => Locator;
    value: string;
  },
): Promise<Analyzer> {
  const { page, demo } = story;
  const list = new AnalyzerListPage(page);
  const setup = new AnalyzerSetupPage(page);
  const button = (label: string) => page.getByRole("button", { name: label });
  await list.goto();
  await list.expectLoaded();
  await expect(
    list.table.getByText(/Checking connection|Loading analyzer type/),
  ).toHaveCount(0);
  await demo.caption("Analyzers List: Add Analyzer opens setup.");
  await click(story, list.addButton);
  await setup.expectOpen();

  await demo.caption(
    "Analyzer: choose the analyzer type for this model, name the analyzer and give it a lab unit.",
  );
  await type(story, setup.typePicker, profile.displayName);
  await click(story, setup.profileOption(profile.displayName, profile));
  await expect(setup.nameInput).toBeEditable();
  await type(story, setup.nameInput, name);
  await type(story, setup.labUnitPicker, profile.labUnit);
  const labUnit = setup.labUnitOption(profile.labUnit);
  await click(story, labUnit);
  // The list of lab units stays open until a click away from it.
  await setup.surface
    .getByRole("heading", { level: 2, name: "Set up a new analyzer" })
    .click();
  await expect(labUnit).not.toBeVisible();
  await demo.pause(1500);
  await demo.point(button("Continue to Connect"));
  await setup.continueToConnect();

  await demo.point(setup.currentStep);
  await demo.caption(connect.say);
  await type(story, connect.field(setup), connect.value);
  await demo.pause(1500);
  await demo.point(button("Continue to Assays"));
  await setup.continueToAssays();

  await demo.point(setup.currentStep);
  await demo.caption(
    "Assays: the assays this instrument runs are on. Turn off any this lab does not use.",
  );
  await click(story, button("Continue to Verify"));
  await expect(page).toHaveURL(
    (url) => url.searchParams.get("setup") === "verify",
  );

  const mapping = (await (
    await page.request.get(
      `${API}/analyzer-types/${profile.profileId}/mapping?revision=${profile.revision}`,
    )
  ).json()) as { confirmation: { state: string } };
  await demo.point(setup.currentStep);
  const verify =
    "Verify: every code the instrument sends is matched to a test in this lab's catalog.";
  if (mapping.confirmation.state === "CURRENT") {
    await demo.caption(`${verify} This type's mappings are already confirmed.`);
  } else {
    await demo.caption(`${verify} Confirm the mappings.`);
    const confirm = page.getByRole("button", {
      name: "Confirm mappings",
      exact: true,
    });
    await expect(confirm).toBeEnabled();
    await click(story, confirm);
    await expect(page.getByText("Mappings confirmed")).toBeVisible();
    await demo.pause(1500);
  }
  const finish = button("Finish and activate");
  await expect(finish).toBeEnabled();

  await demo.caption("Finish and activate: the analyzer now receives results.");
  await click(story, finish);
  const analyzer = await analyzerByName(page, name, profile.profileId);
  const row = page.getByTestId(`analyzer-row-${analyzer.id}`);
  await expect(row).toContainText("Active");
  await demo.point(row);
  await demo.highlight(row);
  return analyzer;
}

/** How many results this analyzer has waiting for these lab numbers. */
const waiting = async (page: Page, analyzer: Analyzer, accession: string) =>
  (await worklistFor<WorklistRow>(page, analyzer.id, accession)).length;

/**
 * From the Analyzers List, open the analyzer's results, where what it sent
 * waits already marked for acceptance, and save them as the reviewer does.
 */
async function reviewAndSave(
  story: Story,
  analyzer: Analyzer,
  accessions: string[],
  say: string,
) {
  const { page, demo } = story;
  await demo.caption("Its row's menu opens the results the analyzer has sent.");
  await click(
    story,
    page.getByTestId(`analyzer-actions-${analyzer.id}`).getByRole("button"),
  );
  await click(
    story,
    page.getByTestId(`analyzer-action-view-results-${analyzer.id}`),
  );
  const accept = page.locator('label[for$=".isAccepted"]').first();
  await expect(accept).toBeVisible();
  await demo.caption(say);
  await demo.point(accept);
  await demo.point(page.getByRole("button", { name: "Save", exact: true }));
  await acceptAll(page, analyzer, accessions, { onScreen: true });
  await demo.caption("Saved: the results leave this screen for their orders.");
}

/** The order's Results screen, with the row the analyzer's result landed on. */
async function showOnOrder(
  { page, demo }: Story,
  accession: string,
  analyzer: Analyzer,
  expected: string[],
  say: string,
) {
  await demo.caption(null);
  await page.goto(`/Results?accessionNumber=${encodeURIComponent(accession)}`, {
    waitUntil: "domcontentloaded",
  });
  const row = page
    .getByRole("row", { name: new RegExp(accession) })
    .filter({ hasText: expected[0] })
    .first();
  for (const text of [...expected, analyzer.name]) {
    await expect(row).toContainText(text);
  }
  await demo.caption(say);
  await demo.point(row);
  await demo.highlight(row, 3500);
}

test.describe("An analyzer from Add Analyzer to its first accepted result", () => {
  test.describe.configure({ timeout: 240000 });

  test(
    "a GeneXpert is set up over ASTM and its first viral load is accepted onto the order",
    { tag: ["@evidence", "@astm", "@setup"] },
    async ({ page }, testInfo) => {
      const story = { page, demo: createDemoPresentation(page, testInfo) };
      const { demo } = story;
      const run = randomUUID().slice(0, 8);
      const sender = `GX-LAB-${run}`;
      await demo.intro(
        "GeneXpert over ASTM: from setup to a first result",
        "Add the analyzer, connect it, confirm its mappings, then accept a result.",
      );
      const analyzer = await setUp(story, GENEXPERT, `GeneXpert ${run}`, {
        say: "Connect: enter the system name this instrument sends in its ASTM messages.",
        field: (setup) => setup.senderIdInput,
        value: sender,
      });

      await demo.caption(
        "Off screen: an HIV-1 Viral Load is ordered on plasma, and the GeneXpert sends its result.",
      );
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
        sender,
      );
      await expect
        .poll(() => waiting(page, analyzer, order.accession))
        .toBeGreaterThan(0);

      await reviewAndSave(
        story,
        analyzer,
        [order.accession],
        "The result waits here, matched to its order. The reviewer checks it and saves.",
      );
      await expect
        .poll(() => savedValue(page, order, testId, "HIV-1 viral load"))
        .toBe("1010");

      await showOnOrder(
        story,
        order.accession,
        analyzer,
        ["HIV-1 Viral Load", "1010"],
        "The order's Results screen now holds the value.",
      );
      await demo.verified(
        `HIV-1 viral load 1010 is on ${order.accession}`,
        "Set up, connected, mapped, received and accepted.",
      );
    },
  );

  test(
    "a Mindray BC-5380 is set up over HL7 and its first CBC is accepted onto the order",
    { tag: ["@evidence", "@hl7", "@setup"] },
    async ({ page }, testInfo) => {
      const story = { page, demo: createDemoPresentation(page, testInfo) };
      const { demo } = story;
      const run = randomUUID().slice(0, 8);
      const sender = `BC-LAB-${run}`;
      await demo.intro(
        "Mindray BC-5380 over HL7: from setup to a first result",
        "Add the analyzer, connect it, confirm its mappings, then accept a CBC.",
      );
      const analyzer = await setUp(story, BC5380, `BC-5380 ${run}`, {
        say: "Connect: enter the system name this instrument sends in its HL7 messages.",
        field: (setup) => setup.senderIdInput,
        value: sender,
      });

      await demo.caption(
        "Off screen: a CBC is ordered on whole blood, and the BC-5380 sends its count.",
      );
      const { order, testIds } = await orderCbc(page);
      await sendBc5380Fixture(
        page,
        analyzer.id,
        order.accession,
        "analysis-result",
        sender,
      );
      await expect
        .poll(() => waiting(page, analyzer, order.accession))
        .toBe(BC5380_CBC.length);

      await reviewAndSave(
        story,
        analyzer,
        [order.accession],
        "Every parameter of the count waits here, matched to its order. The reviewer checks them and saves.",
      );
      for (const { test: parameter, value } of BC5380_CBC) {
        await expect
          .poll(() => savedValue(page, order, testIds.get(parameter)!), {
            message: `Saved ${parameter}`,
          })
          .toBe(value);
      }

      await showOnOrder(
        story,
        order.accession,
        analyzer,
        ["White Blood Cells", "9.81"],
        "The order's Results screen now holds the count.",
      );
      await demo.verified(
        `The CBC is on ${order.accession}`,
        `${BC5380_CBC.length} parameters set up, received over HL7 and accepted.`,
      );
    },
  );

  test(
    "a QuantStudio is set up on a watched folder and its first plate is accepted onto the orders",
    { tag: ["@evidence", "@file", "@setup"] },
    async ({ page }, testInfo) => {
      const story = { page, demo: createDemoPresentation(page, testInfo) };
      const { demo } = story;
      const run = randomUUID().slice(0, 8);
      const directory = `/data/analyzer-imports/quantstudio/incoming/${run}`;
      await demo.intro(
        "QuantStudio by results file: from setup to a first result",
        "Add the analyzer, name the folder it exports to, confirm its mappings, then accept a plate.",
      );
      const analyzer = await setUp(story, QUANTSTUDIO, `QuantStudio ${run}`, {
        say: "Connect: enter the folder this instrument exports its results workbook to. The Bridge watches it.",
        field: (setup) => setup.importDirectoryInput,
        value: directory,
      });

      await demo.caption(
        "Off screen: five HIV-1 Viral Loads are ordered on plasma, and the plate's export lands in the folder.",
      );
      const testId = await activeTestId(page, "HIV-1 Viral Load", "Plasma");
      const orders = [];
      // The mock's plate has five patient wells.
      for (let well = 0; well < 5; well += 1) {
        orders.push(
          await createClinicalOrder(page, {
            testIds: [testId],
            specimenName: "Plasma",
          }),
        );
      }
      const accessions = orders.map((order) => order.accession);
      const emitted = await writeResultsFile(
        page.request,
        "quantstudio7",
        directory,
        accessions,
      );
      for (const accession of accessions) {
        await expect
          .poll(() => waiting(page, analyzer, accession))
          .toBeGreaterThan(0);
      }

      await reviewAndSave(
        story,
        analyzer,
        accessions,
        "Each well's result waits here, matched to its order. The reviewer checks them and saves.",
      );
      // A viral load is saved in whole copies.
      const copies = (accession: string) =>
        Math.round(
          Number(emitted.find((row) => row.sampleId === accession)!.result),
        );
      for (const order of orders) {
        await expect
          .poll(async () =>
            Number(await savedValue(page, order, testId, "HIV-1 viral load")),
          )
          .toBe(copies(order.accession));
      }

      await showOnOrder(
        story,
        accessions[0],
        analyzer,
        ["HIV-1 Viral Load", String(copies(accessions[0]))],
        "Each order's Results screen now holds its value.",
      );
      await demo.verified(
        "All five viral loads from the plate are on their orders",
        "Set up on a watched folder, read from the workbook and accepted.",
      );
    },
  );
});
