import { test, expect } from "../../../helpers/test-base";
import { NAV_TIMEOUT } from "../../../helpers/timeouts";

/**
 * Issue #3491: menu items and bookmarks on the four legacy workplan paths
 * should open the unified Batch Workplan page at /Workplan.
 */
const LEGACY_PATHS = [
  "/WorkplanByTest",
  "/WorkplanByPanel",
  "/WorkPlanByTestSection",
  "/WorkplanByPriority",
];

test.describe("Legacy workplan route migration", () => {
  for (const path of LEGACY_PATHS) {
    test(`${path} opens Batch Workplan`, async ({ page }) => {
      await page.goto(path, { waitUntil: "domcontentloaded" });
      await expect(page).toHaveURL(/\/Workplan$/, { timeout: NAV_TIMEOUT });
      await expect(
        page.getByRole("main").getByRole("heading", { name: "Batch Workplan" }),
      ).toBeVisible({ timeout: NAV_TIMEOUT });
    });
  }
});
