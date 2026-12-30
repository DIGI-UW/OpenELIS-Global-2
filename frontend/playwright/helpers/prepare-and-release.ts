import { expect, type Page } from "@playwright/test";
import { LONG_TIMEOUT, NAV_TIMEOUT, UI_TIMEOUT } from "./timeouts";

const API = "/api/OpenELIS-Global/rest";

/** The laboratory's sample acceptance mode for a lane: OFF, OPTIONAL or MANDATORY. */
export async function acceptanceMode(
  page: Page,
  lane: "clinical" | "environmental" | "vector" = "clinical",
): Promise<string> {
  const response = await page.request.get(
    `${API}/sample-acceptance-checklist/enforcement`,
  );
  expect(response.status()).toBe(200);
  const modes = (await response.json()) as Record<string, string>;
  return (modes[lane] || "OPTIONAL").toUpperCase();
}

/**
 * From Prepare Samples, saves the order's samples and, when the laboratory has
 * a Sample check, releases them for testing. The samples and their tests exist
 * from Prepare Samples on, and the tests reach the results worklist once the
 * order is released. Under Optional acceptance an unanswered checklist needs a
 * reason, which the second release carries; Mandatory acceptance needs answers
 * this helper does not give.
 */
export async function prepareAndRelease(page: Page, mode: string) {
  await expect(
    page.getByRole("heading", { level: 1, name: "Prepare Samples" }),
  ).toBeVisible({ timeout: NAV_TIMEOUT });
  await page.locator('label[for="skip-storage-checkbox"]').click();
  const prepared = page.waitForResponse(
    (response) =>
      response.url().includes("/rest/SamplePatientEntry") &&
      response.request().method() === "POST",
    { timeout: LONG_TIMEOUT },
  );
  await page
    .getByRole("button", {
      name: mode === "OFF" ? "Save and finish" : "Save and next",
      exact: true,
    })
    .click();
  expect((await prepared).status()).toBe(200);
  if (mode === "OFF") {
    return;
  }
  await expect(
    page.getByRole("heading", { level: 1, name: "Sample Check" }),
  ).toBeVisible({ timeout: NAV_TIMEOUT });
  const release = () =>
    page.waitForResponse(
      (response) =>
        response.url().includes("/rest/qa-checklist") &&
        response.request().method() === "POST",
    );
  const firstAttempt = release();
  await page
    .getByRole("button", { name: "Release for testing", exact: true })
    .click();
  if ((await firstAttempt).status() === 400) {
    await page
      .locator("#release-note")
      .fill("Checklist kept on paper at this bench");
    const secondAttempt = release();
    await page
      .getByRole("button", { name: "Release for testing", exact: true })
      .click();
    expect((await secondAttempt).status()).toBe(200);
  }
  await expect(page.locator(".qa-success-tile")).toBeVisible({
    timeout: UI_TIMEOUT,
  });
}
