import type { Page } from "@playwright/test";
import { getDocument } from "pdfjs-dist/legacy/build/pdf.mjs";
import { csrfToken, withAuthedPage } from "../../../helpers/api-session";
import { printedReport } from "../../../helpers/patient-report";
import {
  seedCriticalBand,
  type CriticalBandSeed,
} from "../../../helpers/seed-callback-data";
import {
  createSampleOrder,
  enterResults,
  validateResults,
} from "../../../helpers/seed-tat-data";
import { test, expect } from "../../../helpers/test-base";
import { TIMEOUT_SCALE } from "../../../helpers/timeouts";

/**
 * OGC-1111 FR-A34 / FR-A35: the last page of the patient report lists every
 * callback attempt of a critical result called more than once, and, for each
 * accrediting body named on the report, its tests on the order with an
 * "N of M tests" count.
 *
 * A body enrolls White Blood Cells (test 13) only. Order A carries test 13
 * and Red Blood Cells (test 14); its critical result is called twice (not
 * reached, then confirmed), so the report prints both attempts oldest first
 * and "1 of 2 tests". Order B carries test 13 alone and is called once: no
 * attempts table, and "1 of 1 tests".
 */

const API = "/api/OpenELIS-Global";
const ENROLLED_TEST = "13";
const OTHER_TEST = "14";
const WHOLE_BLOOD = "4";
const CRITICAL_VALUE = "95";
const SUFFIX = Date.now().toString(36);
const BODY_CODE = `E2E${SUFFIX}`.slice(0, 16);
const BODY_NAME = `E2E Coverage ${SUFFIX}`;
const FIRST_CALL = `Dr Unreached ${SUFFIX}`;
const SECOND_CALL = `Sr Confirmed ${SUFFIX}`;
const ONLY_CALL = `Dr Single ${SUFFIX}`;

type LogbookItem = { testId: string; resultId?: string };

async function json(page: Page, method: string, path: string, data?: unknown) {
  return page.request.fetch(`${API}${path}`, {
    method,
    headers: {
      "Content-Type": "application/json",
      "X-CSRF-Token": await csrfToken(page),
    },
    data,
  });
}

async function createBody(page: Page): Promise<number> {
  const response = await json(page, "POST", "/rest/accreditation/bodies", {
    code: BODY_CODE,
    name: BODY_NAME,
    expiresOn: "2099-12-31",
    active: true,
  });
  expect(response.status()).toBe(201);
  return (await response.json()).id;
}

async function enroll(page: Page, bodyId: number) {
  const response = await json(page, "POST", "/rest/accreditation/enrollments", {
    testId: ENROLLED_TEST,
    accreditingBodyId: bodyId,
    effectiveFrom: "2020-01-01",
  });
  expect(response.status()).toBe(201);
}

async function removeBody(page: Page, bodyId: number) {
  const enrollments = await page.request.get(
    `${API}/rest/accreditation/enrollments?bodyId=${bodyId}`,
  );
  for (const enrollment of (await enrollments.json()) as { id: number }[]) {
    await json(
      page,
      "DELETE",
      `/rest/accreditation/enrollments/${enrollment.id}`,
    );
  }
  await json(page, "DELETE", `/rest/accreditation/bodies/${bodyId}`);
}

async function criticalResultId(
  page: Page,
  accession: string,
): Promise<string> {
  const response = await page.request.get(
    `${API}/rest/LogbookResults?labNumber=${accession}`,
  );
  expect(response.status()).toBe(200);
  const items = ((await response.json()).testResult ?? []) as LogbookItem[];
  const item = items.find((candidate) => candidate.testId === ENROLLED_TEST);
  expect(item?.resultId, "the critical result is saved").toBeTruthy();
  return item!.resultId!;
}

async function logCallback(
  page: Page,
  resultId: string,
  recipientName: string,
  status: string,
) {
  const response = await json(page, "POST", "/rest/critical-callback", {
    resultId,
    recipientName,
    status,
  });
  expect(response.status()).toBe(201);
}

