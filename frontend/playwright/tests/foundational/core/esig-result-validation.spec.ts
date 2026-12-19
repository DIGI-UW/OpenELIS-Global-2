import { test, expect } from "../../../helpers/test-base";
import { SiteInformationPage } from "../../../fixtures/esig-admin";
import { createEsigSampleOrder } from "../../../helpers/seed-esig-data";
import {
  QUICK_TIMEOUT,
  SHORT_TIMEOUT,
  UI_TIMEOUT,
  LONG_TIMEOUT,
  NAV_TIMEOUT,
} from "../../../helpers/timeouts";

const ESIG_API = "/api/OpenELIS-Global/rest/esig";

const username = process.env.TEST_USER || "admin";
const password = process.env.TEST_PASS || "adminADMIN!";

/**
 * E-Signature integration with Result Entry and Validation workflows.
 *
 * Tests the complete user journey:
 * 1. Admin enables e-signatures via Site Information UI
 * 2. User enters results → e-sig modal appears (AUTHORED)
 * 3. User completes first-use certification + signing ceremony
 * 4. User validates results → e-sig modal appears (VALIDATED_AND_RELEASED)
 * 5. Session continuation shows password-only mode
 *
 * No direct database access. All interactions through UI or REST API.
 */

// Restore the site setting even when a step fails, so later specs in the run
// do not meet signing dialogs they never asked for.
test.afterEach(async ({ page }) => {
  const siteInfo = new SiteInformationPage(page);
  await siteInfo.goto();
  await siteInfo.setBooleanSetting("electronicSignatureEnabled", false);
});

