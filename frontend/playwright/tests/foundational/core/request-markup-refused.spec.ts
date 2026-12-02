import { test, expect, type Page } from "../../../helpers/test-base";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";
import { chooseCarbonOption } from "../../../helpers/carbon-select";
import { csrfToken } from "../../../helpers/api-session";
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
 * saved exactly as typed. Add Order covers the sample XML a save carries
 * inside its JSON, the Dictionary Add modal a plain JSON save, and the API
 * checks pin the refusal contract the frontend relies on.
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

const letters = (length: number) =>
  Array.from({ length }, () =>
    String.fromCharCode(65 + Math.floor(Math.random() * 26)),
  ).join("");

async function seedPatient(page: Page): Promise<string> {
  const lastName = `MARKUP${letters(8)}`;
  const response = await page.request.post(
    `${API_PREFIX}/rest/PatientManagement`,
    {
      data: {
        patientPK: "",
        lastName,
        firstName: "Order",
        gender: "F",
        birthDateForDisplay: "01/02/1990",
        nationalId: `MK${letters(8)}`,
        patientUpdateStatus: "ADD",
        patientContact: {
          person: { firstName: "", lastName: "", primaryPhone: "", email: "" },
        },
      },
      headers: { "X-CSRF-Token": await csrfToken(page) },
    },
  );
  expect(response.status()).toBe(200);
  return lastName;
}

/** A sample type with at least one test, and its first test. */
async function sampleTypeWithTest(page: Page) {
  const types = (await (
    await page.request.get(`${API_PREFIX}/rest/user-sample-types`)
  ).json()) as { id: string; value: string }[];
  for (const type of types) {
    const catalog = (await (
      await page.request.get(
        `${API_PREFIX}/rest/sample-type-tests?sampleType=${type.id}`,
      )
    ).json()) as { tests?: { id: string; name?: string }[] };
    const found = (catalog.tests || []).find((t) => t.name);
    if (found) return { typeId: String(type.id), testId: found.id };
  }
  throw new Error("No sample type with a test");
}

/**
 * Walks Add Order for a seeded patient up to Submit, with `sampleText` typed
 * into the sample's free-text fields. Returns the generated lab number.
 */
async function fillAddOrder(
  page: Page,
  sampleText: { collector: string; collectionMethod: string; origin: string },
): Promise<string> {
  const lastName = await seedPatient(page);
  const { typeId, testId } = await sampleTypeWithTest(page);
  await page.goto("/SamplePatientEntry", { timeout: NAV_TIMEOUT });
  await page.getByRole("textbox", { name: "Last Name" }).fill(lastName);
  await page
    .locator("main")
    .getByRole("button", { name: "Search", exact: true })
    .click();
  const row = page.locator("main table tbody tr", { hasText: lastName });
  await expect(row).toBeVisible({ timeout: UI_TIMEOUT });
  await row.locator("label.cds--radio-button__label").click();
  await page.getByRole("button", { name: "Next", exact: true }).click();
  await page.getByRole("button", { name: "Next", exact: true }).click();
  await expect(page.locator("#sampleId_0")).toBeVisible({
    timeout: UI_TIMEOUT,
  });

  const testsLoaded = page.waitForResponse((r) =>
    r.url().includes(`sample-type-tests?sampleType=${typeId}`),
  );
  await page.locator("#sampleId_0").selectOption(typeId);
  await testsLoaded;
  await page.locator(`label[for="test_0_${testId}"]`).click();
  await page.locator("#collector_0").fill(sampleText.collector);
  await page.locator("#collectionMethod_0").fill(sampleText.collectionMethod);
  await page.locator("#specimenOrigin_0").fill(sampleText.origin);

  const siteListLoaded = page.waitForResponse(
    (r) =>
      /rest\/SamplePatientEntry(\?|$)/.test(r.url()) &&
      r.request().method() === "GET",
  );
  await page.getByRole("button", { name: "Next", exact: true }).click();
  await siteListLoaded;
  await page.getByRole("link", { name: "Generate" }).click();
  const labNumber = page.getByRole("textbox", {
    name: "Lab Number",
    exact: true,
  });
  await expect(labNumber).not.toHaveValue("", { timeout: UI_TIMEOUT });
  const site = page.getByRole("textbox", {
    name: "Search Site Name",
    exact: true,
  });
  await site.click();
  await site.pressSequentially("a");
  const suggestion = page.locator("ul.suggestions li").first();
  await expect(suggestion).toBeVisible({ timeout: UI_TIMEOUT });
  await suggestion.click();
  return labNumber.inputValue();
}

async function submitOrder(page: Page) {
  const submit = page.getByRole("button", { name: "Submit" });
  await expect(submit).toBeEnabled();
  const posted = page.waitForResponse(
    (r) =>
      /rest\/SamplePatientEntry$/.test(r.url()) &&
      r.request().method() === "POST",
  );
  await submit.click();
  await posted;
}

test.describe("Add Order with free text in its sample fields (#2492)", () => {
  test.beforeEach(() => {
    test.setTimeout(180_000);
  });

  test("an apostrophe, < and on...= text in sample fields are saved", async ({
    page,
  }) => {
    await fillAddOrder(page, {
      collector: "Dr N'Guessan onsite=yes",
      collectionMethod: "venous & on ice=yes",
      origin: "Ward 3 (onc) online=no, prior <5",
    });

    await submitOrder(page);

    await expect(page.getByText("Successfully saved")).toBeVisible({
      timeout: NAV_TIMEOUT,
    });
  });

  test("markup in a sample field is refused with a message and no order is saved", async ({
    page,
  }) => {
    const labNumber = await fillAddOrder(page, {
      collector: "Dr <img src=x onerror=alert(1)>",
      collectionMethod: "venous",
      origin: "Ward 3",
    });

    await submitOrder(page);

    await expect(
      page.getByText(
        "Nothing was saved: a field contains HTML or script markup, which is not allowed. Remove it and try again.",
      ),
    ).toBeVisible({ timeout: UI_TIMEOUT });
    await expect(page.getByText("Successfully saved")).toHaveCount(0);
    const lookup = await page.request.get(
      `${API_PREFIX}/rest/order/search?labNumber=${encodeURIComponent(labNumber)}`,
    );
    expect(lookup.status()).toBe(404);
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