async function releasedOrder(page: Page, testIds: string): Promise<string> {
  const accession = await createSampleOrder(page, {
    labNo: "",
    receivedDate: "",
    receivedTime: "",
    sampleTypeId: WHOLE_BLOOD,
    testIds,
  });
  expect(accession).not.toBe("");
  await enterResults(page, accession, CRITICAL_VALUE);
  return accession;
}

async function reportText(pdf: Buffer): Promise<string> {
  const document = await getDocument({ data: new Uint8Array(pdf) }).promise;
  try {
    const pages: string[] = [];
    for (let number = 1; number <= document.numPages; number++) {
      const content = await (await document.getPage(number)).getTextContent();
      pages.push(
        content.items.map((item) => ("str" in item ? item.str : "")).join(" "),
      );
    }
    return pages.join(" ").replace(/\s+/g, " ");
  } finally {
    await document.destroy();
  }
}

function attempt(recipient: string, outcome: string): RegExp {
  return new RegExp(
    `${recipient} \\d{2}/\\d{2}/\\d{2} \\d{2}:\\d{2} .+? ${outcome}`,
  );
}

test.describe.serial("Patient report coverage and callback attempts", () => {
  let band: CriticalBandSeed | undefined;
  let bodyId: number | undefined;

  test.afterAll(async ({ browser }) => {
    band?.restore();
    if (bodyId !== undefined) {
      const id = bodyId;
      await withAuthedPage(browser, (page) => removeBody(page, id));
    }
  });

  test("a result called twice lists both attempts and the body's tests out of the order's", async ({
    page,
  }) => {
    test.setTimeout(300_000 * TIMEOUT_SCALE);
    band = seedCriticalBand(Number(ENROLLED_TEST), 10, 90);
    bodyId =
      await test.step("an accrediting body enrolls test 13", async () => {
        const id = await createBody(page);
        await enroll(page, id);
        return id;
      });

    const twice =
      await test.step("order A: called twice, then released", async () => {
        const accession = await releasedOrder(
          page,
          `${ENROLLED_TEST},${OTHER_TEST}`,
        );
        const resultId = await criticalResultId(page, accession);
        await logCallback(page, resultId, FIRST_CALL, "UNABLE_TO_REACH");
        await logCallback(page, resultId, SECOND_CALL, "CONFIRMED");
        await validateResults(page, accession);
        return accession;
      });

    const once =
      await test.step("order B: called once, then released", async () => {
        const accession = await releasedOrder(page, ENROLLED_TEST);
        const resultId = await criticalResultId(page, accession);
        await logCallback(page, resultId, ONLY_CALL, "CONFIRMED");
        await validateResults(page, accession);
        return accession;
      });

    await test.step("order A's report: both attempts oldest first, 1 of 2 tests", async () => {
      const text = await reportText(await printedReport(page, twice));
      expect(text).toContain(BODY_NAME);
      const table = text.indexOf("CRITICAL VALUE CALLBACKS");
      expect(table).toBeGreaterThan(-1);
      expect(text).toContain("TEST VALUE CALLED CALLED TO TIME BY OUTCOME");
      expect(text).toMatch(attempt(FIRST_CALL, "Unable to reach"));
      expect(text).toMatch(attempt(SECOND_CALL, "Read back confirmed"));
      expect(text.indexOf(FIRST_CALL, table)).toBeGreaterThan(table);
      expect(text.indexOf(SECOND_CALL, table)).toBeGreaterThan(
        text.indexOf(FIRST_CALL, table),
      );
      const coverage = text.indexOf("ACCREDITATION COVERAGE");
      expect(coverage).toBeGreaterThan(table);
      expect(text.slice(coverage)).toMatch(
        new RegExp(`${BODY_NAME}: [^:]+ \\(1 of 2 tests\\)\\.`),
      );
    });

    await test.step("order B's report: no attempts table, 1 of 1 tests", async () => {
      const text = await reportText(await printedReport(page, once));
      expect(text).toContain(ONLY_CALL);
      expect(text).not.toContain("CRITICAL VALUE CALLBACKS");
      expect(text).toMatch(
        new RegExp(`${BODY_NAME}: [^:]+ \\(1 of 1 tests\\)\\.`),
      );
    });
  });
});
