/**
 * OGC-1749: every test screen stored is_reportable 'N', and the
 * microbiology report dropped those tests. A test kept that flag in the
 * database (catalog editor tests made before the fix, seeded tests), so the
 * spec puts the seeded initial assay, its order and its results in that state
 * and expects the validated result on the report screen and the patient
 * report. Only "In Lab Only" (in_lab_only) leaves a test out.
 */
import { expect, test } from "../../../helpers/test-base";
import { seedMicrobiologyInitialTestingCase } from "../../../helpers/seed-microbiology-data";
import { readMicrobiologyPatientReport } from "../../../helpers/microbiology-patient-report";
import {
  caseBarButton,
  openMicrobiologyCaseScope,
} from "../../../helpers/microbiology-ui";
import { signIfAsked } from "../../../helpers/results-nce-ui";
import { asInt, psql, SCHEMA } from "../../../helpers/db-container";
import { LONG_TIMEOUT } from "../../../helpers/timeouts";

const ASSAY = "UAT Microbiology initial assay";

test.describe("OGC-1749 a test stored as not reportable reaches the microbiology report", () => {
  test("validated result is selectable, previewed and printed", async ({
    page,
  }, info) => {
    test.setTimeout(240_000);
    const seeded = await seedMicrobiologyInitialTestingCase(page);
    const analysisId = asInt(seeded.analysisId, "analysisId");
    const testId = asInt(
      psql(`SELECT test_id FROM ${SCHEMA}.analysis WHERE id = ${analysisId};`),
      "testId",
    );
    const original = psql(
      `SELECT is_reportable FROM ${SCHEMA}.test WHERE id = ${testId};`,
    );
    psql(
      `UPDATE ${SCHEMA}.test SET is_reportable = 'N' WHERE id = ${testId};` +
        ` UPDATE ${SCHEMA}.analysis SET is_reportable = 'N' WHERE id = ${analysisId};`,
    );
    try {
      await page.goto(`/Microbiology/cases/${seeded.caseId}`, {
        waitUntil: "domcontentloaded",
      });
      const table = page.getByRole("table", {
        name: "Testing and results",
        exact: true,
      });
      await expect(table.getByText(ASSAY, { exact: true })).toBeVisible({
        timeout: LONG_TIMEOUT,
      });
      await table
        .getByRole("button", { name: "Enter or edit", exact: true })
        .click();
      const fields = table.getByRole("textbox", { name: /^Result for/ });
      await expect(fields).toHaveCount(2);
      await fields.nth(0).fill("12");
      await fields.nth(1).fill("34");
      await table
        .getByRole("button", { name: "Save results", exact: true })
        .click();
      await expect(
        table.getByText("Awaiting validation", { exact: true }),
      ).toBeVisible({ timeout: LONG_TIMEOUT });
      psql(
        `UPDATE ${SCHEMA}.result SET is_reportable = 'N' WHERE analysis_id = ${analysisId};`,
      );
      await page.reload({ waitUntil: "domcontentloaded" });
      await table
        .getByRole("button", { name: "Validate", exact: true })
        .click();
      await signIfAsked(page);
      await expect(table.getByText("Validated", { exact: true })).toBeVisible({
        timeout: LONG_TIMEOUT,
      });

      await openMicrobiologyCaseScope(page, "REPORT");
      const selected = page.getByRole("checkbox", { name: ASSAY, exact: true });
      await expect(selected).toBeChecked({ timeout: LONG_TIMEOUT });
      await expect(
        page.getByRole("heading", { name: ASSAY, level: 5 }),
      ).toBeVisible();
      const partial = caseBarButton(page, "Release partial report");
      await expect(partial).toBeEnabled();
      await partial.click();
      await expect(
        page.getByLabel("Report version", { exact: true }).locator("option"),
      ).toHaveCount(2, { timeout: LONG_TIMEOUT });

      const { text, pdf } = await readMicrobiologyPatientReport(page, seeded);
      expect(text).toContain(ASSAY);
      await info.attach("ogc-1749-patient-report.pdf", {
        body: pdf,
        contentType: "application/pdf",
      });
    } finally {
      psql(
        `UPDATE ${SCHEMA}.test SET is_reportable = '${original === "N" ? "N" : "Y"}' WHERE id = ${testId};`,
      );
    }
  });
});
