import {
  test,
  expect,
  type Locator,
  type Page,
} from "../../../helpers/test-base";
import {
  createDemoPresentation,
  type DemoPresentation,
} from "../../../helpers/demo-presentation";
import { clickAndAwaitPost, letterSuffix } from "../../../helpers/admin-ui";
import {
  ACCOUNT_PASSWORD,
  deactivateAccounts,
  seedAccounts,
  type Account,
} from "../../../helpers/seed-accounts";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";

/**
 * What a User Account Administrator can and cannot do, and how repeated failed
 * sign-ins are held back. Every step on screen is taken by an account that is
 * not a Global Administrator; the Global Administrator session only prepares
 * the accounts and deactivates them afterwards.
 *
 * Record with: npm run pw:test:core-demo-video -- account-administration
 */

const FAILURES_ALLOWED = 10;

async function submitSignIn(
  page: Page,
  demo: DemoPresentation,
  login: string,
  password: string,
) {
  await page.locator("#loginName").fill(login);
  await page.locator("#password").fill(password);
  const button = page.locator('[data-cy="loginButton"]');
  await demo.point(button);
  await clickAndAwaitPost(page, /\/ValidateLogin/, () => button.click());
}

async function signIn(page: Page, demo: DemoPresentation, account: Account) {
  await page.goto("/login", { waitUntil: "domcontentloaded" });
  await expect(page.locator("#loginName")).toBeVisible({
    timeout: NAV_TIMEOUT,
  });
  await submitSignIn(page, demo, account.login, ACCOUNT_PASSWORD);
  await expect(page).toHaveURL(/\/$/, { timeout: NAV_TIMEOUT });
  await expect(
    page.getByRole("navigation", { name: "Side navigation" }),
  ).toBeVisible({ timeout: NAV_TIMEOUT });
}

const userManagementHeading = (page: Page) =>
  page.getByRole("heading", { name: "User Management", exact: true });

/** Opens the user list, narrows it to one login and returns its row. */
async function findAccount(page: Page, login: string): Promise<Locator> {
  await page.goto("/MasterListsPage/userManagement", {
    waitUntil: "domcontentloaded",
  });
  await expect(userManagementHeading(page)).toBeVisible({
    timeout: NAV_TIMEOUT,
  });
  await page.locator("#user-name-search-bar").fill(login);
  const row = page
    .getByRole("row")
    .filter({ has: page.getByRole("cell", { name: login, exact: true }) });
  await expect(row).toHaveCount(1, { timeout: UI_TIMEOUT });
  await expect(page.getByRole("row")).toHaveCount(2);
  return row;
}

async function lockAccount(page: Page, demo: DemoPresentation, login: string) {
  const row = await findAccount(page, login);
  await demo.point(row);
  await row.click();
  const modify = page.locator('[data-cy="modify-button"]');
  await demo.point(modify);
  await modify.click();
  await expect(page.locator("#login-name")).toHaveValue(login, {
    timeout: UI_TIMEOUT,
  });
  const locked = page.locator('label[for="radio-1"]');
  await demo.point(locked);
  await locked.click();
  await expect(page.locator("#radio-1")).toBeChecked();
  await save(page, demo);
}

async function save(page: Page, demo: DemoPresentation) {
  const button = page.locator('[data-cy="saveButton"]');
  await expect(button).toBeEnabled({ timeout: UI_TIMEOUT });
  await demo.point(button);
  await clickAndAwaitPost(page, /\/rest\/UnifiedSystemUser$/, () =>
    button.click(),
  );
}

/** Outlines an error message while the caption shows: the page removes it after a few seconds. */
async function pointOutMessage(
  demo: DemoPresentation,
  message: Locator,
  caption: string,
) {
  await Promise.all([demo.highlight(message, 2000), demo.caption(caption)]);
}

// The story is told by accounts it creates, never by the shared admin session.
test.use({ storageState: { cookies: [], origins: [] } });

