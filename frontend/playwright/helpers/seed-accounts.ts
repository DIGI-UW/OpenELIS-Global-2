import type { Browser } from "@playwright/test";
import { API_PREFIX, apiPost } from "./admin-ui";
import { withAuthedPage } from "./api-session";

export type Account = {
  login: string;
  first: string;
  last: string;
  /** Global roles, by the name the screen shows. */
  roles: string[];
};

/** The password every seeded account signs in with. */
export const ACCOUNT_PASSWORD = "Pw!Passw0rd";

const USER_ENDPOINT = "/rest/UnifiedSystemUser";

/** Creates the accounts as the shared admin user, through the screen's own endpoint. */
export async function seedAccounts(
  browser: Browser,
  accounts: Account[],
): Promise<void> {
  await withAuthedPage(browser, async (page) => {
    const form = await (
      await page.request.get(
        `${API_PREFIX}${USER_ENDPOINT}?ID=0&startingRecNo=1&roleFilter=`,
      )
    ).json();
    const roles = form.globalRoles as { roleId: string; roleName: string }[];
    for (const account of accounts) {
      await apiPost(page, USER_ENDPOINT, {
        ...form,
        globalRoles: undefined,
        labUnitRoles: undefined,
        testSections: undefined,
        userLoginName: account.login,
        userFirstName: account.first,
        userLastName: account.last,
        userPassword: ACCOUNT_PASSWORD,
        confirmPassword: ACCOUNT_PASSWORD,
        allowCopyUserRoles: "N",
        selectedRoles: account.roles.map((name) => {
          const role = roles.find((candidate) => candidate.roleName === name);
          if (!role) throw new Error(`no global role named "${name}"`);
          return role.roleId;
        }),
      });
    }
  });
}

/** Deactivates the accounts by login; a login that was never created is skipped. */
export async function deactivateAccounts(
  browser: Browser,
  logins: string[],
): Promise<void> {
  await withAuthedPage(browser, async (page) => {
    for (const login of logins) {
      const { menuList } = await (
        await page.request.get(
          `${API_PREFIX}/rest/SearchUnifiedSystemUserMenu?search=Y&startingRecNo=1&searchString=${login}&filter=`,
        )
      ).json();
      const listed = (
        menuList as { loginName: string; combinedUserID: string }[]
      ).find((user) => user.loginName === login);
      if (!listed) continue;
      await apiPost(page, "/rest/DeleteUnifiedSystemUser", {
        selectedIDs: [listed.combinedUserID],
      });
    }
  });
}
