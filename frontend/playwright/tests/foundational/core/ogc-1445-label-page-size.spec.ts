import { getDocument } from "pdfjs-dist/legacy/build/pdf.mjs";
import { test, expect } from "../../../helpers/test-base";
import { createSampleOrder } from "../../../helpers/seed-tat-data";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-1445 — order entry labels print on a page of their preset's size, and
 * the preset editor says when a Code 128 lab number would print with bars too
 * thin for a label printer.
 */

const API = "/api/OpenELIS-Global";
const POINTS_PER_MM = 72 / 25.4;

/** Page sizes in points, rounded to a tenth, in page order. */
async function pageSizes(pdf: Buffer): Promise<string[]> {
  const document = await getDocument({
    data: new Uint8Array(pdf),
    useSystemFonts: true,
  }).promise;
  try {
    const sizes: string[] = [];
    for (let index = 1; index <= document.numPages; index += 1) {
      const [x0, y0, x1, y1] = (await document.getPage(index)).view;
      sizes.push(`${(x1 - x0).toFixed(1)} x ${(y1 - y0).toFixed(1)}`);
    }
    return sizes;
  } finally {
    await document.destroy();
  }
}

const sizeOf = (widthMm: number, heightMm: number) =>
  `${(widthMm * POINTS_PER_MM).toFixed(1)} x ${(heightMm * POINTS_PER_MM).toFixed(1)}`;

test.describe("Label pages at the preset's size (OGC-1445)", () => {
  test("Print all labels prints each label on a page of its saved preset's size", async ({
    page,
    context,
  }) => {
    const accessionNumber = await createSampleOrder(page, {});
    expect(accessionNumber, "seeded order").not.toBe("");
    await page.goto(
      `/order/clinical/collect?labNumber=${encodeURIComponent(accessionNumber)}`,
      { timeout: NAV_TIMEOUT },
    );
    const section = page.getByTestId("prepare-labels-section");
    await expect(section).toBeVisible({ timeout: NAV_TIMEOUT });

    const pdf = page.waitForResponse((r) =>
      /\/api\/orders\/\d+\/labels\/pdf$/.test(r.url()),
    );
    const popup = context.waitForEvent("page");
    const printAll = section.getByRole("button", {
      name: "Print all labels",
      exact: true,
    });
    await expect(printAll).toBeEnabled({ timeout: UI_TIMEOUT });
    await printAll.click();
    const pdfResponse = await pdf;
    expect(pdfResponse.status()).toBe(200);
    const printed = await pageSizes(await pdfResponse.body());
    await (await popup).close();

    // The rows keep the preset as it was when the order was saved, so the
    // expected sizes come from them, not from the presets as they are now.
    const rows = await (
      await page.request.get(
        `${API}/api/orders/by-accession/${encodeURIComponent(accessionNumber)}/labels`,
      )
    ).json();
    const expected = rows.flatMap((row) => {
      const preset = row.preset_snapshot.preset;
      return Array(row.qty).fill(sizeOf(preset.width_mm, preset.height_mm));
    });
    expect(expected.length, "labels saved with the order").toBeGreaterThan(0);
    expect([...printed].sort()).toEqual([...expected].sort());
    expect(printed, "no page keeps the old 350 pt width").not.toContainEqual(
      expect.stringMatching(/^350\.0 x/),
    );
  });

  test("the preset editor warns when Code 128 bars come out too thin, and not for a 2D code", async ({
    page,
  }) => {
    // 20 mm is too narrow for any lab number format, so the warning is certain.
    const fit = await (
      await page.request.get(
        `${API}/api/labelPresets/code128Fit?widthMm=20&perSample=true`,
      )
    ).json();
    expect(fit.fits).toBe(false);

    await page.goto("/MasterListsPage/labelPresets", {
      waitUntil: "domcontentloaded",
    });
    await page.getByTestId("add-preset-btn").click();
    const editor = page.getByTestId("label-preset-editor");
    await expect(editor).toBeVisible({ timeout: UI_TIMEOUT });
    await editor.locator("#preset-widthMm").fill("20");

    const hint = editor.getByTestId("label-barcode-width-hint");
    await expect(hint).toContainText("On a 20 mm label", {
      timeout: UI_TIMEOUT,
    });
    await expect(hint).toContainText(fit.code);
    await expect(hint).toContainText(`at least ${fit.minimumWidthMm} mm wide`);

    await editor.locator('label[for="barcode-type-QR"]').click();
    await expect(hint).toBeHidden({ timeout: UI_TIMEOUT });

    await editor.locator('label[for="barcode-type-CODE_128"]').click();
    await expect(hint).toBeVisible({ timeout: UI_TIMEOUT });
    await editor.locator("#preset-widthMm").fill(String(fit.minimumWidthMm));
    await expect(hint).toBeHidden({ timeout: UI_TIMEOUT });

    await editor.getByRole("button", { name: "Cancel", exact: true }).click();
    await expect(editor).toBeHidden({ timeout: UI_TIMEOUT });
  });

  test("the preset editor warns that a container code is too long for Code 128, and not for a 2D code", async ({
    page,
  }) => {
    const fit = await (
      await page.request.get(
        `${API}/api/labelPresets/containerCode128Fit?widthMm=50&heightMm=25`,
      )
    ).json();
    expect(fit.fits).toBe(false);

    await page.goto("/MasterListsPage/labelPresets", {
      waitUntil: "domcontentloaded",
    });
    await page.getByTestId("add-preset-btn").click();
    const editor = page.getByTestId("label-preset-editor");
    await expect(editor).toBeVisible({ timeout: UI_TIMEOUT });
    await editor.locator("#preset-widthMm").fill("50");
    await editor.locator("#preset-heightMm").fill("25");
    await editor.locator('label[for="scope-container"]').click();

    const hint = editor.getByTestId("label-container-barcode-hint");
    await expect(hint).toContainText("On a 50 x 25 mm label", {
      timeout: UI_TIMEOUT,
    });
    await expect(hint).toContainText(`${fit.code.length}-character code`);

    await editor.locator('label[for="barcode-type-DATAMATRIX"]').click();
    await expect(hint).toBeHidden({ timeout: UI_TIMEOUT });

    await editor.getByRole("button", { name: "Cancel", exact: true }).click();
    await expect(editor).toBeHidden({ timeout: UI_TIMEOUT });
  });
});
