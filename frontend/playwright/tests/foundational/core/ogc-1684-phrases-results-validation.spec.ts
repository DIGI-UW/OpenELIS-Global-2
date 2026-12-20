import { test, expect, Page } from "../../../helpers/test-base";
import { createSampleOrder } from "../../../helpers/seed-tat-data";
import {
  LONG_TIMEOUT,
  NAV_TIMEOUT,
  UI_TIMEOUT,
} from "../../../helpers/timeouts";

/**
 * The phrase library reaches the Results and Validation notes: an admin adds
 * a result-note phrase without ticking a field, a code reused in another
 * category saves with a warning, the Results note lists the phrases under
 * their category, a code two of its categories share opens the list instead
 * of expanding, and the note keeps the phrase text, never the code. In
 * Validation the note offers both categories, and Send for retest waits while
 * a code typed before the phrases loaded waits for them. A row collapsed while
 * such a code waits keeps its Save waiting, then saves the phrase.
 */

const API = "/api/OpenELIS-Global";
const CATALOG = `${API}/rest/test-catalog`;
const SERUM_SAMPLE_TYPE_ID = "2";

const stamp = Date.now().toString(36).slice(-7);
const code = `.p${stamp}`;
const resultNoteText = `Repeated and confirmed ${stamp}.`;
const reportingText = `Recollection recommended ${stamp}.`;
const collapseCode = `.c${stamp}`;
const collapseText = `Checked twice ${stamp}.`;
const testName = `Phrase note ${stamp}`;
let numericTestId = "";

async function createNumericTest(page: Page, name: string): Promise<string> {
  const result = await page.evaluate(
    async ({ catalog, name, sampleTypeId }) => {
      const headers = {
        "Content-Type": "application/json",
        "X-CSRF-Token": localStorage.getItem("CSRF") || "",
      };
      const call = (url: string, method: string, body?: unknown) =>
        fetch(url, {
          method,
          credentials: "include",
          headers,
          body: body === undefined ? undefined : JSON.stringify(body),
        });
      const labUnits = await (await call(`${catalog}/lab-units`, "GET")).json();
      const created = await call(`${catalog}/tests`, "POST", {
        name,
        reportingName: name,
        code: name.replace(/\W/g, "").slice(-12),
        labUnitId: Array.isArray(labUnits) && labUnits[0]?.id,
        sampleTypeIds: [sampleTypeId],
        domain: "CLINICAL",
        orderable: true,
      });
      if (!created.ok) {
        return { error: `create ${created.status}` };
      }
      const testId = (await created.json()).testId as string;
      const configured = await call(
        `${catalog}/tests/${testId}/sample-results`,
        "PUT",
        {
          testId,
          components: [
            {
              code: "PRIMARY",
              label: name,
              displayOrder: 0,
              resultType: "N",
              isPrimary: true,
              showOnReport: true,
              interpretations: [],
              options: [],
            },
          ],
        },
      );
      if (!configured.ok) {
        return { error: `sample-results ${configured.status}` };
      }
      const activated = await call(
        `${catalog}/tests/${testId}/activate`,
        "POST",
        {},
      );
      return activated.ok
        ? { testId }
        : { error: `activate ${activated.status}` };
    },
    { catalog: CATALOG, name, sampleTypeId: SERUM_SAMPLE_TYPE_ID },
  );
  expect(result.error, `${name} setup must succeed`).toBeUndefined();
  return result.testId as string;
}

async function removePhrases(page: Page) {
  await page.evaluate(
    async ({ api, stamp }) => {
      const headers = {
        "Content-Type": "application/json",
        "X-CSRF-Token": localStorage.getItem("CSRF") || "",
      };
      const found = await fetch(
        `${api}/rest/text-macros/admin?q=${stamp}&status=ALL&pageSize=100`,
        { credentials: "include", headers },
      );
      const ids = ((await found.json()).items || []).map(
        (item: { id: string }) => item.id,
      );
      if (ids.length > 0) {
        await fetch(`${api}/rest/text-macros/admin/bulk`, {
          method: "POST",
          credentials: "include",
          headers,
          body: JSON.stringify({ ids, action: "DELETE_LOCAL" }),
        });
      }
    },
    { api: API, stamp },
  );
}

async function addPhrase(
  page: Page,
  category: string,
  text: string,
  phraseCode = code,
): Promise<void> {
  const main = page.getByRole("main");
  await main.getByRole("button", { name: "Add phrase" }).click();
  const dialog = page.getByRole("dialog", { name: "Add phrase" });
  await dialog.getByLabel("Shortcut code").fill(phraseCode);
  await dialog.getByLabel("Category").selectOption(category);
  await dialog.getByLabel("Phrase text").fill(text);
  await expect(dialog.getByText(/^Offered in: Results: notes/)).toBeVisible();
  const saved = page.waitForResponse(
    (response) =>
      response.url().includes("/rest/text-macros/admin") &&
      response.request().method() === "POST",
    { timeout: LONG_TIMEOUT },
  );
  await dialog.getByRole("button", { name: "Save phrase" }).click();
  await saved;
  await expect(dialog).toBeHidden({ timeout: UI_TIMEOUT });
}

