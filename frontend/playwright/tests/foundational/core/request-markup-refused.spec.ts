import { test, expect, type Page } from "../../../helpers/test-base";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";
import { chooseCarbonOption } from "../../../helpers/carbon-select";
import { csrfToken } from "../../../helpers/api-session";
import { createSampleOrder } from "../../../helpers/seed-tat-data";
import {
  API_PREFIX,
  clickAndAwaitPost,
  deactivateByName,
  letterSuffix,
  searchListFor,
} from "../../../helpers/admin-ui";

/**
 * Issue #2492: a request field holding script markup is refused before any
 * controller reads it, while ordinary laboratory notation in the same field is
 * saved exactly as typed. Prepare Samples covers the sample XML a save
 * carries inside its JSON (the retired Add Order did until OGC-1239), the
 * Dictionary Add modal a plain JSON save, and the API checks pin the refusal
 * contract the frontend relies on.
 */

const DICTIONARY_PAGE = "/MasterListsPage/DictionaryMenu";
const CATEGORY = "VIROLOGY";
const MARKUP_MESSAGE_KEY = "error.request.markupNotAllowed";

async function openDictionary(page: Page) {
  await page.goto(DICTIONARY_PAGE, { waitUntil: "domcontentloaded" });
  await expect(
    page.getByRole("heading", { name: "Dictionary Menu", exact: true }),
  ).toBeVisible({ timeout: NAV_TIMEOUT });
  await expect(page.locator("table tbody tr").first()).toBeVisible({
    timeout: NAV_TIMEOUT,
  });
}

async function addThroughModal(
  page: Page,
  entry: string,
  abbreviation: string,
) {
  await page.getByRole("button", { name: "Add", exact: true }).click();
  const modal = page.getByRole("dialog").filter({ hasText: "Add Dictionary" });
  await expect(modal).toBeVisible();
  await chooseCarbonOption(
    modal.getByRole("combobox", { name: "Dictionary Category" }),
    CATEGORY,
  );
  await modal.locator("#dictEntry").fill(entry);
  await chooseCarbonOption(
    modal.getByRole("combobox", { name: "Is Active" }),
    "Y",
  );
  await modal.locator("#localAbbrev").fill(abbreviation);
  await clickAndAwaitPost(page, /\/rest\/Dictionary$/, () =>
    modal.getByRole("button", { name: "Add", exact: true }).click(),
  );
  await expect(modal).toBeHidden({ timeout: UI_TIMEOUT });
}

/** Dictionary entries whose text contains `term`, read from the list's API. */
async function storedEntries(page: Page, term: string): Promise<string[]> {
  const response = await page.request.get(
    `${API_PREFIX}/rest/SearchDictionaryMenu?search=Y&startingRecNo=1&searchString=${encodeURIComponent(term)}`,
  );
  const { menuList = [] } = (await response.json()) as {
    menuList?: { dictEntry?: string }[];
  };
  return menuList.map((item) => item.dictEntry ?? "");
}

async function categoryId(page: Page): Promise<string> {
  const response = await page.request.get(
    `${API_PREFIX}/rest/dictionary-categories`,
  );
  const category = (
    (await response.json()) as { id: string; description: string }[]
  ).find((item) => item.description === CATEGORY);
  if (!category) throw new Error(`no ${CATEGORY} dictionary category`);
  return category.id;
}

/**
 * Opens Prepare Samples for a seeded order and types `collector` into its
 * sample's Collector field, free text that the save carries inside the sample
 * XML of its JSON body. Returns the lab number.
 */
async function prepareSampleWithCollector(
  page: Page,
  collector: string,
): Promise<string> {
  const labNumber = await createSampleOrder(page, {});
  expect(labNumber, "seeded order").not.toBe("");
  await page.goto(
    `/order/clinical/collect?labNumber=${encodeURIComponent(labNumber)}`,
    { timeout: NAV_TIMEOUT },
  );
  const field = page.locator("#collector-0");
  await expect(field).toBeVisible({ timeout: NAV_TIMEOUT });
  await field.fill(collector);
  return labNumber;
}

async function saveAndExit(page: Page): Promise<number> {
  const posted = page.waitForResponse(
    (r) =>
      /rest\/SamplePatientEntry$/.test(r.url()) &&
      r.request().method() === "POST",
  );
  await page
    .locator("main")
    .getByRole("button", { name: "Save and exit", exact: true })
    .click();
  return (await posted).status();
}

/** The collector stored on the order's first sample. */
async function storedCollector(page: Page, labNumber: string) {
  const response = await page.request.get(
    `${API_PREFIX}/rest/order/search?labNumber=${encodeURIComponent(labNumber)}`,
  );
  expect(response.status()).toBe(200);
  const { samples = [] } = (await response.json()) as {
    samples?: { collectorId?: string }[];
  };
  return samples[0]?.collectorId ?? "";
}