test.describe("Account administration", () => {
  let created: string[] = [];

  test.beforeEach(() => {
    created = [];
  });

  test.afterEach(async ({ browser }) => {
    await deactivateAccounts(browser, created);
  });

  test("an account administrator manages lab accounts but not Global Administrators", async ({
    page,
    browser,
  }, testInfo) => {
    test.setTimeout(240_000);
    const demo = createDemoPresentation(page, testInfo);
    const suffix = letterSuffix().toLowerCase();
    const manager = {
      login: `manager_${suffix}`,
      first: "Accounts",
      last: `Manager ${suffix}`,
      roles: ["User Account Administrator"],
    };
    const director = {
      login: `director_${suffix}`,
      first: "Global",
      last: `Admin ${suffix}`,
      roles: ["Global Administrator"],
    };
    const technician = {
      login: `tech_${suffix}`,
      first: "Lab",
      last: `Technician ${suffix}`,
    };
    created = [technician.login, director.login, manager.login];

    await page.goto("/login", { waitUntil: "domcontentloaded" });
    await demo.intro(
      "Account administration",
      "What a User Account Administrator can do, and where the server stops them",
    );
    await seedAccounts(browser, [manager, director]);

    await test.step("User Management is the only admin page offered", async () => {
      await signIn(page, demo, manager);
      await demo.caption(
        "Signed in as a User Account Administrator, who is not a Global Administrator",
      );
      await page.goto("/MasterListsPage", { waitUntil: "domcontentloaded" });
      await expect(userManagementHeading(page)).toBeVisible({
        timeout: NAV_TIMEOUT,
      });
      await demo.caption("Of the admin pages, only User Management is offered");
      const sideNav = page.getByRole("navigation", { name: "Side navigation" });
      await expect(
        sideNav.getByRole("link", { name: "User Management" }),
      ).toBeVisible();
      await expect(
        sideNav.getByRole("link", { name: "Organization Management" }),
      ).toHaveCount(0);
      await demo.highlight(
        sideNav.getByRole("link", { name: "User Management" }),
      );

      await demo.caption(
        "Going straight to another admin page leads back to User Management",
      );
      await page.goto("/MasterListsPage/organizationManagement", {
        waitUntil: "domcontentloaded",
      });
      await expect(page).toHaveURL(/\/MasterListsPage\/userManagement$/, {
        timeout: NAV_TIMEOUT,
      });
      await expect(userManagementHeading(page)).toBeVisible();
      await demo.pause(1500);
    });

    await test.step("Create a lab account", async () => {
      await demo.caption("They can add an account for a lab technician");
      const add = page.locator('[data-cy="add-button"]');
      await demo.point(add);
      await add.click();
      await expect(
        page.getByRole("heading", { name: "Add User", exact: true }),
      ).toBeVisible({ timeout: UI_TIMEOUT });
      await page.locator("#login-name").fill(technician.login);
      await page.locator("#login-password").fill(ACCOUNT_PASSWORD);
      await page.locator("#login-repeat-password").fill(ACCOUNT_PASSWORD);
      await page.locator("#first-name").fill(technician.first);
      await page.locator("#last-name").fill(technician.last);

      await demo.caption("Global Administrator is not among the roles to give");
      const globalRoles = page.getByText("User Account Administrator", {
        exact: true,
      });
      await expect(globalRoles).toBeVisible();
      await expect(
        page.getByText("Global Administrator", { exact: true }),
      ).toHaveCount(0);
      await demo.point(globalRoles);
      await demo.pause(2000);

      await save(page, demo);
      const added = page.getByText(
        `User added. Login name: ${technician.login}`,
      );
      await expect(added).toBeVisible({ timeout: UI_TIMEOUT });
      await demo.highlight(added);
    });

    await test.step("Lock the lab account", async () => {
      await demo.caption("They can lock that account");
      await lockAccount(page, demo, technician.login);
      const updated = page.getByText(
        `User updated. Login name: ${technician.login}`,
      );
      await expect(updated).toBeVisible({ timeout: UI_TIMEOUT });
      await demo.highlight(updated);
    });

    await test.step("Locking a Global Administrator is refused", async () => {
      await demo.caption("Now the same change to a Global Administrator");
      await lockAccount(page, demo, director.login);
      const refusal = page.getByText(
        "Only a Global Administrator can change a Global Administrator or the admin account.",
      );
      await expect(refusal).toBeVisible({ timeout: UI_TIMEOUT });
      await pointOutMessage(
        demo,
        refusal,
        "The server refuses it and the page says why",
      );
    });

    await test.step("Deactivating a Global Administrator is refused", async () => {
      await demo.caption("Deactivating that account is refused as well");
      const row = await findAccount(page, director.login);
      await demo.point(row);
      await row.click();
      const deactivate = page.locator('[data-cy="deactivate-button"]');
      await demo.point(deactivate);
      await clickAndAwaitPost(page, /\/rest\/DeleteUnifiedSystemUser/, () =>
        deactivate.click(),
      );
      const refusal = page.getByText(
        "Only a Global Administrator can change a Global Administrator or the admin account.",
      );
      await expect(refusal).toBeVisible({ timeout: UI_TIMEOUT });
      await expect(
        page.getByText("User Deactivated Successfully."),
      ).toHaveCount(0);
      await pointOutMessage(demo, refusal, "Refused, for the same reason");
    });

    await test.step("The Global Administrator is untouched", async () => {
      await page.context().clearCookies();
      await demo.caption("The Global Administrator can still sign in");
      await signIn(page, demo, director);
      await demo.pause(2000);
      await demo.verified(
        "Lab accounts can be managed, Global Administrators cannot",
        "The server refused both changes",
      );
    });
  });

  test("repeated wrong passwords hold back one login and nobody else", async ({
    page,
    browser,
  }, testInfo) => {
    test.setTimeout(240_000);
    const demo = createDemoPresentation(page, testInfo);
    const suffix = letterSuffix().toLowerCase();
    const targeted = {
      login: `targeted_${suffix}`,
      first: "Targeted",
      last: `Account ${suffix}`,
      roles: ["User Account Administrator"],
    };
    const colleague = {
      login: `colleague_${suffix}`,
      first: "Colleague",
      last: `Account ${suffix}`,
      roles: ["User Account Administrator"],
    };
    created = [targeted.login, colleague.login];

    await page.goto("/login", { waitUntil: "domcontentloaded" });
    await demo.intro(
      "Guessing a password",
      "After ten wrong passwords, a login name is held back for a while",
    );
    await seedAccounts(browser, [targeted, colleague]);

    await test.step("Ten wrong passwords", async () => {
      await page.goto("/login", { waitUntil: "domcontentloaded" });
      await expect(page.locator("#loginName")).toBeVisible({
        timeout: NAV_TIMEOUT,
      });
      for (let attempt = 1; attempt <= FAILURES_ALLOWED; attempt++) {
        await demo.caption(`Wrong password ${attempt} of ${FAILURES_ALLOWED}`);
        await submitSignIn(page, demo, targeted.login, `wrong-${attempt}`);
        // Each refusal adds a message, and earlier ones fade in their own time.
        await expect(
          page.getByText("Username or Password are incorrect").last(),
        ).toBeVisible({ timeout: UI_TIMEOUT });
      }
    });

    await test.step("The right password is held back too", async () => {
      await demo.caption("Now the right password for the same login");
      await submitSignIn(page, demo, targeted.login, ACCOUNT_PASSWORD);
      const heldBack = page.getByText(
        "Too many sign-in attempts. Wait a few minutes and try again.",
      );
      await expect(heldBack).toBeVisible({ timeout: UI_TIMEOUT });
      await expect(page).toHaveURL(/\/login/);
      await pointOutMessage(
        demo,
        heldBack,
        "It is not checked: this login has to wait",
      );
    });

    await test.step("A colleague on the same computer still signs in", async () => {
      await demo.caption("A colleague on the same computer is not affected");
      await signIn(page, demo, colleague);
      await demo.pause(2000);
      await demo.verified(
        "Only the guessed login is held back",
        "Ten failures close it for up to 15 minutes, the default window",
      );
    });
  });
});
