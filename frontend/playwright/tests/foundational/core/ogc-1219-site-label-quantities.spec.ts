import { test, expect, Page } from "../../../helpers/test-base";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";
import { createSampleOrder } from "../../../helpers/seed-tat-data";

/**
 * OGC-1219 — the system label presets are seeded from the site's real
 * site_information keys, and the quantity they carry reaches the order even
 * when nobody touches the labels section.
 *
 * Every database carries numDefaultOrderLabels=2 from the 2.5.x.x seed, so the
 * Order Label preset must say 2 wherever the seed (or its repair) read the real
 * key; the old changeset read a namespace that never existed and left 1.
 *
 * The labels section is on Prepare Samples since the retired Add Order screen
 * went (OGC-1239); ogc-1422 covers printing from it.
 */

const API = "/api/OpenELIS-Global";
const SEEDED_ORDER_LABEL_DEFAULT = 2;

async function orderLabelPreset(page: Page) {
  const presets = await (
    await page.request.get(`${API}/api/labelPresets`)
  ).json();
  const list = Array.isArray(presets) ? presets : presets.content || [];
  const preset = list.find((p) => p.isSystem && p.printsPerOrder);
  expect(preset, "a system preset printed per order").toBeTruthy();
  return preset;
}

async function storedOrderLabelQuantity(
  page: Page,
  accessionNumber: string,
  presetId: string,
) {
  const stored = await (
    await page.request.get(
      `${API}/api/orders/by-accession/${encodeURIComponent(accessionNumber)}/labels`,
    )
  ).json();
  const orderRow = (Array.isArray(stored) ? stored : []).find(
    (row) =>
      String(row.presetId ?? row.preset_id) === presetId &&
      !(row.sampleItemId ?? row.sample_item_id),
  );
  return orderRow?.qty;
}

test.describe("Site label quantities reach the order (OGC-1219)", () => {
  test("the seeded Order Label default is proposed and stored without touching the labels section", async ({
    page,
  }) => {
    const preset = await orderLabelPreset(page);
    expect(preset.defaultPerOrder, "seeded from numDefaultOrderLabels").toBe(
      SEEDED_ORDER_LABEL_DEFAULT,
    );
    const accessionNumber = await createSampleOrder(page, {});
    expect(accessionNumber, "seeded order").not.toBe("");

    await page.goto(
      `/order/clinical/collect?labNumber=${encodeURIComponent(accessionNumber)}`,
      { timeout: NAV_TIMEOUT },
    );
    const section = page.getByTestId("prepare-labels-section");

    await test.step("the labels section proposes the preset's default", async () => {
      await expect(section).toBeVisible({ timeout: NAV_TIMEOUT });
      await expect(
        section.locator(`#order-label-order-${preset.id}`),
      ).toHaveValue(String(preset.defaultPerOrder), { timeout: UI_TIMEOUT });
    });

    await test.step("an untouched section still saves that quantity", async () => {
      const saved = page.waitForResponse(
        (r) =>
          /rest\/SamplePatientEntry$/.test(r.url()) &&
          r.request().method() === "POST",
      );
      await page
        .locator("main")
        .getByRole("button", { name: "Save and exit", exact: true })
        .click();
      expect((await saved).status()).toBe(200);
      await expect
        .poll(
          () =>
            storedOrderLabelQuantity(page, accessionNumber, String(preset.id)),
          { timeout: UI_TIMEOUT },
        )
        .toBe(preset.defaultPerOrder);
    });
  });
});
