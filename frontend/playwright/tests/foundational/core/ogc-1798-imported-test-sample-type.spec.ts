import { Page } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import { LONG_TIMEOUT, NAV_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-1798: a test created by Import Catalog (CSV) was stored with its
 * specimen, but the catalog list, the test editor and the Calculated Values
 * test search kept reading an old copy of the specimen links. The test showed
 * no sample type and could not be picked for a calculated value until a Basic
 * Info save or a restart. A test the import creates is seen with its specimen
 * straight away, as one created in the editor is.
 *
 * The imported test is retired afterwards. The applied files stay in the
 * server's own configuration tree, as every catalog import's do: no compose
 * file mounts that tree from the checkout, and no endpoint removes them.
 */

const IMPORT_PAGE = "/MasterListsPage/CatalogImport";
const CATALOG_LIST = "/MasterListsPage/TestCatalogList";
const CALCULATED_VALUES = "/MasterListsPage/calculatedValue";
const API = "/api/OpenELIS-Global/rest";

const run = Date.now().toString().slice(-6);
const TEST_NAME = `OGC1798 Imported ${run}`;
const SPECIMEN = "Serum";
const TESTS_FILE = `tests-e2e-1798-${run}.csv`;
const COMPONENTS_FILE = `result-components-e2e-1798-${run}.csv`;

const csrfToken = async (page: Page): Promise<string> => {
  const state = await page.context().storageState();
  for (const origin of state.origins) {
    for (const item of origin.localStorage) {
      if (item.name === "CSRF") return item.value;
    }
  }
  return "";
};

const retireImportedTest = async (page: Page) => {
  const headers = { "X-CSRF-Token": await csrfToken(page) };
  const rows = (
    await (
      await page.request.get(
        `${API}/test-catalog/tests?status=all&page=1&pageSize=10&search=${encodeURIComponent(TEST_NAME)}`,
      )
    ).json()
  ).rows as { testId: string }[];
  for (const row of rows) {
    const info = await (
      await page.request.get(
        `${API}/test-catalog/tests/${row.testId}/basic-info`,
      )
    ).json();
    await page.request.put(
      `${API}/test-catalog/tests/${row.testId}/basic-info`,
      {
        headers,
        data: { ...info, active: false, orderable: false },
      },
    );
  }
};

const file = (name: string, lines: string[]) => ({
  name,
  mimeType: "text/csv",
  buffer: Buffer.from(lines.join("\n") + "\n"),
});

async function importTest(page: Page) {
  await page.goto(IMPORT_PAGE, { waitUntil: "domcontentloaded" });
  await expect(
    page.getByRole("heading", { name: "Import Catalog (CSV)" }),
  ).toBeVisible({ timeout: LONG_TIMEOUT });
  await page
    .locator('input[type="file"]')
    .setInputFiles([
      file(TESTS_FILE, [
        "testName,testSection,sampleType,loinc,isActive,isOrderable,sortOrder,unitOfMeasure",
        `${TEST_NAME},Biochemistry,${SPECIMEN},,Y,Y,990,`,
      ]),
      file(COMPONENTS_FILE, [
        "testName,code,label,resultType,reportingDecimalPlaces,isPrimary,showOnReport",
        `${TEST_NAME},PRIMARY,${TEST_NAME},N,2,Y,Y`,
      ]),
    ]);
  await expect(page.getByTestId("catalog-import-files")).toBeVisible();
  await page.getByRole("button", { name: "Preview", exact: true }).click();
  await expect(page.getByTestId("catalog-import-plan")).toBeVisible({
    timeout: LONG_TIMEOUT,
  });
  await page.getByRole("button", { name: "Apply", exact: true }).click();
  await expect(
    page.getByRole("heading", { name: "What was loaded" }),
  ).toBeVisible({ timeout: LONG_TIMEOUT });
  const loaded = page
    .getByTestId("catalog-import-plan")
    .getByRole("row", { name: /tests-e2e-1798/ });
  await expect(loaded.getByRole("cell").nth(3)).toHaveText("0");
}

async function importedTestId(page: Page): Promise<string> {
  const response = await page.request.get(
    `${API}/test-catalog/tests?status=active&search=${encodeURIComponent(TEST_NAME)}&pageSize=10`,
  );
  const rows = ((await response.json()) as { rows: { testId: string }[] }).rows;
  expect(rows, `${TEST_NAME} is in the catalog`).toHaveLength(1);
  return rows[0].testId;
}

test.describe("A test created by Import Catalog (OGC-1798)", () => {
  test.beforeEach(() => test.setTimeout(180_000));

  test.afterEach(async ({ page }) => {
    await retireImportedTest(page);
  });

  test("shows its sample type and is offered for a calculated value without any editor save", async ({
    page,
  }) => {
    await importTest(page);
    const testId = await importedTestId(page);

    await test.step("the catalog list names its sample type", async () => {
      await page.goto(
        `${CATALOG_LIST}?search=${encodeURIComponent(TEST_NAME)}`,
        { waitUntil: "domcontentloaded" },
      );
      const row = page.locator(`[data-cy="test-row-${testId}"]`);
      await expect(row).toBeVisible({ timeout: NAV_TIMEOUT });
      await expect(row.getByRole("cell").nth(2)).toHaveText(SPECIMEN);
    });

    await test.step("the editor shows its sample type", async () => {
      await page.goto(
        `/MasterListsPage/TestCatalogEditor/${testId}/basic-info`,
        { waitUntil: "domcontentloaded" },
      );
      await expect(page.locator("#basic-info-name")).toHaveValue(TEST_NAME, {
        timeout: NAV_TIMEOUT,
      });
      await expect(
        page
          .locator(".cds--tag")
          .filter({ hasText: new RegExp(`^${SPECIMEN}$`) }),
      ).toBeVisible();
    });

    await test.step("Calculated Values offers it for its sample type", async () => {
      const rulesLoaded = page.waitForResponse((response) =>
        response.url().includes("/rest/test-calculations"),
      );
      await page.goto(CALCULATED_VALUES, { waitUntil: "domcontentloaded" });
      await rulesLoaded;
      const addRule = page.locator('[data-cy="calcRule"]');
      await expect(addRule).toBeVisible({ timeout: NAV_TIMEOUT });
      const itemRange = page
        .locator(".cds--pagination__left .cds--pagination__text")
        .last();
      await expect(itemRange).toHaveText(/of \d+ items$/);
      const before = Number(
        ((await itemRange.innerText()).match(/of (\d+) items$/) || [])[1],
      );
      await addRule.click();
      await expect(itemRange).toHaveText(
        new RegExp(`-${before + 1} of ${before + 1} items$`),
      );
      const sampleSelects = page.locator('[data-cy="calc-sample"]');
      await page.getByRole("button", { name: "View Rule" }).last().click();
      await expect(sampleSelects.last()).toBeVisible();
      const testsLoaded = page.waitForResponse((response) =>
        response.url().includes("/rest/test-display-beans?sampleType="),
      );
      await sampleSelects.last().selectOption({ label: SPECIMEN });
      await testsLoaded;
      await page
        .locator('input[id$="_finalresult"]')
        .last()
        .fill(TEST_NAME.slice(0, -2));
      await expect(
        page.locator("ul.suggestions li").filter({ hasText: TEST_NAME }),
      ).toBeVisible();
    });
  });
});
