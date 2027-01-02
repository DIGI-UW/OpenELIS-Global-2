import { randomInt, randomUUID } from "node:crypto";
import { expect, test } from "../../../helpers/test-base";
import { worklistFor } from "../../../helpers/analyzer-api";
import { seedNumericTests } from "../../../helpers/analyzer-catalog-api";
import { createClinicalOrder } from "../../../helpers/analyzer-clinical-order";
import { sendAstmRecords } from "../../../helpers/analyzer-native-traffic";
import { API, send, type Draft } from "../../../helpers/analyzer-profile-api";
import { showSample } from "../../../helpers/analyzer-review";
import { activateShippedAnalyzer } from "../../../helpers/analyzer-setup-flow";
import { deactivateAnalyzerByName } from "../../../helpers/deactivate-analyzer";

/**
 * OGC-1685: some ASTM analyzers (the Sysmex XN-L) send the specimen ID in
 * O.4.3, not in O.3. The type editor names that field as the type's Specimen
 * ID part, and the Bridge files each sample of a message under the ID it
 * reads there, never under what O.3 carries. The type also ships a test with
 * no standard code, which setup offers and leaves for Verify.
 */
test("an ASTM type that names its Specimen ID field files each sample under it", async ({
  page,
}) => {
  test.setTimeout(300_000);
  const run = randomUUID().slice(0, 8);
  const name = `Specimen ID field ${run}`;
  const senderId = `SPECIMEN-${run}`;
  const loinc = `${randomInt(1_000_000, 9_000_000)}-1`;
  await page.goto("/", { waitUntil: "domcontentloaded" });
  const [counted] = await seedNumericTests(
    page,
    run,
    [{ name: `Organism count ${run}`, loinc }],
    {
      testSection: "Molecular Biology",
      sampleType: "Sputum",
      reportingDecimalPlaces: 0,
    },
  );

  const shipped = (
    (await (await page.request.get(`${API}/analyzer-types`)).json()) as {
      types: Array<{ profileId: string; revision: number; status: string }>;
    }
  ).types.find(
    (type) =>
      type.profileId === "cepheid-genexpert-astm" && type.status === "ACTIVE",
  );
  expect(shipped, "the shipped GeneXpert type").toBeTruthy();
  const draft: Draft = await send(
    page,
    "post",
    "/analyzer-types/cepheid-genexpert-astm/duplicate",
    { sourceRevision: shipped!.revision, displayName: name },
  );
  const saved = await send(
    page,
    "put",
    `/analyzer-types/drafts/${draft.draftId}`,
    {
      profile: {
        ...draft.profile,
        default_test_mappings: [
          { test_code: "ORG", loinc, unit: "", result_type: "quantitative" },
          { test_code: "CNT", unit: "", result_type: "quantitative" },
        ],
      },
    },
  );
  expect(saved.validationIssues || []).toEqual([]);

  await page.goto(`/analyzers/types/drafts/${draft.draftId}`);
  const editor = page.getByTestId("analyzer-type-draft-page");
  const specimenId = editor.getByRole("textbox", {
    name: "Specimen ID",
    exact: true,
  });
  await expect(specimenId).toHaveValue("");
  await specimenId.fill("O.4.3");
  await editor
    .getByRole("button", { name: "Save and validate settings", exact: true })
    .click();
  await expect(
    editor.getByText("Settings saved", { exact: true }),
  ).toBeVisible();
  await page.reload({ waitUntil: "domcontentloaded" });
  await expect(specimenId).toHaveValue("O.4.3");
  const publish = editor.getByRole("button", {
    name: "Publish type",
    exact: true,
  });
  await expect(publish).toBeEnabled();
  await publish.click();
  await expect(page).toHaveURL(/\/analyzers\/types$/);

  const analyzer = await activateShippedAnalyzer(
    page,
    {
      displayName: name,
      profileId: draft.profile.profileMeta.id,
      revision: 1,
      labUnit: "Molecular Biology",
    },
    name,
    { senderId },
    {
      atAssays: async () => {
        const codeless = page.getByTestId("analyzer-assay-CNT");
        await expect(codeless).toContainText(
          "No standard code: choose its test in Verify",
        );
        await expect(codeless.getByRole("checkbox")).toBeChecked();
      },
      assaysOff: ["CNT"],
    },
  );

  try {
    const orders = [];
    for (let index = 0; index < 2; index += 1) {
      orders.push(
        await createClinicalOrder(page, {
          testIds: [counted.id],
          specimenName: "Sputum",
        }),
      );
    }
    const decoy = `DECOY-${run}`;
    await sendAstmRecords(page, analyzer.id, senderId, [
      "P|1",
      `O|1||^^${orders[0].accession}^B|`,
      "R|1|^^^ORG^Organism count^1|^1639|",
      "P|2",
      `O|1|${decoy}|^^${orders[1].accession}^B|`,
      "R|1|^^^ORG^Organism count^1|^562|",
    ]);

    const staged = async (accession: string) =>
      (await worklistFor(page, analyzer.id, accession)).map((row) => ({
        value: row.rawResultValue,
        testId: row.testId,
        held: Boolean(row.importIssueReason),
      }));
    const expected = [
      { accession: orders[0].accession, value: "1639" },
      { accession: orders[1].accession, value: "562" },
    ];
    for (const { accession, value } of expected) {
      await expect
        .poll(() => staged(accession), { timeout: 60_000 })
        .toEqual([{ value, testId: counted.id, held: false }]);
    }
    expect(await staged(decoy), "nothing is filed under O.3").toEqual([]);

    await page.goto(`/analyzers/${analyzer.id}/results`);
    for (const { accession, value } of expected) {
      await expect(await showSample(page, accession)).toContainText(value);
    }
  } finally {
    await deactivateAnalyzerByName(page, name);
  }
});