test("E-Signature — full result entry and validation flow", async ({
  page,
}) => {
  // Two full signing ceremonies plus an admin toggle round-trip: the default
  // 30s budget leaves no headroom on a CI runner.
  test.setTimeout(60_000);

  // ── Step 1: Enable e-signatures via admin UI ──────────────────

  await test.step("Enable e-signatures in Site Information", async () => {
    const siteInfo = new SiteInformationPage(page);
    await siteInfo.goto();
    await siteInfo.setBooleanSetting("electronicSignatureEnabled", true);
  });

  // Verify it took effect via the API
  await test.step("Verify e-sig is enabled", async () => {
    const res = await page.request.get(`${ESIG_API}/enabled`);
    const { enabled } = await res.json();
    expect(enabled, "e-sig should be enabled after admin toggle").toBe(true);
  });

  // ── Step 2: Create test data via API ──────────────────────────

  let accessionNumber: string;

  await test.step("Create sample order via API", async () => {
    const data = await createEsigSampleOrder(page);
    expect(data, "sample order must be created for e-sig testing").toBeTruthy();
    accessionNumber = data!.accessionNumber;
  });

  // ── Step 3: Result Entry — AUTHORED signature ─────────────────

  await test.step("Open the unified Results worklist for the order", async () => {
    // The unified worklist is the default result entry page; a deep link with
    // the accession number loads that order's rows directly.
    await page.goto(
      `/Results?accessionNumber=${encodeURIComponent(accessionNumber)}`,
      { waitUntil: "domcontentloaded" },
    );

    const main = page.getByRole("main");
    await expect(
      main.getByRole("heading", { name: /result/i }).first(),
    ).toBeVisible({ timeout: NAV_TIMEOUT });
    await expect(
      main.locator("tr", { hasText: accessionNumber }).first(),
    ).toBeVisible({ timeout: NAV_TIMEOUT });
  });

  await test.step("Enter a result so the analysis reaches the validation queue", async () => {
    // A saved value is what moves the analysis to "awaiting validation";
    // saving an empty row persists nothing and leaves the queue empty.
    const resultInput = page
      .getByRole("main")
      .locator('input[id^="unifiedResultValue-"]')
      .first();
    await expect(resultInput).toBeVisible({ timeout: UI_TIMEOUT });
    await resultInput.fill("6");
  });

  await test.step("Click Save — e-sig modal appears", async () => {
    // Typing a value makes the row dirty, which is what offers its Save.
    await page
      .getByRole("main")
      .getByRole("button", { name: /^save$/i })
      .first()
      .click();

    const modal = page.getByRole("dialog");
    await expect(modal).toBeVisible({ timeout: UI_TIMEOUT });

    await expect(
      modal.getByRole("heading", { name: /electronic signature/i }),
    ).toBeVisible({ timeout: SHORT_TIMEOUT });
  });

  await test.step("Complete certification if needed, then verify signing step", async () => {
    const modal = page.getByRole("dialog");

    // The user may or may not be certified already (depends on whether
    // the API contract tests ran first in this shard). Handle both paths.
    const certText = modal.getByText(/certification/i);
    if (
      await certText.isVisible({ timeout: QUICK_TIMEOUT }).catch(() => false)
    ) {
      // Certification ceremony — acknowledge and certify
      await modal.locator('label[for="certification-acknowledgement"]').click();
      await modal.locator('input[type="password"]').fill(password);
      await modal.getByRole("button", { name: /certify|continue/i }).click();
    }

    // Now we should be on the signing step with AUTHORED meaning; the
    // ceremony also lists the one result it signs, with that meaning.
    await expect(modal.getByText(/Signature Meaning:\s*Authored/)).toBeVisible({
      timeout: UI_TIMEOUT,
    });
    await expect(modal.getByTestId("esig-results")).toHaveText(/: Authored$/, {
      timeout: SHORT_TIMEOUT,
    });
    await expect(modal.getByText(/21 CFR Part 11/)).toBeVisible({
      timeout: SHORT_TIMEOUT,
    });
  });

  await test.step("Sign with valid credentials", async () => {
    const modal = page.getByRole("dialog");

    // Fill username if visible (full-auth mode)
    const usernameInput = modal.locator("#signature-username");
    if (
      await usernameInput
        .isVisible({ timeout: QUICK_TIMEOUT })
        .catch(() => false)
    ) {
      await usernameInput.fill(username);
    }

    // Fill password
    const pwInput = page.locator("#signature-password");
    await expect(pwInput).toBeVisible({ timeout: UI_TIMEOUT });
    await pwInput.click();
    await pwInput.pressSequentially(password, { delay: 30 });

    // The signature releases the per-row save. The unified worklist stays on
    // the page: sync on the save response and on the row turning read-only
    // (its Save gives way to Edit) before moving on.
    const resultsSaved = page.waitForResponse(
      (response) =>
        response.url().includes("/rest/results-entry/analysis/") &&
        response.request().method() === "POST",
      { timeout: LONG_TIMEOUT },
    );

    // Click Sign
    await modal.getByRole("button", { name: /sign/i }).click();

    // Modal should close after successful signature
    await expect(modal).toBeHidden({ timeout: LONG_TIMEOUT });
    await resultsSaved;
    await expect(
      page
        .getByRole("main")
        .getByRole("button", { name: /^edit$/i })
        .first(),
    ).toBeVisible({ timeout: LONG_TIMEOUT });
  });

  // ── Step 4: Validation — VALIDATED_AND_RELEASED signature ─────

  await test.step("Navigate to Validation and find the order", async () => {
    await page.goto("/validation?type=order", {
      waitUntil: "domcontentloaded",
    });

    // Search by accession number in the one Validation search (OGC-1418)
    const main = page.getByRole("main");
    const searchInput = main.locator("#validationSearch");
    await expect(searchInput).toBeVisible({ timeout: NAV_TIMEOUT });
    await searchInput.fill(accessionNumber);
    await main.getByTestId("validation-load").click();

    // OGC-1030: release is per row, from the review panel — the queue row's
    // expander is what appears once the search has loaded.
    await expect(
      main.getByRole("button", { name: /expand row/i }).first(),
    ).toBeVisible({ timeout: NAV_TIMEOUT });
  });

  await test.step("Expand the row and click Validate & release — e-sig modal shows VALIDATED_AND_RELEASED", async () => {
    const main = page.getByRole("main");
    await main
      .getByRole("button", { name: /expand row/i })
      .first()
      .click();

    const panel = main.locator('[data-testid^="validation-review-panel-"]');
    await expect(panel).toBeVisible({ timeout: UI_TIMEOUT });
    await panel
      .getByRole("button", { name: /validate & release/i })
      .first()
      .click();

    const modal = page.getByRole("dialog");
    await expect(modal).toBeVisible({ timeout: UI_TIMEOUT });

    // Verify VALIDATED_AND_RELEASED meaning
    await expect(modal.getByText(/validated.*released/i)).toBeVisible({
      timeout: SHORT_TIMEOUT,
    });
  });

  await test.step("Session continuation — password-only mode", async () => {
    const modal = page.getByRole("dialog");

    // After first signature, subsequent ones should be password-only
    // Username should be pre-filled and read-only (shown as text, not input)
    await expect(modal.getByText(/active signing session/i)).toBeVisible({
      timeout: SHORT_TIMEOUT,
    });
  });

  await test.step("Sign validation with valid credentials", async () => {
    const modal = page.getByRole("dialog");

    // In password-only mode, just enter password
    await modal.locator('input[type="password"]').fill(password);

    // A successful release rereads the queue in place. Sync on that read so
    // the cleanup step's navigation cannot collide with it, then assert on
    // what the page shows.
    const queueReread = page.waitForResponse(
      (response) =>
        response.url().includes("/rest/AccessionValidation") &&
        response.request().method() === "GET",
      { timeout: LONG_TIMEOUT },
    );
    await modal.getByRole("button", { name: /sign/i }).click();

    await expect(modal).toBeHidden({ timeout: LONG_TIMEOUT });
    await queueReread;
    await expect(page).toHaveURL(/\/validation/);
  });
});
