import type { Route } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import { csrfToken } from "../../../helpers/api-session";
import {
  createLabUnitUser,
  userPassword,
} from "../../../helpers/lab-unit-users";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";
import { SiteInformationPage } from "../../../fixtures/esig-admin";

/**
 * Choosing a lab unit at login.
 *
 * With "Require a lab unit at login" on, a user who is not an administrator
 * picks a lab unit on the landing page before working. The requirement comes
 * with the configuration, which can load after the session; the user must be
 * sent to choose a unit all the same. Continue must leave the page only once
 * the unit is saved to the session: leaving earlier can cancel the save, and
 * the next page then sends the user back to choose again, without end.
 *
 * The server stores the chosen unit only while the setting is on, so the
 * test turns the real setting on through the admin page and puts it back as
 * it found it at the end. Administrators are never sent to choose, so the
 * admin session the other steps use is not affected. The configuration
 * requests of the user's browser are held for a moment before they are sent,
 * so that they answer after the session, and the save is held the same way so
 * that leaving before it answers would always cancel it.
 *
 * The user the spec adds stays, as user accounts are never deleted.
 */

const API = "/api/OpenELIS-Global";
const TC = `${API}/rest/test-catalog`;
const SETTING = "requireLabUnitAtLogin";

test.describe("Lab unit at login", () => {
  test("a late-loading requirement still sends the user to choose a lab unit, and Continue saves it before leaving", async ({
    page,
    browser,
    baseURL,
  }) => {
    test.setTimeout(90_000);
    const headers = { "X-CSRF-Token": await csrfToken(page) };
    const units = (await (
      await page.request.get(`${TC}/lab-units`)
    ).json()) as { id: string; isActive?: boolean }[];
    const active = units.find((u) => u.isActive);
    expect(active, "an active lab unit").toBeTruthy();
    const username = await createLabUnitUser(
      page,
      headers,
      String(active!.id),
      "Results",
      "pwunit",
    );

    const settings = new SiteInformationPage(page);
    await settings.goto();
    const wasOn = /true/i.test(await settings.getSettingValue(SETTING));
    if (!wasOn) {
      await settings.setBooleanSetting(SETTING, true);
    }

    const context = await browser.newContext({
      ignoreHTTPSErrors: true,
      baseURL,
      storageState: { cookies: [], origins: [] },
    });
    try {
      const holdThenSend = async (route: Route) => {
        await new Promise((resolve) => setTimeout(resolve, 1500));
        await route.continue().catch(() => undefined);
      };
      await context.route("**/rest/*configuration-properties", holdThenSend);
      await context.route("**/rest/setUserLoginLabUnit/**", holdThenSend);
      const user = await context.newPage();
      await user.goto("/login");
      await user.locator("#loginName").fill(username);
      await user.locator("#password").fill(userPassword);
      await user.locator('[data-cy="loginButton"]').click();
      await expect(user).toHaveURL(/\/landing$/, { timeout: NAV_TIMEOUT });

      const unit = user.locator(".department-item").first();
      await expect(unit).toBeVisible({ timeout: UI_TIMEOUT });
      const unitName = (await unit.innerText()).trim();
      await unit.click();
      await user.getByRole("button", { name: "Continue" }).click();

      await expect
        .poll(
          async () =>
            (await (await user.request.get(`${API}/session`)).json())
              .loginLabUnit,
          { timeout: NAV_TIMEOUT },
        )
        .toBe(unitName);
      await expect(user).toHaveURL(/\/$/, { timeout: NAV_TIMEOUT });
      await expect(user.getByRole("main")).not.toContainText(
        "Please select a unit to continue",
        { timeout: UI_TIMEOUT },
      );
    } finally {
      await context.close();
      if (!wasOn) {
        await settings.goto();
        await settings.setBooleanSetting(SETTING, false);
      }
    }
  });
});
