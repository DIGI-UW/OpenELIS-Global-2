import { request as playwrightRequest } from "@playwright/test";
import { test, expect, type Page } from "../../../helpers/test-base";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-1786: User Management's Login name box never said what a login may hold
 * (30 characters, which characters, case-sensitive) and changed what the admin
 * typed: a space vanished as it was typed and a long paste was cut to 30
 * characters, so the login handed to the user could differ from the one saved.
 * The box now counts the characters, names the site's allowed characters, and
 * the saved notice names the stored login. The review round added: a second
 * save leaves one saved notice, and Validation Configuration refuses a list
 * of allowed characters it cannot read, which used to make every user save
 * answer a bare 500.
 *
 * Run with:
 *   cd frontend && npm run pw:test:core-foundational -- ogc-1786-login-name-limits
 */

const PASSWORD = "Pw!Passw0rd";

// The seeded username charset has no digits, so the unique suffix is letters.
const letters = (length: number) =>
  Array.from({ length }, () =>
    String.fromCharCode(97 + Math.floor(Math.random() * 26)),
  ).join("");

const loginName = (page: Page) => page.locator("#login-name");

const API = "/api/OpenELIS-Global";

/** The edit screen's address for a login, as "<systemUserId>-<loginUserId>". */
async function editIdOf(page: Page, login: string) {
  const menu = await (
    await page.request.get(
      `${API}/rest/SearchUnifiedSystemUserMenu?search=Y&startingRecNo=1&searchString=${encodeURIComponent(login)}&filter=`,
    )
  ).json();
  const row = (
    menu.menuList as {
      systemUserId: string;
      loginUserId: string;
      loginName: string;
    }[]
  ).find((user) => user.loginName === login);
  expect(row, `${login} should be listed`).toBeTruthy();
  return `${row!.systemUserId}-${row!.loginUserId}`;
}

async function addUser(page: Page, login: string, first: string, last: string) {
  await openAddUser(page);
  await loginName(page).fill(login);
  await page.locator("#login-password").fill(PASSWORD);
  await page.locator("#login-repeat-password").fill(PASSWORD);
  await page.locator("#first-name").fill(first);
  await page.locator("#last-name").fill(last);
  await page.locator('label[for="radio-5"]').click();
  await page.locator('[data-cy="saveButton"]').click();
  await expect(page.getByText(`User added. Login name: ${login}`)).toBeVisible({
    timeout: UI_TIMEOUT,
  });
}

/** The helper under the box for the shipped site setting. */
const helper = (count: number) =>
  `${count}/30 characters. Allowed: a-z àâçéèêëîïôûùüÿñæœ . _ @ - and spaces. Case-sensitive: the user signs in with exactly these capitals.`;

async function openAddUser(page: Page) {
  await page.goto(
    "/MasterListsPage/userEdit?ID=0&startingRecNo=1&roleFilter=",
    { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT },
  );
  await expect(loginName(page)).toBeVisible({ timeout: UI_TIMEOUT });
}

/**
 * Signs in as the sign-in page does and answers whose session it opened. The
 * context starts with no cookies: the project's admin storage state would
 * otherwise be signed over, ending the admin session the next tests reuse.
 */
async function signInAs(page: Page, login: string) {
  const origin = new URL(page.url()).origin;
  const signIn = await playwrightRequest.newContext({
    baseURL: origin,
    ignoreHTTPSErrors: true,
    storageState: { cookies: [], origins: [] },
  });
  try {
    const answered = await signIn.post(
      "/api/OpenELIS-Global/ValidateLogin?apiCall=true",
      { form: { loginName: login, password: PASSWORD } },
    );
    const session = await signIn.get("/api/OpenELIS-Global/session");
    const body = session.ok() ? await session.json() : {};
    return {
      status: answered.status(),
      loginName: body.loginName as string | undefined,
    };
  } finally {
    await signIn.dispose();
  }
}

