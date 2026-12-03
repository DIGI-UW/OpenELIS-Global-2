import { randomUUID } from "node:crypto";
import type { Locator, Page, TestInfo } from "@playwright/test";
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

type Story = { page: Page; demo: DemoPresentation; testInfo: TestInfo };

/** A still of one screen for the recording's write-up, without the narration or the page header over it. */
async function still({ demo, testInfo }: Story, name: string, of: Locator) {
  if (!demo.isVideo) return;
  await testInfo.attach(name, {
    body: await of.screenshot({
      animations: "disabled",
      style:
        "#e2e-caption, #e2e-scene-label, .cds--header { visibility: hidden; }",
    }),
    contentType: "image/png",
  });
}

/**
 * Add an analyzer on a shipped type through the four setup steps, narrating
 * each: Analyzer, Connect, Assays, Verify. `connect` fills the Connect step.
 */
async function setUp(
  story: Story,
  profile: ShippedProfile,
  name: string,
  connect: { say: string; fill: (setup: AnalyzerSetupPage) => Promise<void> },
): Promise<Analyzer> {
  const { page, demo } = story;
  const list = new AnalyzerListPage(page);
  const setup = new AnalyzerSetupPage(page);
  await list.goto();
  await demo.caption("Analyzers List: Add Analyzer opens setup.");
  await list.clickAdd();
  await setup.expectOpen();

  await demo.caption(
    "Analyzer: choose the analyzer type for this model, name the analyzer and give it a lab unit.",
  );
  await setup.selectProfile(profile.displayName, profile);
  await setup.fillName(name);
  await setup.selectLabUnit(profile.labUnit);
  await still(story, "1-instrument", setup.surface);
  await setup.continueToConnect();

  await demo.caption(connect.say);
  await connect.fill(setup);
  await still(story, "2-connect", setup.surface);
  await setup.continueToAssays();

  await demo.caption(
    "Assays: the assays this instrument runs are on. Turn off any this lab does not use.",
  );
  await still(story, "3-assays", setup.surface);
  await page.getByRole("button", { name: "Continue to Verify" }).click();
  await expect(page).toHaveURL(
    (url) => url.searchParams.get("setup") === "verify",
  );

  const mapping = (await (
    await page.request.get(
      `${API}/analyzer-types/${profile.profileId}/mapping?revision=${profile.revision}`,
    )
  ).json()) as { confirmation: { state: string } };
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
    await confirm.click();
    await expect(page.getByText("Mappings confirmed")).toBeVisible();
  }
  const finish = page.getByRole("button", { name: "Finish and activate" });
  await expect(finish).toBeEnabled();
  await still(story, "4-verify", setup.surface);

  await demo.caption("Finish and activate: the analyzer now receives results.");
  await finish.click();
  const analyzer = await analyzerByName(page, name, profile.profileId);
  const row = page.getByTestId(`analyzer-row-${analyzer.id}`);
  await expect(row).toContainText("Active");
  await demo.highlight(row);
  await still(story, "5-active", row);
  return analyzer;
}

/** How many results this analyzer has waiting for these lab numbers. */
const waiting = async (page: Page, analyzer: Analyzer, accession: string) =>
  (await worklistFor<WorklistRow>(page, analyzer.id, accession)).length;

/** The order's Results screen, with the row the analyzer's result landed on. */
async function showOnOrder(
  story: Story,
  accession: string,
  analyzer: Analyzer,
  expected: string[],
) {
  const { page, demo } = story;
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
  await demo.highlight(row);
  await still(story, "7-on-the-order", row);
}

test.describe("An analyzer from Add Analyzer to its first accepted result", () => {
  test.describe.configure({ timeout: 240000 });

  test(
    "a GeneXpert is set up over ASTM and its first viral load is accepted onto the order",
    { tag: ["@evidence", "@astm", "@setup"] },
    async ({ page }, testInfo) => {
      const story = {
        page,
        testInfo,
        demo: createDemoPresentation(page, testInfo),
      };
      const { demo } = story;
      const run = randomUUID().slice(0, 8);
      const sender = `GX-LAB-${run}`;
      await demo.intro(
        "GeneXpert over ASTM: from setup to a first result",
        "Add the analyzer, connect it, confirm its mappings, then accept a result.",
      );
      const analyzer = await setUp(story, GENEXPERT, `GeneXpert ${run}`, {
        say: "Connect: enter the system name this instrument sends in its ASTM messages.",
        fill: (setup) => setup.fillSenderId(sender),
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

      await demo.caption(
        "The result waits on the analyzer's review screen. The reviewer accepts it and saves.",
      );
      await acceptAll(page, analyzer, [order.accession], { demo });
      await expect
        .poll(() => savedValue(page, order, testId, "HIV-1 viral load"))
        .toBe("1010");

      await demo.caption("The order's Results screen now holds the value.");
      await showOnOrder(story, order.accession, analyzer, [
        "HIV-1 Viral Load",
        "1010",
      ]);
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
      const story = {
        page,
        testInfo,
        demo: createDemoPresentation(page, testInfo),
      };
      const { demo } = story;
      const run = randomUUID().slice(0, 8);
      const sender = `BC-LAB-${run}`;
      await demo.intro(
        "Mindray BC-5380 over HL7: from setup to a first result",
        "Add the analyzer, connect it, confirm its mappings, then accept a CBC.",
      );
      const analyzer = await setUp(story, BC5380, `BC-5380 ${run}`, {
        say: "Connect: enter the system name this instrument sends in its HL7 messages.",
        fill: (setup) => setup.fillSenderId(sender),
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

      await demo.caption(
        "Every parameter of the count waits on the review screen. The reviewer accepts them and saves.",
      );
      await acceptAll(page, analyzer, [order.accession], { demo });
      for (const { test: parameter, value } of BC5380_CBC) {
        await expect
          .poll(() => savedValue(page, order, testIds.get(parameter)!), {
            message: `Saved ${parameter}`,
          })
          .toBe(value);
      }

      await demo.caption("The order's Results screen now holds the count.");
      await showOnOrder(story, order.accession, analyzer, [
        "White Blood Cells",
        "9.81",
      ]);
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
      const story = {
        page,
        testInfo,
        demo: createDemoPresentation(page, testInfo),
      };
      const { demo } = story;
      const run = randomUUID().slice(0, 8);
      const directory = `/data/analyzer-imports/quantstudio/incoming/${run}`;
      await demo.intro(
        "QuantStudio by results file: from setup to a first result",
        "Add the analyzer, name the folder it exports to, confirm its mappings, then accept a plate.",
      );
      const analyzer = await setUp(story, QUANTSTUDIO, `QuantStudio ${run}`, {
        say: "Connect: enter the folder this instrument exports its results workbook to. The Bridge watches it.",
        fill: (setup) => setup.fillImportDirectory(directory),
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

      await demo.caption(
        "Each well's result waits on the review screen. The reviewer accepts them and saves.",
      );
      await acceptAll(page, analyzer, accessions, { demo });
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

      await demo.caption("Each order's Results screen now holds its value.");
      await showOnOrder(story, accessions[0], analyzer, [
        "HIV-1 Viral Load",
        String(copies(accessions[0])),
      ]);
      await demo.verified(
        "All five viral loads from the plate are on their orders",
        "Set up on a watched folder, read from the workbook and accepted.",
      );
    },
  );
});
