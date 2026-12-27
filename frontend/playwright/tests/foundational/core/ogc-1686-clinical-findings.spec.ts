import type { Locator } from "@playwright/test";
import { test, expect, Page } from "../../../helpers/test-base";
import { csrfToken } from "../../../helpers/api-session";
import {
  seedOrderForPatient,
  seedPatient,
} from "../../../helpers/seed-patient-order";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-1686: an order records coded clinical findings, picked from the lab's
 * clinical findings list (dictionary category clinicalFindings with codes from
 * the answer-terminology catalog), found by name, synonym or code.
 *
 * - The type-ahead finds a finding by a synonym and by its code, and picks it
 *   by click or keyboard; a save keeps the findings with their codes, the
 *   order reads them back, and removing one takes it off.
 * - With more than 20 matches the list ends with Search all, whose dialog adds
 *   ticked rows and filters to what the lab recorded in the last 12 months.
 * - The search answers only a signed in user.
 *
 * The list is this run's own, loaded through Catalog Import as a lab loads it.
 */

const API = "/api/OpenELIS-Global/rest";
const SNOMED = "http://snomed.info/sct";
const MANY = 25;

const importCsv = async (page: Page, name: string, lines: string[]) => {
  const response = await page.request.post(
    `${API}/configuration/import/apply`,
    {
      headers: { "X-CSRF-Token": await csrfToken(page) },
      multipart: {
        files: {
          name,
          mimeType: "text/csv",
          buffer: Buffer.from(`${lines.join("\n")}\n`),
        },
      },
    },
  );
  expect(
    response.ok(),
    `import ${name}: ${response.status()} ${await response.text()}`,
  ).toBeTruthy();
  const plan = (await response.json()) as {
    files: Array<{ fileName: string; error?: string | null }>;
  };
  expect(plan.files.filter((file) => file.error)).toEqual([]);
};

type Findings = ReturnType<typeof findingsOf>;

const findingsOf = (s: string) => ({
  fever: { name: `PWF Fever ${s}`, code: `91${s}1`, synonym: `Pyrexia${s}` },
  chills: { name: `PWF Fever with chills ${s}`, code: `91${s}2` },
  cough: { name: `PWF Cough ${s}`, code: `91${s}3` },
  symptoms: Array.from({ length: MANY }, (_, i) => ({
    name: `PWF Symptom ${s} ${String(i + 1).padStart(2, "0")}`,
    code: `92${s}${String(i + 1).padStart(2, "0")}`,
  })),
});

const seedFindings = async (page: Page, s: string, list: Findings) => {
  const coded = [list.fever, list.chills, list.cough, ...list.symptoms];
  await importCsv(page, `dictionaries-pw1686-${s}.csv`, [
    "category,dictEntry,localAbbreviation,isActive,sortOrder,loincCode,localization:en,localization:fr",
    ...coded.map(
      (finding, i) =>
        `clinicalFindings,${finding.name},,Y,${i + 1},,${finding.name},${finding.name} FR`,
    ),
  ]);
  await importCsv(page, `answer-terminology-pw1686-${s}.csv`, [
    "category,dictEntry,source,code,relationship,displayName",
    `clinicalFindings,${list.fever.name},SNOMED,${list.fever.code},,${list.fever.synonym}`,
    ...coded
      .slice(1)
      .map(
        (finding) =>
          `clinicalFindings,${finding.name},SNOMED,${finding.code},,`,
      ),
  ]);
};

/** Ticks a dialog row by its checkbox's label, as a user clicks it. */
const tick = async (dialog: Locator, name: string) => {
  const row = dialog.locator("tr", { hasText: name });
  await row.locator("label").first().click();
  await expect(row.getByRole("checkbox")).toBeChecked();
};

const field = (page: Page) =>
  page.getByRole("combobox", { name: "Clinical findings" });

const openEnterOrder = async (page: Page, labNo: string) => {
  await page.goto(
    `/order/clinical/enter?labNumber=${encodeURIComponent(labNo)}`,
    { waitUntil: "domcontentloaded" },
  );
  await expect(page.locator("#labNumber")).toHaveValue(labNo, {
    timeout: NAV_TIMEOUT,
  });
  await expect(field(page)).toBeVisible({ timeout: NAV_TIMEOUT });
};

const saveAndExit = async (page: Page) => {
  await page.getByRole("button", { name: "Save and exit" }).click();
  await expect(page).toHaveURL(/\/order\/clinical\?highlight=/, {
    timeout: NAV_TIMEOUT,
  });
};

const storedFindings = async (page: Page, labNo: string) => {
  const response = await page.request.get(
    `${API}/order/search?labNumber=${encodeURIComponent(labNo)}`,
  );
  expect(response.status()).toBe(200);
  return (
    (await response.json()) as {
      sampleOrderItems: {
        clinicalFindings: Array<{
          dictionaryId: string | null;
          code: string | null;
          system: string | null;
          display: string;
        }>;
      };
    }
  ).sampleOrderItems.clinicalFindings;
};

