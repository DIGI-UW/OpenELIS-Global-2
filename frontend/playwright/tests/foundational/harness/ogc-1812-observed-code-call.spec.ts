import { randomUUID } from "node:crypto";
import { expect, test } from "../../../helpers/test-base";
import { withAuthedPage } from "../../../helpers/api-session";
import {
  worklistFor,
  type Analyzer,
  type WorklistRow,
} from "../../../helpers/analyzer-api";
import { activeTestId } from "../../../helpers/analyzer-catalog-api";
import { createClinicalOrder } from "../../../helpers/analyzer-clinical-order";
import {
  applyMappings,
  confirmMapping,
  mappingRow,
  saveMapping,
} from "../../../helpers/analyzer-mapping-page";
import { sendGeneXpertFixture } from "../../../helpers/analyzer-native-traffic";
import { showSample } from "../../../helpers/analyzer-review";
import { activateShippedGeneXpert } from "../../../helpers/analyzer-setup-flow";

/**
 * OGC-1812: an assay renamed on the instrument reaches OpenELIS under a code
 * the analyzer type does not declare. Its call is coded only as a v3
 * interpretation, while the lab's answer carries LOINC, SNOMED and CIEL
 * codes. Once the operator maps the code's number and call on the analyzer's
 * mapping page, applying the mapping releases the call instead of holding it
 * as an invalid result mapping. A record of the code still unmapped links to
 * its own row on the mapping page.
 */

type StagedRow = WorklistRow & { componentLabel?: string | null };

const CODE = "HIV-1_VL 2 2 2";

test.describe("A call on a code the analyzer type does not declare", () => {
  const run = randomUUID().slice(0, 8);
  const senderId = `GX-1812-${run}`;
  let analyzer: Analyzer;

  test.beforeAll(async ({ browser }) => {
    analyzer = await withAuthedPage(browser, (page) =>
      activateShippedGeneXpert(page, `Observed GeneXpert ${run}`, senderId),
    );
  });

  const sendRenamed = async (page: Parameters<typeof worklistFor>[0]) => {
    const order = await createClinicalOrder(page, {
      testIds: [await activeTestId(page, "HIV-1 Viral Load", "Plasma")],
      specimenName: "Plasma",
    });
    await sendGeneXpertFixture(
      page,
      analyzer.id,
      order.accession,
      { assay: "hivvl", outcome: "below-40" },
      senderId,
      { HIVVL: CODE },
    );
    await expect
      .poll(
        async () =>
          (await worklistFor(page, analyzer.id, order.accession)).length,
      )
      .toBeGreaterThan(0);
    return order.accession;
  };

  test("is released once the operator maps the code's number and call", async ({
    page,
  }) => {
    const accession = await sendRenamed(page);

    await page.goto(`/analyzers/${analyzer.id}/mapping`);
    const row = await mappingRow(page, CODE);
    await row
      .getByRole("combobox", {
        name: `OpenELIS test for ${CODE}`,
        exact: true,
      })
      .fill("HIV-1 Viral Load");
    await page.getByRole("option", { name: /^HIV-1 Viral Load · / }).click();
    await row
      .getByRole("combobox", {
        name: `Call result for ${CODE} goes to`,
        exact: true,
      })
      .click();
    await page.getByRole("option", { name: "HIV-1 call", exact: true }).click();
    await row
      .getByRole("combobox", {
        name: "OpenELIS result for DETECTED",
        exact: true,
      })
      .click();
    await page.getByRole("option", { name: "Detected", exact: true }).click();
    await saveMapping(page);
    await confirmMapping(page);
    await applyMappings(page);

    await expect
      .poll(async () => {
        const rows = await worklistFor<StagedRow>(page, analyzer.id, accession);
        const call = rows.find(
          (staged) => staged.componentLabel === "HIV-1 call",
        );
        return call ? (call.importIssueReason ?? "released") : "no call";
      })
      .toBe("released");

    await page.goto(`/analyzers/${analyzer.id}/results`);
    const sample = await showSample(page, accession);
    const decided = sample.getByRole("list", { name: /to decide$/ });
    await expect(decided).toContainText("<40.00");
    await expect(decided).toContainText("HIV-1 call");
    await expect(decided).toContainText("Detected");
    await expect(
      sample.getByRole("region", { name: /held results?$/ }),
    ).not.toContainText("DETECTED");
  });

  test("a held record of the code opens its own row on the mapping page", async ({
    page,
  }) => {
    const accession = await sendRenamed(page);

    await page.goto(`/analyzers/${analyzer.id}/results`);
    const sample = await showSample(page, accession);
    await sample
      .getByRole("region", { name: /held results?$/ })
      .getByRole("listitem")
      .filter({ hasText: "38.4" })
      .getByRole("link", { name: "Review analyzer mapping" })
      .click();

    await expect(page).toHaveURL(/focusSubIdentity=HIV-1%26Ct/);
    await expect(
      page.getByRole("combobox", {
        name: `OpenELIS test for ${CODE} HIV-1&Ct`,
        exact: true,
      }),
    ).toBeFocused();
  });
});
