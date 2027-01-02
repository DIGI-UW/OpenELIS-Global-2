import { test, expect } from "../../../helpers/test-base";
import { AnalyzerListPage } from "../../../fixtures/analyzer-list";

test.describe("Analyzer List Page", () => {
  let list: AnalyzerListPage;

  test.beforeEach(async ({ page }) => {
    list = new AnalyzerListPage(page);
    await list.goto();
    await list.expectLoaded();
  });

  test("loads with header, stats, and table", async () => {
    await expect(list.tableContainer).toBeVisible();
  });

  test("displays the operational summary", async ({ page }) => {
    for (const testId of [
      "stat-total",
      "stat-active",
      "stat-setup",
      "stat-needs-attention",
    ]) {
      await expect(page.getByTestId(testId)).toBeVisible();
    }
  });

  test("has Add Analyzer button", async () => {
    await expect(list.addButton).toBeVisible();
  });

  test("has search input and status filter", async ({ page }) => {
    await expect(list.searchInput).toBeVisible();
    await expect(
      page.locator('[data-testid="analyzer-status-filter"]'),
    ).toBeVisible();
  });

  test("table renders with column headers", async () => {
    const headers = list.table.locator("thead th");
    await expect(headers).toHaveCount(9);
    await expect(headers.filter({ hasText: "Next due" })).toHaveCount(1);
  });
});
