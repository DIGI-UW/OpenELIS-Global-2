import { test, expect } from "../../../helpers/test-base";
import type { Page, TestInfo } from "@playwright/test";
import { seedFinalizedMicrobiologyCase } from "../../../helpers/seed-microbiology-data";
import { readMicrobiologyPatientReport } from "../../../helpers/microbiology-patient-report";
import {
  enterAndValidateAstRun,
  startAstRun,
} from "../../../helpers/microbiology-ast-reporting-workflow";
import { openMicrobiologyCaseScope } from "../../../helpers/microbiology-ui";
import { LONG_TIMEOUT } from "../../../helpers/timeouts";

const attachScreenshot = async (
  page: Page,
  testInfo: TestInfo,
  name: string,
) => {
  await testInfo.attach(name, {
    body: await page.screenshot({ fullPage: true }),
    contentType: "image/png",
  });
};

test.describe("Microbiology final-report amendments", () => {
  test("preserves the original report, publishes the correction, and relocks the case", async ({
    page,
  }, testInfo) => {
    test.setTimeout(120_000);
    const seeded = await seedFinalizedMicrobiologyCase(page);

    await test.step("Verify the original issued patient report", async () => {
      const { text, pdf } = await readMicrobiologyPatientReport(page, seeded);
      expect(text).toContain("ISO-1: Escherichia coli");
      expect(text).toContain("Ciprofloxacin (UAT) 4 mg/L Susceptible");
      await testInfo.attach("original-patient-report.pdf", {
        body: pdf,
        contentType: "application/pdf",
      });
    });

    await test.step("Open an amendment from its canonical URL", async () => {
      await page.goto(
        `/Microbiology/cases/${seeded.caseId}?section=amendment`,
        { waitUntil: "domcontentloaded" },
      );
      await expect(page).toHaveURL(
        new RegExp(`/Microbiology/cases/${seeded.caseId}\\?section=amendment$`),
      );
      await expect(
        page.getByRole("heading", { name: "Amendments" }),
      ).toBeVisible({ timeout: LONG_TIMEOUT });
      await expect(page.getByText("Final case is read-only")).toBeVisible();
      const openButton = page
        .getByTestId("microbiology-amendment-card")
        .getByRole("button", {
          name: "Open amendment",
          exact: true,
        });
      await expect(openButton).toBeDisabled();
      await page
        .getByLabel("Amendment reason")
        .fill("Correct identification after confirmatory testing");
      await expect(openButton).toBeEnabled();
      await openButton.click();
      await expect(
        page
          .getByTestId("microbiology-amendment-card")
          .getByText("Open amendment", { exact: true }),
      ).toBeVisible({ timeout: LONG_TIMEOUT });
      await expect(
        page.getByText(
          "Amendment opened; clinical corrections are now enabled",
        ),
      ).toBeVisible();
    });

    await test.step("Record a reasoned isolate re-identification", async () => {
      await openMicrobiologyCaseScope(page, "ISOLATES");
      await expect(page).toHaveURL(/scope=ISOLATES$/);
      await page.getByRole("button", { name: "Reidentify" }).click();
      const dialog = page.getByRole("dialog");
      const organism = dialog.getByRole("combobox", {
        name: "Organism",
        exact: true,
      });
      await expect(organism).toHaveValue(/Escherichia coli/);
      await organism.fill("Klebsiella pneumoniae (UAT)");
      await expect(
        dialog.getByRole("option", { name: /Klebsiella pneumoniae \(UAT\)/ }),
      ).toBeVisible();
      await organism.press("ArrowDown");
      await organism.press("Enter");
      await dialog
        .getByLabel("ID method", { exact: true })
        .selectOption({ label: "UAT micro culture" });
      const updateButton = dialog.getByRole("button", {
        name: "Save",
        exact: true,
      });
      await expect(updateButton).toBeDisabled();
      await dialog
        .getByLabel("Re-identification reason")
        .fill("MALDI-TOF repeat corrected the organism");
      await updateButton.click();
      await expect(dialog).toHaveCount(0, { timeout: LONG_TIMEOUT });
      const isolate = page.locator('[data-testid^="isolate-"]');
      await expect(
        isolate.getByRole("heading", { name: /ISO-1 — Klebsiella pneumoniae/ }),
      ).toBeVisible();
      await isolate
        .getByRole("button", { name: "Identification history", exact: true })
        .click();
      const history = isolate.getByRole("table", {
        name: "Identification history",
      });
      await expect(history).toContainText("Escherichia coli");
      await expect(history).toContainText("Klebsiella pneumoniae (UAT)");
      await expect(history).toContainText(
        "MALDI-TOF repeat corrected the organism",
      );
    });

    await test.step("Repeat susceptibility testing for the corrected organism", async () => {
      await openMicrobiologyCaseScope(page, "AST");
      await expect(
        page.getByTestId(`ast-run-${seeded.astRunId}`),
      ).toContainText("Repeat required", { timeout: LONG_TIMEOUT });
      const isolate = page.getByTestId(`ast-isolate-${seeded.isolateId}`);
      await startAstRun(page, isolate, seeded.activeBreakpointStandardId!);
      const corrected = isolate.locator(
        `[data-testid^="ast-run-"]:not([data-testid="ast-run-${seeded.astRunId}"])`,
      );
      await expect(corrected).toHaveCount(1, { timeout: LONG_TIMEOUT });
      await enterAndValidateAstRun(page, corrected, "4");
    });

    await test.step("Release and inspect immutable report versions", async () => {
      await openMicrobiologyCaseScope(page, "AMENDMENT");
      await expect(page).toHaveURL(/scope=AMENDMENT$/);
      await page
        .getByTestId("microbiology-amendment-card")
        .getByRole("button", { name: "Release amended report" })
        .click();
      await page
        .getByRole("dialog", { name: "Release amended report?" })
        .getByRole("button", { name: "Release amended report" })
        .click();
      await expect(
        page.getByText("Amended report released; the case is locked again"),
      ).toBeVisible({ timeout: LONG_TIMEOUT });
      const history = page.getByTestId("microbiology-amendment-card");
      await expect(history).toContainText("Version 1");
      await expect(history).toContainText("Version 2");
      await expect(history).toContainText("Corrects version 1");
      await expect(history).toContainText("Escherichia coli");
      await expect(history).toContainText("Klebsiella pneumoniae (UAT)");
      await attachScreenshot(page, testInfo, "amendment-version-history");
    });

    await test.step("Verify both patient results and the restored mutation lock", async () => {
      const { text, pdf } = await readMicrobiologyPatientReport(page, seeded);
      expect(text).toContain("ISO-1: Klebsiella pneumoniae (UAT)");
      expect(text).toContain("Ciprofloxacin (UAT) 4 mg/L Susceptible");
      expect(text).not.toContain("ISO-1: Escherichia coli");
      await testInfo.attach("amended-patient-report.pdf", {
        body: pdf,
        contentType: "application/pdf",
      });

      await page.goto(`/Microbiology/cases/${seeded.caseId}?section=isolates`, {
        waitUntil: "domcontentloaded",
      });
      await expect(page.getByText("Final case is read-only")).toBeVisible({
        timeout: LONG_TIMEOUT,
      });
      await expect(
        page.getByRole("button", { name: "Reidentify", exact: true }),
      ).toHaveCount(0);
      await expect(
        page.getByRole("button", { name: /^Pick isolate/ }),
      ).toHaveCount(0);
    });
  });
});
