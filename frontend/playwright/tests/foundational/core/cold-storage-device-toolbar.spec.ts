import { test, expect } from "../../../helpers/test-base";
import { NAV_TIMEOUT } from "../../../helpers/timeouts";

test("device status filter stays usable on a narrow screen", async ({
  page,
}) => {
  await page.setViewportSize({ width: 375, height: 667 });
  await page.goto("/FreezerMonitoring", { waitUntil: "domcontentloaded" });
  const settings = page.getByRole("tab", { name: "Settings", exact: true });
  await expect(settings).toBeVisible({ timeout: NAV_TIMEOUT });
  await settings.click();

  const devices = page.getByRole("tabpanel", { name: "Device Management" });
  const filter = devices.getByRole("combobox", { name: "All Devices" });
  const add = devices.getByRole("button", { name: "Add New Device" });
  await add.scrollIntoViewIfNeeded();
  await expect(filter).toBeInViewport({ ratio: 1 });
  await expect(add).toBeInViewport({ ratio: 1 });

  await filter.click();
  await page.getByRole("option", { name: "Active Only", exact: true }).click();
  await expect(
    devices.getByRole("combobox", { name: "Active Only", exact: true }),
  ).toBeInViewport({ ratio: 1 });
});
