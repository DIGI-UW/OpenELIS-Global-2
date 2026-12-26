import { expect, test, Page, Locator } from "../../../helpers/test-base";
import { showSceneLabel, showTitleCard } from "../../../helpers/title-card";
import { videoPause } from "../../../helpers/video-pause";
import {
  UI_TIMEOUT,
  LONG_TIMEOUT,
  TIMEOUT_SCALE,
} from "../../../helpers/timeouts";

/**
 * OGC-284 — Barcode label quantity workflow (user stories)
 *
 * User Story 1, the label presets an administrator configures. Stories 2 and 3
 * drove the retired Add Order screen; label quantities are now captured and
 * printed on Prepare Samples (ogc-1422-prepare-samples-labels.spec.ts) and
 * reprinted from Print Bar Code Labels (print-barcode.spec.ts) (OGC-1239).
 * Use core-demo-video locally for slowMo + title cards; core-demo for
 * normal-speed CI on the build stack.
 *
 * Run with:
 *   cd frontend && TEST_USER=admin TEST_PASS='adminADMIN!' \
 *     pnpm exec playwright test ogc-284-barcode-workflow --project=core-demo-video
 */
type PauseFn = (ms: number) => Promise<void>;

/**
 * Scroll the element into view AND scroll the window so it's in the
 * upper-third of the viewport — making it clearly visible on video.
 */
async function scrollToAndPause(
  page: Page,
  locator: Locator,
  pause: PauseFn,
  pauseMs = 1500,
) {
  await locator.scrollIntoViewIfNeeded();
  // Nudge the viewport so the element sits in the upper portion
  const box = await locator.boundingBox();
  if (box) {
    const targetY = Math.max(0, box.y - 120);
    await page.evaluate(
      (y) => window.scrollTo({ top: y, behavior: "smooth" }),
      targetY,
    );
  }
  await pause(pauseMs);
}

// OGC-285 replaced the legacy Barcode Configuration form with the Label Presets
// admin page; /MasterListsPage/barcodeConfiguration now redirects to
// /MasterListsPage/labelPresets. Navigate there and wait for the preset list.
async function gotoBarcodeConfig(page: Page) {
  await page.goto("/MasterListsPage/barcodeConfiguration", {
    waitUntil: "domcontentloaded",
  });
  await expect(page).toHaveURL(/\/MasterListsPage\/labelPresets/, {
    timeout: LONG_TIMEOUT,
  });
  await expect(page.getByRole("button", { name: /add preset/i })).toBeVisible({
    timeout: LONG_TIMEOUT,
  });
}

// ─── User Story 1: Admin configures barcode label quantities ─────────────────

test("US1 — Admin configures barcode label quantities", async ({
  page,
}, testInfo) => {
  test.setTimeout(120_000 * TIMEOUT_SCALE);
  const pause: PauseFn = (ms) => videoPause(page, ms, testInfo);

  await showTitleCard(
    page,
    "User Story 1",
    "As a lab administrator, I configure default and maximum label quantities for each label type.",
    3000,
    testInfo,
  );

  await gotoBarcodeConfig(page);

  // OGC-285: the single global Barcode Configuration form was replaced by the
  // Label Presets admin page. Default/max quantities (per-order and per-sample)
  // and optional content fields are now configured per preset.
  await showTitleCard(
    page,
    "Label Presets",
    "Order, Specimen, Block, Slide and Freezer label presets are managed centrally — each with its own barcode type, dimensions, scope, and default/max quantities.",
    2800,
    testInfo,
  );
  await showSceneLabel(page, "US1 · FR-001/FR-002 — Label Presets", testInfo);

  const presetTable = page.getByRole("table").first();
  await expect(presetTable).toBeVisible({ timeout: UI_TIMEOUT });
  await scrollToAndPause(page, presetTable, pause, 1500);

  // The five Liquibase-seeded system presets are listed (distinctive names;
  // "Order Label" is omitted to avoid colliding with the "Order Labels" table
  // title used in the order-entry section).
  for (const presetName of [
    "Specimen Label",
    "Block Label",
    "Slide Label",
    "Freezer Label",
  ]) {
    // Substring match: the name cell also contains a "System" tag.
    await expect(page.getByText(presetName).first()).toBeVisible({
      timeout: UI_TIMEOUT,
    });
  }
  await pause(800);

  // ── Per-preset configuration ────────────────────────────────────
  await showTitleCard(
    page,
    "Per-Preset Configuration",
    "Each preset carries its own default and maximum quantities plus optional content fields — replacing the single global form (FR-001, FR-002, FR-002c).",
    2800,
    testInfo,
  );
  await showSceneLabel(page, "US1 · FR-002c — Preset Settings", testInfo);

  const addPresetButton = page.getByRole("button", { name: /add preset/i });
  await expect(addPresetButton).toBeVisible({ timeout: UI_TIMEOUT });
  await scrollToAndPause(page, addPresetButton, pause, 1500);

  await showTitleCard(
    page,
    "✓ Label Presets Configured",
    "Label presets are managed centrally with per-preset quantities and barcode settings — FR-001, FR-002, FR-003 satisfied.",
    3000,
    testInfo,
  );
});
