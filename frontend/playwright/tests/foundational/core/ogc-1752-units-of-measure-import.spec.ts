import type { Page } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import { LONG_TIMEOUT, NAV_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-1752: units of measure can be loaded from configuration, and a tests file
 * naming a unit the catalog lacks says so.
 *
 * - The Import Catalog page puts a units-of-measure file in its own catalog
 *   area, previews it line by line (an inactive unit warns, a refused row is
 *   skipped with its reason) and stores nothing.
 * - A tests row naming an unknown unit warns on its line, the name waits for a
 *   decision, and once it is pointed at a unit and remembered the same file
 *   previews without the warning.
 *
 * Nothing is applied; the only record left is the remembered name.
 */

const API = "/api/OpenELIS-Global";
const IMPORT_PAGE = "/MasterListsPage/CatalogImport";

const csv = (name: string, lines: string[]) => ({
  name,
  mimeType: "text/csv",
  buffer: Buffer.from(lines.join("\n") + "\n"),
});

/** An active clinical lab unit, so a Serum row resolves. */
const labUnitName = async (page: Page) => {
  const units = (
    await (await page.request.get(`${API}/rest/lab-units-management`)).json()
  ).data as { name: string; domain: string; isActive: boolean }[];
  return units.find((u) => u.isActive && u.domain === "CLINICAL")!.name;
};

const unitNames = async (page: Page) =>
  (
    (await (await page.request.get(`${API}/rest/uom`)).json()) as {
      value: string;
    }[]
  ).map((unit) => unit.value);

const dropAndPreview = async (
  page: Page,
  file: { name: string; mimeType: string; buffer: Buffer },
) => {
  await page.goto(IMPORT_PAGE, { waitUntil: "domcontentloaded" });
  await page.locator('input[type="file"]').first().setInputFiles(file);
  await expect(page.getByTestId("catalog-import-files")).toContainText(
    file.name,
    { timeout: NAV_TIMEOUT },
  );
};

/**
 * The note the preview shows for one line of a file: a tag naming the line,
 * then the reason beside it. The tag alone holds only the line's name.
 */
const lineNote = (page: Page, line: string) => {
  const name = new RegExp(
    `${line.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")}(?!\\d)`,
  );
  return page
    .locator("div", { has: page.locator(".cds--tag", { hasText: name }) })
    .last();
};

const preview = async (page: Page) => {
  const previewed = page.waitForResponse((r) =>
    /\/import\/preview$/.test(r.url()),
  );
  await page.getByRole("button", { name: "Preview", exact: true }).click();
  await previewed;
  await expect(page.getByTestId("catalog-import-plan")).toBeVisible({
    timeout: LONG_TIMEOUT,
  });
};

test.describe("Units of measure from configuration (OGC-1752)", () => {
  test.beforeEach(() => test.setTimeout(180_000));

  test("a units-of-measure file previews in its own catalog area and stores nothing", async ({
    page,
  }) => {
    await page.goto("/");
    const s = `${Date.now()}`.slice(-6);
    const name = `units-of-measure-pw1752-${s}.csv`;
    const kept = `PW1752 u ${s}`;
    const retired = `PW1752 r ${s}`;

    await dropAndPreview(
      page,
      csv(name, [
        "name,description,code,ucumCode,type,active",
        `${kept},PW1752 unit ${s},,,SAMPLE_COLLECTION,`,
        `${retired},,,,,N`,
        `PW1752 x ${s},,,,VOLUME,`,
      ]),
    );
    await expect(page.locator(`select[id="domain-${name}"]`)).toHaveValue(
      "units-of-measure",
    );
    await preview(page);

    const plan = page.getByTestId("catalog-import-plan");
    const fileRow = plan.getByRole("row", { name: new RegExp(name) });
    await expect(fileRow.getByRole("cell").nth(1)).toHaveText("2");
    await expect(fileRow.getByRole("cell").nth(3)).toHaveText("1");
    await expect(lineNote(page, `${name}:3`)).toContainText("inactive");
    await expect(lineNote(page, `${name}:4`)).toContainText("VOLUME");

    const names = await unitNames(page);
    expect(names).not.toContain(kept);
    expect(names).not.toContain(retired);
  });

  test("a tests row naming an unknown unit warns, and a remembered decision resolves it", async ({
    page,
  }) => {
    await page.goto("/");
    const labUnit = await labUnitName(page);
    const s = `${Date.now()}`.slice(-6);
    const missing = `PW1752 none ${s}`;
    const name = `tests-pw1752-${s}.csv`;
    const file = csv(name, [
      "testName,testSection,sampleType,isActive,isOrderable,unitOfMeasure",
      `PW1752 t ${s},${labUnit},Serum,N,N,${missing}`,
    ]);

    await dropAndPreview(page, file);
    await preview(page);
    const warning = lineNote(page, `${name}:2`);
    await expect(warning).toContainText(missing);
    await expect(warning).toContainText("not found");

    const queue = page.getByTestId("catalog-import-unresolved");
    await expect(queue).toBeVisible({ timeout: LONG_TIMEOUT });
    const item = queue.getByRole("row", { name: new RegExp(missing) });
    await expect(item).toContainText("UNIT_OF_MEASURE");
    await item.getByRole("combobox").selectOption({ label: "mL" });
    await item.getByText("Remember this name").click();
    await item.getByRole("button", { name: "Use", exact: true }).click();
    await expect(
      queue.getByRole("row", { name: new RegExp(missing) }),
    ).toHaveCount(0, { timeout: LONG_TIMEOUT });

    await preview(page);
    const fileRow = page
      .getByTestId("catalog-import-plan")
      .getByRole("row", { name: new RegExp(name) });
    await expect(fileRow.getByRole("cell").nth(1)).toHaveText("1");
    await expect(page.getByText(`${name}:2`)).toHaveCount(0);
  });
});
