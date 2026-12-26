import { randomInt } from "node:crypto";
import type { Browser, BrowserContext, Page } from "@playwright/test";
import { expect } from "./test-base";
import { NAV_TIMEOUT } from "./timeouts";

const API = "/api/OpenELIS-Global";

export const userPassword = process.env.TEST_PASS || "adminADMIN!";

/** Capital letters from a secure source: they make up a login name. */
function loginLetters(length: number): string {
  return Array.from({ length }, () =>
    String.fromCharCode(65 + randomInt(26)),
  ).join("");
}

/**
 * Adds an active, non-admin user who holds one lab-unit role (for example
 * "Results" or "Validation") in one lab unit, through the user admin API the
 * admin pages use. Returns the login name. User accounts are never deleted,
 * so each call makes a new one with a random name.
 */
export async function createLabUnitUser(
  page: Page,
  headers: Record<string, string>,
  unitId: string,
  roleName: string,
  prefix: string,
): Promise<string> {
  const endpoint = `${API}/rest/UnifiedSystemUser`;
  const form = await (await page.request.get(endpoint)).json();
  const roleId = form.labUnitRoles.find(
    (role: { roleName: string }) => role.roleName === roleName,
  )?.roleId;
  expect(roleId, `the ${roleName} lab unit role`).toBeTruthy();
  const username = `${prefix}${loginLetters(8)}`;
  const created = await page.request.post(endpoint, {
    headers,
    data: {
      userLoginName: username,
      userPassword,
      confirmPassword: userPassword,
      userFirstName: roleName,
      userLastName: username,
      expirationDate: form.expirationDate,
      timeout: form.timeout,
      accountActive: "Y",
      accountDisabled: "N",
      accountLocked: "N",
      allowCopyUserRoles: "N",
      selectedRoles: [],
      selectedTestSectionLabUnits: { [unitId]: [roleId] },
    },
  });
  expect(await created.json()).toEqual({
    forward: "redirect:/UnifiedSystemUser",
  });
  return username;
}

/** A fresh browser context signed in as the user, on the home page. */
export async function signInAs(
  browser: Browser,
  baseURL: string,
  username: string,
): Promise<{ context: BrowserContext; page: Page }> {
  const context = await browser.newContext({
    ignoreHTTPSErrors: true,
    baseURL,
    storageState: { cookies: [], origins: [] },
  });
  const page = await context.newPage();
  await page.goto("/login");
  await page.locator("#loginName").fill(username);
  await page.locator("#password").fill(userPassword);
  await page.locator('[data-cy="loginButton"]').click();
  await expect(page).toHaveURL(/\/$/, { timeout: NAV_TIMEOUT });
  return { context, page };
}

/** The in-app notification messages of the user the page is signed in as. */
export async function notificationsOf(page: Page): Promise<string[]> {
  const response = await page.request.get(`${API}/rest/notifications`);
  expect(response.status()).toBe(200);
  return ((await response.json()) as { message: string }[]).map(
    (n) => n.message,
  );
}