test.describe("Coded clinical findings on an order (OGC-1686)", () => {
  test.describe.configure({ mode: "serial" });
  test.beforeEach(() => test.setTimeout(240_000));

  const s = `${Date.now()}`.slice(-6);
  const list = findingsOf(s);
  let labNo = "";

  test("a finding found by synonym or code is saved on the order with its code, and removed again", async ({
    page,
  }) => {
    await page.goto("/");
    await seedFindings(page, s, list);
    labNo = await seedOrderForPatient(page, await seedPatient(page));

    await test.step("a synonym finds the finding and says what it matched", async () => {
      await openEnterOrder(page, labNo);
      await field(page).fill(`${s} pyrex`);
      const option = page.getByRole("option", {
        name: new RegExp(list.fever.name),
      });
      await expect(option).toContainText(`Also called ${list.fever.synonym}`, {
        timeout: UI_TIMEOUT,
      });
      await option.click();
      await expect(
        page.getByText(`${list.fever.name} (SNOMED CT ${list.fever.code})`),
      ).toBeVisible();
      await expect(field(page)).toHaveValue("");
    });

    await test.step("a code finds the finding, picked with the keyboard", async () => {
      await field(page).fill(list.cough.code);
      await expect(
        page.getByRole("option", { name: new RegExp(list.cough.name) }),
      ).toContainText(`SNOMED CT code ${list.cough.code}`, {
        timeout: UI_TIMEOUT,
      });
      await field(page).press("ArrowDown");
      await field(page).press("Enter");
      await expect(
        page.getByText(`${list.cough.name} (SNOMED CT ${list.cough.code})`),
      ).toBeVisible();
    });

    await test.step("the save keeps both, in order, with their codes", async () => {
      await saveAndExit(page);
      expect(await storedFindings(page, labNo)).toEqual([
        expect.objectContaining({
          code: list.fever.code,
          system: SNOMED,
          display: list.fever.name,
        }),
        expect.objectContaining({
          code: list.cough.code,
          system: SNOMED,
          display: list.cough.name,
        }),
      ]);
    });

    await test.step("reopened, the order shows them; removing one takes it off", async () => {
      await openEnterOrder(page, labNo);
      await expect(
        page.getByText(`${list.fever.name} (SNOMED CT ${list.fever.code})`),
      ).toBeVisible({ timeout: NAV_TIMEOUT });
      await page
        .getByRole("button", { name: `Remove ${list.cough.name}` })
        .click();
      await saveAndExit(page);
      expect(
        (await storedFindings(page, labNo)).map((finding) => finding.display),
      ).toEqual([list.fever.name]);
    });
  });

  test("Search all opens the dialog, which adds ticked rows and filters to what the lab has seen", async ({
    page,
  }) => {
    await openEnterOrder(page, labNo);

    await test.step("more than 20 matches end with Search all", async () => {
      await field(page).fill(`${s} symptom`);
      const options = page
        .locator("#clinicalFindings-listbox")
        .getByRole("option");
      await expect(options).toHaveCount(21, { timeout: UI_TIMEOUT });
      await options.filter({ hasText: `Search all ${MANY} matches` }).click();
    });

    const dialog = page.getByRole("dialog", {
      name: "Search clinical findings",
    });
    await test.step("the dialog lists every match and adds the ticked ones", async () => {
      await expect(dialog.getByRole("searchbox")).toHaveValue(`${s} symptom`);
      await expect(dialog.getByText(`${MANY} of ${MANY} matches`)).toBeVisible({
        timeout: UI_TIMEOUT,
      });
      await tick(dialog, list.symptoms[0].name);
      await tick(dialog, list.symptoms[24].name);
      await dialog.getByRole("button", { name: "Add 2" }).click();
      await expect(dialog).toBeHidden();
      await expect(
        page.getByText(
          `${list.symptoms[24].name} (SNOMED CT ${list.symptoms[24].code})`,
        ),
      ).toBeVisible();
    });

    await test.step("Seen here keeps what the lab recorded in the last 12 months", async () => {
      await page
        .locator(".reference-search")
        .getByRole("button", { name: "Search", exact: true })
        .click();
      await dialog.getByRole("searchbox").fill(`PWF ${s}`);
      await expect(dialog.getByText(/of \d+ matches/)).toBeVisible({
        timeout: UI_TIMEOUT,
      });
      await dialog.getByText("Seen here in the last 12 months").click();
      await expect(dialog.getByText("1 of 1 matches")).toBeVisible({
        timeout: UI_TIMEOUT,
      });
      await expect(
        dialog.getByRole("row", { name: new RegExp(list.fever.name) }),
      ).toContainText("1 in 12 months");
      await dialog.getByRole("button", { name: "Cancel" }).click();
    });

    await test.step("the save adds the two picked in the dialog", async () => {
      await saveAndExit(page);
      expect(
        (await storedFindings(page, labNo)).map((finding) => finding.display),
      ).toEqual([
        list.fever.name,
        list.symptoms[0].name,
        list.symptoms[24].name,
      ]);
    });
  });

  test("the search answers only a signed in user", async ({
    playwright,
    baseURL,
  }) => {
    const anonymous = await playwright.request.newContext({
      baseURL,
      ignoreHTTPSErrors: true,
      storageState: { cookies: [], origins: [] },
    });
    const response = await anonymous.get(
      `${API}/clinical-findings/search?text=fever`,
      { maxRedirects: 0 },
    );
    expect([401, 403, 302]).toContain(response.status());
    await anonymous.dispose();
  });
});