test.describe("OGC-1684: phrases in the Results and Validation notes", () => {
  test.describe.configure({ mode: "serial", timeout: 300_000 });

  test.afterAll(async ({ browser }) => {
    const page = await browser.newPage({
      storageState: "playwright/.auth/user.json",
    });
    await page.goto("/", { waitUntil: "domcontentloaded" });
    await removePhrases(page);
    await page.close();
  });

  test("an admin adds result-note phrases with no field ticked; a code reused in another category warns", async ({
    page,
  }) => {
    await page.goto("/admin/MacroLibrary", { waitUntil: "domcontentloaded" });
    await expect(
      page.getByRole("heading", { name: "Phrase library" }),
    ).toBeVisible({ timeout: NAV_TIMEOUT });

    await test.step("a result-note phrase saves without a field ticked", async () => {
      await addPhrase(page, "RESULT_NOTES", resultNoteText);
      await page.getByRole("searchbox").fill(stamp);
      await expect(
        page.getByRole("main").getByText(resultNoteText),
      ).toBeVisible({ timeout: UI_TIMEOUT });
    });

    await test.step("the same code in Reporting saves and warns", async () => {
      await addPhrase(page, "REPORTING", reportingText);
      await expect(page.getByText("Code used in another category")).toBeVisible(
        { timeout: UI_TIMEOUT },
      );
      await expect(
        page.getByText(
          `${code} is also used in: Result notes. A field that offers more than one of them opens the list for ${code} instead of inserting it.`,
        ),
      ).toBeVisible();
    });

    await test.step("a phrase with a code of its own saves", async () => {
      await addPhrase(page, "RESULT_NOTES", collapseText, collapseCode);
      await page.getByRole("searchbox").fill(collapseCode);
      await expect(page.getByRole("main").getByText(collapseText)).toBeVisible({
        timeout: UI_TIMEOUT,
      });
    });
  });

  test("the Results note groups the phrases, opens the list for the shared code and keeps the text; Validation offers them too", async ({
    page,
  }) => {
    await page.goto("/", { waitUntil: "domcontentloaded" });
    const testId = await createNumericTest(page, testName);
    numericTestId = testId;
    const now = new Date();
    const pad = (n: number) => String(n).padStart(2, "0");
    const accession = await createSampleOrder(page, {
      labNo: "",
      receivedDate: `${now.getUTCFullYear()}-${pad(now.getUTCMonth() + 1)}-${pad(now.getUTCDate())}`,
      receivedTime: `${pad(now.getUTCHours())}:${pad(now.getUTCMinutes())}`,
      sampleTypeId: SERUM_SAMPLE_TYPE_ID,
      testIds: testId,
    });
    const main = page.getByRole("main");

    await test.step("the note lists both phrases under their categories and inserts the chosen text", async () => {
      await page.goto(
        `/Results?accessionNumber=${encodeURIComponent(accession)}`,
        { waitUntil: "domcontentloaded" },
      );
      const row = main.getByRole("row").filter({ hasText: testName }).first();
      await expect(row).toBeVisible({ timeout: NAV_TIMEOUT });
      await row.locator('input[id^="unifiedResultValue-"]').fill("50");
      await row.getByRole("button", { name: /expand row/i }).click();
      const note = main.locator('textarea[id^="note-text-"]');
      await expect(note).toBeVisible({ timeout: UI_TIMEOUT });
      await expect(main.getByText("Type . for phrases").first()).toBeVisible();
      await main.getByText("Send with result", { exact: true }).click();

      await note.click();
      await note.pressSequentially(`${code} `);
      await expect(note).toHaveValue(code);
      const resultNotes = page.getByRole("group", { name: "Result notes" });
      const reporting = page.getByRole("group", { name: "Reporting" });
      await expect(resultNotes.getByRole("option")).toHaveCount(1, {
        timeout: UI_TIMEOUT,
      });
      await expect(reporting.getByRole("option")).toHaveCount(1);
      await expect(
        page.getByText(`2 phrases use ${code}. Choose one.`),
      ).toBeAttached();
      await resultNotes.getByRole("option").click();
      await expect(note).toHaveValue(resultNoteText);
    });

    await test.step("the saved note holds the phrase text, not the code", async () => {
      const saved = page.waitForResponse(
        (response) =>
          response.url().includes("/rest/results-entry/analysis/") &&
          response.request().method() === "POST",
        { timeout: LONG_TIMEOUT },
      );
      await main
        .getByRole("row")
        .filter({ hasText: testName })
        .first()
        .getByRole("button", { name: /^save$/i })
        .click({ noWaitAfter: true });
      await saved;
      await expect(
        main
          .getByRole("row")
          .filter({ hasText: testName })
          .first()
          .getByRole("button", { name: /^edit$/i }),
      ).toBeVisible({ timeout: LONG_TIMEOUT });
      await expect(main.getByText(resultNoteText).first()).toBeVisible({
        timeout: UI_TIMEOUT,
      });
      await expect(main.getByText(code, { exact: true })).toHaveCount(0);
    });

    await test.step("the Validation note offers the phrases of both categories", async () => {
      await page.goto(
        `/validation?type=order&accessionNumber=${encodeURIComponent(accession)}`,
        { waitUntil: "domcontentloaded" },
      );
      await main.getByTestId("review-row-0").click({ timeout: NAV_TIMEOUT });
      const composer = main.getByTestId("review-note-composer");
      await expect(composer.getByText("Type . for phrases")).toBeVisible({
        timeout: UI_TIMEOUT,
      });
      const validationNote = composer.getByRole("textbox");
      await validationNote.click();
      await validationNote.pressSequentially(code);
      await expect(
        page.getByRole("group", { name: "Result notes" }).getByRole("option"),
      ).toHaveText(new RegExp(resultNoteText.replace(/\./g, "\\.")), {
        timeout: UI_TIMEOUT,
      });
      await expect(
        page.getByRole("group", { name: "Reporting" }).getByRole("option"),
      ).toHaveText(new RegExp(reportingText.replace(/\./g, "\\.")));
      await validationNote.press("Escape");
    });

    await test.step("Send for retest waits while a code typed before the phrases loaded waits for them", async () => {
      let letPhrasesThrough: () => void = () => undefined;
      const phrasesHeld = new Promise<void>((resolve) => {
        letPhrasesThrough = resolve;
      });
      const retestPhrases = (url: URL) =>
        url.pathname.endsWith("/rest/text-macros") &&
        url.searchParams.get("context") === "VALIDATION_RETEST_NOTE";
      await page.route(retestPhrases, async (route) => {
        await phrasesHeld;
        await route.continue();
      });
      await main.getByTestId("review-retest").click();
      const benchNote = main
        .getByTestId("review-note-composer")
        .getByRole("textbox");
      const confirm = main.getByTestId("review-confirm-retest");
      await benchNote.fill("");
      await benchNote.pressSequentially(`${code} `);
      await expect(benchNote).toHaveValue(code);
      await expect(confirm).toBeDisabled();

      letPhrasesThrough();

      await expect(confirm).toBeEnabled({ timeout: UI_TIMEOUT });
      await expect(benchNote).toHaveValue(`${code} `);
      await main.getByTestId("review-cancel-retest").click();
      await page.unroute(retestPhrases);
    });
  });

  test("a row collapsed while a code in its note waits for the phrases keeps Save waiting, then saves the phrase", async ({
    page,
  }) => {
    await page.goto("/", { waitUntil: "domcontentloaded" });
    const now = new Date();
    const pad = (n: number) => String(n).padStart(2, "0");
    const accession = await createSampleOrder(page, {
      labNo: "",
      receivedDate: `${now.getUTCFullYear()}-${pad(now.getUTCMonth() + 1)}-${pad(now.getUTCDate())}`,
      receivedTime: `${pad(now.getUTCHours())}:${pad(now.getUTCMinutes())}`,
      sampleTypeId: SERUM_SAMPLE_TYPE_ID,
      testIds: numericTestId,
    });
    const main = page.getByRole("main");
    let letPhrasesThrough: () => void = () => undefined;
    const phrasesHeld = new Promise<void>((resolve) => {
      letPhrasesThrough = resolve;
    });
    const notePhrases = (url: URL) =>
      url.pathname.endsWith("/rest/text-macros") &&
      url.searchParams.get("context") === "RESULT_NOTE";
    await page.route(notePhrases, async (route) => {
      await phrasesHeld;
      await route.continue();
    });

    await page.goto(
      `/Results?accessionNumber=${encodeURIComponent(accession)}`,
      {
        waitUntil: "domcontentloaded",
      },
    );
    const row = main.getByRole("row").filter({ hasText: testName }).first();
    await expect(row).toBeVisible({ timeout: NAV_TIMEOUT });
    await row.locator('input[id^="unifiedResultValue-"]').fill("60");
    await row.getByRole("button", { name: /expand row/i }).click();
    const note = main.locator('textarea[id^="note-text-"]');
    await expect(note).toBeVisible({ timeout: UI_TIMEOUT });
    await note.click();
    await note.pressSequentially(`${collapseCode} `);
    await expect(note).toHaveValue(collapseCode);

    await row.getByRole("button", { name: /collapse row/i }).click();
    await expect(note).toHaveCount(0);
    const save = row.getByRole("button", { name: /^save$/i });
    await expect(save).toBeDisabled();

    letPhrasesThrough();
    await expect(save).toBeEnabled({ timeout: UI_TIMEOUT });
    const sent = page.waitForRequest(
      (request) =>
        request.url().includes("/rest/results-entry/analysis/") &&
        request.method() === "POST",
      { timeout: LONG_TIMEOUT },
    );
    await save.click({ noWaitAfter: true });
    const body = JSON.parse((await sent).postData() || "{}");
    expect(body.testResult.resultValue).toBe("60");
    expect(body.testResult.note).toBe(collapseText);
    await page.unroute(notePhrases);
  });
});