test.describe("OGC-1786 Login name in User Management", () => {
  test("a login with a space is kept as typed, saved and signs in with exactly its capitals", async ({
    page,
  }) => {
    const login = `Pw Amina ${letters(6)}`;
    await openAddUser(page);

    await expect(page.getByText(helper(0))).toBeVisible();
    await loginName(page).pressSequentially(login);
    await expect(loginName(page)).toHaveValue(login);
    await expect(page.getByText(helper(login.length))).toBeVisible();

    await page.locator("#login-password").fill(PASSWORD);
    await page.locator("#login-repeat-password").fill(PASSWORD);
    await page.locator("#first-name").fill("Amina");
    await page.locator("#last-name").fill("Kato");
    await page.locator('label[for="radio-5"]').click();
    const saved = page.waitForResponse(
      (response) =>
        response.url().includes("/rest/UnifiedSystemUser") &&
        response.request().method() === "POST",
    );
    await page.locator('[data-cy="saveButton"]').click();
    expect(JSON.parse((await saved).request().postData()!).userLoginName).toBe(
      login,
    );
    await expect(
      page.getByText(`User added. Login name: ${login}`),
    ).toBeVisible({ timeout: UI_TIMEOUT });

    expect(await signInAs(page, login)).toEqual({
      status: 200,
      loginName: login,
    });
    expect(await signInAs(page, ` ${login} `)).toEqual({
      status: 200,
      loginName: login,
    });
    expect((await signInAs(page, login.toLowerCase())).status).toBe(401);
  });

  test("spaces around a login are dropped when the admin leaves the box", async ({
    page,
  }) => {
    const login = `pw trim ${letters(6)}`;
    await openAddUser(page);

    await loginName(page).pressSequentially(`  ${login} `);
    await expect(loginName(page)).toHaveValue(`  ${login} `);
    await page.locator("#login-password").click();

    await expect(loginName(page)).toHaveValue(login);
  });

  test("a login longer than 30 characters is kept whole, named too long and cannot be saved", async ({
    page,
  }) => {
    const login = `pw.long.${letters(28)}`;
    await openAddUser(page);
    await page.locator("#login-password").fill(PASSWORD);
    await page.locator("#login-repeat-password").fill(PASSWORD);
    await page.locator("#first-name").fill("Long");
    await page.locator("#last-name").fill("Login");

    await loginName(page).fill(login);

    await expect(loginName(page)).toHaveValue(login);
    await expect(loginName(page)).toHaveAttribute("aria-invalid", "true");
    await expect(
      page
        .locator(".cds--form-requirement")
        .filter({ hasText: "Login name can be at most 30 characters" }),
    ).toHaveText(
      `Login name can be at most 30 characters; this one has ${login.length}.`,
    );
    await expect(page.locator('[data-cy="saveButton"]')).toBeDisabled();
  });

  test("saving a user twice leaves one saved notice", async ({ page }) => {
    const login = `pw twice ${letters(6)}`;
    await addUser(page, login, "Twice", "Saved");

    await page.goto(
      `/MasterListsPage/userEdit?ID=${await editIdOf(page, login)}&startingRecNo=1`,
      { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT },
    );
    await expect(loginName(page)).toHaveValue(login, { timeout: UI_TIMEOUT });
    const updated = page.getByText(`User updated. Login name: ${login}`);
    for (let save = 1; save <= 2; save++) {
      const answered = page.waitForResponse(
        (response) =>
          response.url().includes("/rest/UnifiedSystemUser") &&
          response.request().method() === "POST",
      );
      await page.locator('[data-cy="saveButton"]').click();
      await answered;
      await expect(updated).toBeVisible({ timeout: UI_TIMEOUT });
    }

    await expect(updated).toHaveCount(1);
  });
});

test.describe("OGC-1786 allowed login characters in Validation Configuration", () => {
  const settingRow = (page: Page) =>
    page.locator("tr").filter({
      has: page.getByRole("cell", {
        name: "Allowed characters: user name",
        exact: true,
      }),
    });

  test("a list the server cannot read is refused naming it, and the setting keeps its value", async ({
    page,
  }) => {
    await page.goto("/MasterListsPage/ValidationConfigurationMenu", {
      waitUntil: "domcontentloaded",
      timeout: NAV_TIMEOUT,
    });
    const row = settingRow(page);
    await expect(row).toBeVisible({ timeout: UI_TIMEOUT });
    const before = (await row.getByRole("cell").last().innerText()).trim();

    await row.locator(".cds--radio-button__label").click();
    await page.getByRole("button", { name: "Modify" }).click();
    await expect(
      page.getByRole("heading", { name: "Edit Record" }),
    ).toBeVisible({ timeout: UI_TIMEOUT });
    await page.locator("#textInput").fill("z-a");
    const answered = page.waitForResponse(
      (response) =>
        response.url().includes("/rest/ValidationConfiguration") &&
        response.request().method() === "POST",
    );
    await page.getByRole("button", { name: "Save" }).click();
    await answered;

    await expect(
      page.getByText(
        'The allowed characters "z-a" can not be read. List the characters, write each range low to high (a-z, 0-9) and put a hyphen last, for example a-z0-9 ._@-',
      ),
    ).toBeVisible({ timeout: UI_TIMEOUT });
    await expect(
      page.getByRole("heading", { name: "Edit Record" }),
    ).toBeVisible();

    await page.goto("/MasterListsPage/ValidationConfigurationMenu", {
      waitUntil: "domcontentloaded",
      timeout: NAV_TIMEOUT,
    });
    await expect(settingRow(page).getByRole("cell").last()).toHaveText(before, {
      timeout: UI_TIMEOUT,
    });
  });
});
