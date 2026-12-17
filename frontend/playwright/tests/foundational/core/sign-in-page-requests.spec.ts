import { Response } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import { NAV_TIMEOUT } from "../../../helpers/timeouts";

/**
 * The sign-in page asks the server nothing a signed-out session is refused.
 * A refused request is redirected to the server's login page, which answers
 * with a fresh session cookie; on a cold server that answer landed after a
 * quick sign-in, replaced the signed-in cookie and sent the user back to sign
 * in (seen as the Playwright auth setup failing on one CI shard).
 */
test.use({ storageState: { cookies: [], origins: [] } });

const API = "/api/OpenELIS-Global/";

test("the sign-in page sends no request the signed-out session is redirected from, and signing in at once lands on the home page", async ({
  page,
}) => {
  const username = process.env.TEST_USER || "admin";
  const password = process.env.TEST_PASS || "adminADMIN!";
  const usernameInput = page.locator("#loginName");
  const answersBeforeSignIn: Promise<Response | null>[] = [];
  let signingIn = false;
  page.on("request", (request) => {
    if (!signingIn && new URL(request.url()).pathname.startsWith(API)) {
      answersBeforeSignIn.push(request.response());
    }
  });

  const sessionAnswered = page.waitForResponse((response) =>
    response.url().includes(`${API}session`),
  );
  await page.goto("/login", { waitUntil: "domcontentloaded" });
  await sessionAnswered;
  await expect(usernameInput).toBeVisible({ timeout: NAV_TIMEOUT });

  signingIn = true;
  const redirected = (await Promise.all(answersBeforeSignIn))
    .filter(
      (response): response is Response =>
        response !== null &&
        response.status() >= 300 &&
        response.status() < 400,
    )
    .map((response) => new URL(response.url()).pathname);
  expect(redirected).toEqual([]);

  await usernameInput.fill(username);
  await page.locator("#password").fill(password);
  await page.locator('[data-cy="loginButton"]').click();

  await expect(page).toHaveURL(/\/$/, { timeout: NAV_TIMEOUT });
  await expect(
    page.getByRole("navigation", { name: "Side navigation" }),
  ).toBeVisible({ timeout: NAV_TIMEOUT });
  const session = await page.request.get(`${API}session`);
  expect((await session.json()).authenticated).toBe(true);
});

test("the page's periodic session check leaves the cursor in Password, so a password typed after a pause stays out of Username", async ({
  page,
}) => {
  await page.clock.install();
  await page.goto("/login", { waitUntil: "domcontentloaded" });
  const usernameInput = page.locator("#loginName");
  const passwordInput = page.locator("#password");
  await expect(usernameInput).toBeFocused({ timeout: NAV_TIMEOUT });

  await passwordInput.click();
  const sessionChecked = page.waitForResponse((response) =>
    response.url().endsWith(`${API}session`),
  );
  await page.clock.fastForward(11_000);
  await sessionChecked;
  await page.clock.runFor(1_000);
  await page.keyboard.type("secret");

  await expect(passwordInput).toBeFocused();
  await expect(passwordInput).toHaveValue("secret");
  await expect(usernameInput).toHaveValue("");
});