test.describe("Prepare Samples with free text in a sample field (#2492)", () => {
  test.beforeEach(() => {
    test.setTimeout(180_000);
  });

  test("an apostrophe, &, < and on...= text in the collector are saved as typed", async ({
    page,
  }) => {
    const collector = "Dr N'Guessan onsite=yes & on ice, prior <5";
    const labNumber = await prepareSampleWithCollector(page, collector);

    expect(await saveAndExit(page)).toBe(200);

    await expect.poll(() => storedCollector(page, labNumber)).toBe(collector);
  });

  test("markup in the collector is refused with a message and nothing is saved", async ({
    page,
  }) => {
    const labNumber = await prepareSampleWithCollector(
      page,
      "Dr <img src=x onerror=alert(1)>",
    );

    expect(await saveAndExit(page)).toBe(400);

    // The step raises a toast and keeps the same message inline above the
    // form; the inline one stays while the user corrects the field.
    await expect(
      page
        .locator(".cds--inline-notification")
        .getByText(
          "Nothing was saved: a field contains HTML or script markup, which is not allowed. Remove it and try again.",
        ),
    ).toBeVisible({ timeout: UI_TIMEOUT });
    expect(await storedCollector(page, labNumber)).toBe("");
  });
});

test.describe("Script markup in a request field (#2492)", () => {
  let created: string[] = [];

  test.beforeEach(() => {
    test.setTimeout(180_000);
    created = [];
  });

  test.afterEach(async ({ page }) => {
    await deactivateByName(page, "dictionary", created);
  });

  test("an entry holding script markup is refused and nothing is saved", async ({
    page,
  }) => {
    const suffix = letterSuffix();
    const marker = `PwMarkup${suffix}`;
    await openDictionary(page);

    await addThroughModal(
      page,
      `${marker}<img src=x onerror=alert(1)>`,
      `M${suffix}`,
    );

    await expect(page.getByText("Error while Editing/Adding")).toBeVisible({
      timeout: UI_TIMEOUT,
    });
    await expect(page.getByText("Successfully Added/Edited")).toHaveCount(0);
    expect(await storedEntries(page, marker)).toEqual([]);

    await page.reload({ waitUntil: "domcontentloaded" });
    await expect(page.locator("table tbody tr").first()).toBeVisible({
      timeout: NAV_TIMEOUT,
    });
    const searched = page.waitForResponse((response) =>
      response.url().includes(`searchString=${marker}`),
    );
    await page.locator("#dictionary-entry-search").fill(marker);
    await searched;
    await expect(
      page.locator("table tbody tr").filter({ hasText: marker }),
    ).toHaveCount(0);
  });

  test("laboratory notation in an entry is saved exactly as typed", async ({
    page,
  }) => {
    const suffix = letterSuffix();
    const entry = `PwLab${suffix} onset=2 days, <5, expression (gene), Ékoué`;
    created.push(entry);
    await openDictionary(page);

    await addThroughModal(page, entry, `L${suffix}`);

    await expect(page.getByText("Successfully Added/Edited")).toBeVisible({
      timeout: UI_TIMEOUT,
    });
    await page.reload({ waitUntil: "domcontentloaded" });
    await searchListFor(
      page,
      page.locator("#dictionary-entry-search"),
      `PwLab${suffix}`,
    );
    expect(await storedEntries(page, `PwLab${suffix}`)).toEqual([entry]);
  });

  test("the API refuses markup with a 400 and a message key, at any depth and in any encoding", async ({
    page,
  }) => {
    await openDictionary(page);
    const suffix = letterSuffix();
    const headers = {
      "X-CSRF-Token": await csrfToken(page),
      "Content-Type": "application/json",
    };
    const body = (entry: string) =>
      JSON.stringify({
        id: "",
        selectedDictionaryCategoryId: "",
        dictEntry: entry,
        localAbbreviation: `E${suffix}`,
        isActive: "Y",
        loincCode: null,
        dirtyFormFields: "",
      });

    const attacks = [
      body(`PwEsc${suffix}<script>alert(1)</script>`),
      body(`PwEsc${suffix}<script>alert(1)</script>`)
        .replace(/</g, "\\u003c")
        .replace(/>/g, "\\u003e"),
      body(`PwEsc${suffix}<a href="java\tscript:alert(1)">x</a>`),
      body(`PwEsc${suffix}<svg onload=alert(1)>`),
    ];
    for (const data of attacks) {
      const refused = await page.request.post(`${API_PREFIX}/rest/Dictionary`, {
        headers,
        data,
      });
      expect(refused.status(), data).toBe(400);
      expect(await refused.json()).toEqual({
        error: "The request contains markup that is not allowed in a field.",
        messageKey: MARKUP_MESSAGE_KEY,
      });
    }

    const queryAttack = await page.request.get(
      `${API_PREFIX}/rest/SearchDictionaryMenu?search=Y&startingRecNo=1&searchString=${encodeURIComponent("<script>alert(1)</script>")}`,
    );
    expect(queryAttack.status()).toBe(400);
    expect((await queryAttack.json()).messageKey).toBe(MARKUP_MESSAGE_KEY);

    expect(await storedEntries(page, `PwEsc${suffix}`)).toEqual([]);
  });

  test("a valid save carrying lab notation goes through the same endpoint", async ({
    page,
  }) => {
    await openDictionary(page);
    const suffix = letterSuffix();
    const entry = `PwApi${suffix} HIV-1 RNA <50 copies/mL, p<0.05, online=yes`;
    created.push(entry);

    const saved = await page.request.post(`${API_PREFIX}/rest/Dictionary`, {
      headers: { "X-CSRF-Token": await csrfToken(page) },
      data: {
        id: "",
        selectedDictionaryCategoryId: await categoryId(page),
        dictEntry: entry,
        localAbbreviation: `P${suffix}`,
        isActive: "Y",
        loincCode: null,
        dirtyFormFields: "",
      },
    });
    expect([200, 201]).toContain(saved.status());
    expect(await storedEntries(page, `PwApi${suffix}`)).toEqual([entry]);
  });
});
