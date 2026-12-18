import { test, expect } from "../../../helpers/test-base";
import type { Page } from "@playwright/test";
import { chooseCarbonOption } from "../../../helpers/carbon-select";
import {
  createSampleOrder,
  enterResults,
  validateResults,
} from "../../../helpers/seed-tat-data";

const API_PREFIX = "/api/OpenELIS-Global";
const REPORTING_API = `${API_PREFIX}/rest/reports/data-export`;
const USER_ENDPOINT = `${API_PREFIX}/rest/UnifiedSystemUser`;

const COLUMNS = [
  "Observation ID",
  "Status",
  "Lab Section",
  "Test Name",
  "Result Value",
  "Effective Date",
  "Issued Date",
];

let browserErrors: string[];

test.beforeEach(async ({ page }) => {
  browserErrors = [];
  page.on("pageerror", (error) => browserErrors.push(error.message));
});

test.afterEach(() => {
  expect(browserErrors).toEqual([]);
});

function parseCsv(text: string): string[][] {
  const rows: string[][] = [];
  let row: string[] = [];
  let cell = "";
  let quoted = false;
  for (let i = 0; i < text.length; i++) {
    const char = text[i];
    if (char === '"') {
      if (quoted && text[i + 1] === '"') {
        cell += '"';
        i++;
      } else {
        quoted = !quoted;
      }
    } else if (!quoted && char === ",") {
      row.push(cell);
      cell = "";
    } else if (!quoted && char === "\r" && text[i + 1] === "\n") {
      row.push(cell);
      rows.push(row);
      row = [];
      cell = "";
      i++;
    } else {
      cell += char;
    }
  }
  expect(quoted).toBe(false);
  expect(cell).toBe("");
  expect(row).toEqual([]);
  return rows;
}

function dateWindowAroundToday(): { dateFrom: string; dateTo: string } {
  const dayMs = 86_400_000;
  const now = Date.now();
  return {
    dateFrom: new Date(now - dayMs).toISOString().slice(0, 10),
    dateTo: new Date(now + dayMs).toISOString().slice(0, 10),
  };
}

async function csrfFromSession(page: Page): Promise<string> {
  const res = await page.request.get(`${API_PREFIX}/session`);
  expect(res.status()).toBe(200);
  const data = (await res.json()) as { csrf?: string };
  return data.csrf || "";
}

async function seedValidatedObservation(page: Page): Promise<{
  accession: string;
  testName: string;
  minIssuedMs: number;
}> {
  const minIssuedMs = Date.now() - 10_000;
  const accession = await createSampleOrder(page, {
    labNo: "",
    receivedDate: "",
    receivedTime: "",
  });
  expect(accession).toBeTruthy();

  const logbookRes = await page.request.get(
    `${API_PREFIX}/rest/LogbookResults?labNumber=${encodeURIComponent(accession)}`,
  );
  expect(logbookRes.status()).toBe(200);
  const logbook = (await logbookRes.json()) as {
    testResult?: { testName?: string }[];
  };
  const testName = logbook.testResult?.[0]?.testName || "";
  expect(testName).toBeTruthy();

  await enterResults(page, accession);
  await validateResults(page, accession);
  return { accession, testName, minIssuedMs };
}

interface SyncedObservationRow {
  observationId: string;
  labSection: string;
  testName: string;
  resultValue: string;
  issuedDate: string;
}

async function waitForSyncedFhirObservation(
  page: Page,
  dateFrom: string,
  dateTo: string,
  expectedTestName: string,
  minIssuedMs: number,
): Promise<SyncedObservationRow> {
  let matched: SyncedObservationRow | null = null;
  const csrf = await csrfFromSession(page);

  await expect
    .poll(
      async () => {
        const submitRes = await page.request.post(`${REPORTING_API}/jobs`, {
          headers: { "X-CSRF-Token": csrf },
          data: {
            schemaVersion: 1,
            reportType: "FHIR_OBSERVATIONS",
            layout: "TABLE",
            clientRequestId: crypto.randomUUID(),
            selectedVariables: [
              "observationId",
              "labSection",
              "testName",
              "resultValue",
              "issuedDate",
            ],
            filterSpec: {
              dateFrom,
              dateTo,
              labSectionIds: [],
              testIds: [],
              resultStatuses: [],
              dateBasis: "issued",
            },
          },
        });
        if (submitRes.status() !== 202) {
          return false;
        }
        const job = (await submitRes.json()) as { id: string };

        let state = "QUEUED";
        let failureCode: string | null = null;
        await expect
          .poll(
            async () => {
              const detailRes = await page.request.get(
                `${REPORTING_API}/jobs/${encodeURIComponent(job.id)}`,
              );
              if (!detailRes.ok()) {
                return "POLL_ERROR";
              }
              const detail = (await detailRes.json()) as {
                state: string;
                failureCode?: string;
              };
              state = detail.state;
              failureCode = detail.failureCode ?? null;
              return state;
            },
            { timeout: 15_000, intervals: [500, 1000] },
          )
          .toMatch(/^(READY|FAILED)$/);

        if (state === "FAILED") {
          throw new Error(
            `FHIR_OBSERVATIONS poll export failed: ${failureCode}`,
          );
        }

        const dlRes = await page.request.get(
          `${REPORTING_API}/jobs/${encodeURIComponent(job.id)}/download`,
        );
        if (!dlRes.ok()) {
          return false;
        }
        const body = (await dlRes.body()).toString("utf8");
        const withoutBom = body.startsWith("\uFEFF") ? body.slice(1) : body;
        const [headers, ...records] = parseCsv(withoutBom);
        const col = (row: string[], name: string) =>
          row[headers.indexOf(name)] || "";

        const found = records.find((row) => {
          const issuedMs = Date.parse(col(row, "Issued Date"));
          return (
            col(row, "Test Name") === expectedTestName &&
            col(row, "Observation ID") !== "" &&
            col(row, "Lab Section") !== "" &&
            col(row, "Result Value") !== "" &&
            !Number.isNaN(issuedMs) &&
            issuedMs >= minIssuedMs
          );
        });
        if (!found) {
          return false;
        }
        matched = {
          observationId: col(found, "Observation ID"),
          labSection: col(found, "Lab Section"),
          testName: col(found, "Test Name"),
          resultValue: col(found, "Result Value"),
          issuedDate: col(found, "Issued Date"),
        };
        return true;
      },
      { timeout: 30_000, intervals: [2000, 2000, 3000] },
    )
    .toBe(true);

  return matched!;
}

async function addField(page: Page, label: string) {
  const search = page.getByRole("searchbox", {
    name: "Find a field",
    exact: true,
  });
  await search.fill(label);
  await page.getByRole("button", { name: `Add ${label}`, exact: true }).click();
  await expect(
    page.getByRole("button", { name: `Added ${label}`, exact: true }),
  ).toHaveAttribute("aria-disabled", "true");
  await page.getByRole("button", { name: "Clear search", exact: true }).click();
}

async function runFhirObservationsUiExport(
  page: Page,
  dateFrom: string,
  dateTo: string,
): Promise<{ headers: string[]; records: string[][] }> {
  await page.goto("/reports/custom-data-export");
  await page
    .getByRole("button", { name: "Start a new export", exact: true })
    .click();
  await chooseCarbonOption(
    page.getByRole("combobox", { name: "Configured reports" }),
    "FHIR Observations",
  );

  for (const label of COLUMNS) {
    await addField(page, label);
  }

  await page
    .getByRole("button", { name: "Next: Set Filters", exact: true })
    .click();

  const dateBasis = page.getByLabel("Date basis");
  await expect(dateBasis).toBeVisible();
  await expect(dateBasis.locator("option")).toHaveText([
    "Effective date",
    "Issued date",
  ]);
  await dateBasis.selectOption("issued");
  await expect(dateBasis).toHaveValue("issued");

  await page.getByLabel("Date from", { exact: true }).fill(dateFrom);
  await page.getByLabel("Date to", { exact: true }).fill(dateTo);

  await page
    .getByRole("button", { name: "Next: Review & Submit", exact: true })
    .click();

  const generateButton = page.getByRole("button", {
    name: "Generate CSV",
    exact: true,
  });
  await expect(generateButton).toBeEnabled();

  await expect(
    page
      .getByRole("list", { name: "CSV columns in order" })
      .getByRole("listitem"),
  ).toHaveText(COLUMNS);

  await generateButton.click();
  const current = page.getByRole("region", { name: "Your current report" });
  const link = current.getByRole("link", { name: "Download CSV" });
  await expect(link).toBeVisible({ timeout: 30_000 });

  const downloadPromise = page.waitForEvent("download");
  await link.click();
  const download = await downloadPromise;
  expect(await download.failure()).toBeNull();

  const stream = await download.createReadStream();
  const chunks: Buffer[] = [];
  for await (const chunk of stream) {
    chunks.push(Buffer.from(chunk));
  }
  const bytes = Buffer.concat(chunks);
  expect([...bytes.subarray(0, 3)]).toEqual([0xef, 0xbb, 0xbf]);

  const [headers, ...records] = parseCsv(bytes.subarray(3).toString("utf8"));
  return { headers, records };
}

async function createSectionRestrictedReportUser(
  page: Page,
  excludedSectionName: string,
): Promise<{ username: string; password: string }> {
  const templateRes = await page.request.get(
    `${USER_ENDPOINT}?ID=0&startingRecNo=1&roleFilter=`,
  );
  expect(templateRes.status()).toBe(200);
  const template = (await templateRes.json()) as {
    labUnitRoles: { roleId: string; roleName: string }[];
    testSections: { id: string; value: string }[];
    expirationDate: string;
    timeout: string;
  };
  const reportsRole = template.labUnitRoles.find(
    (role) => role.roleName === "Reports",
  );
  expect(reportsRole?.roleId).toBeTruthy();

  const otherSection = template.testSections.find(
    (section) => section.value !== excludedSectionName,
  );
  expect(otherSection?.id).toBeTruthy();

  const suffix = Array.from({ length: 8 }, () =>
    String.fromCharCode(97 + Math.floor(Math.random() * 26)),
  ).join("");
  const username = `pw_fhir_obs_${suffix}`;
  const password = process.env.TEST_PASS || "Pw!Passw0rd";

  const created = await page.request.post(USER_ENDPOINT, {
    headers: { "X-CSRF-Token": await csrfFromSession(page) },
    data: {
      ...template,
      globalRoles: undefined,
      labUnitRoles: undefined,
      testSections: undefined,
      loginUserId: "",
      systemUserId: "",
      userLoginName: username,
      userFirstName: "FhirReporting",
      userLastName: suffix,
      userPassword: password,
      confirmPassword: password,
      allowCopyUserRoles: "N",
      selectedRoles: [],
      selectedTestSectionLabUnits: {
        [otherSection!.id]: [reportsRole!.roleId],
      },
    },
  });
  expect(created.status(), await created.text()).toBe(200);
  expect(await created.json()).toEqual({
    forward: "redirect:/UnifiedSystemUser",
  });

  return { username, password };
}

test.describe("FHIR Observations Custom Data Export", () => {
  test("exports validated Observation from HAPI FHIR with test_section category and issued date", async ({
    page,
  }, testInfo) => {
    testInfo.setTimeout(120_000);
    const { testName, minIssuedMs } = await seedValidatedObservation(page);
    const { dateFrom, dateTo } = dateWindowAroundToday();

    const synced = await waitForSyncedFhirObservation(
      page,
      dateFrom,
      dateTo,
      testName,
      minIssuedMs,
    );

    const { headers, records } = await runFhirObservationsUiExport(
      page,
      dateFrom,
      dateTo,
    );
    expect(headers).toEqual(COLUMNS);

    const row = records.find(
      (cells) =>
        cells[headers.indexOf("Observation ID")] === synced.observationId,
    );
    expect(row).toBeTruthy();
    const at = (colName: string) => row![headers.indexOf(colName)];
    expect(at("Observation ID")).toBe(synced.observationId);
    expect(at("Status")).toBe("final");
    expect(at("Lab Section")).toBe(synced.labSection);
    expect(at("Test Name")).toBe(synced.testName);
    expect(at("Result Value")).toBeTruthy();
    expect(at("Effective Date")).toBeTruthy();
    expect(at("Issued Date")).toBeTruthy();
  });

  test("enforces lab-section RBAC via Observation.category filter", async ({
    page,
    browser,
  }, testInfo) => {
    testInfo.setTimeout(120_000);
    const { testName, minIssuedMs } = await seedValidatedObservation(page);
    const { dateFrom, dateTo } = dateWindowAroundToday();

    const synced = await waitForSyncedFhirObservation(
      page,
      dateFrom,
      dateTo,
      testName,
      minIssuedMs,
    );

    const restricted = await createSectionRestrictedReportUser(
      page,
      synced.labSection,
    );

    const restrictedContext = await browser.newContext({
      ignoreHTTPSErrors: true,
    });
    const restrictedPage = await restrictedContext.newPage();
    try {
      await restrictedPage.goto("/login");
      await restrictedPage.locator("#loginName").fill(restricted.username);
      await restrictedPage.locator("#password").fill(restricted.password);
      await restrictedPage.locator('[data-cy="loginButton"]').click();
      await expect(restrictedPage).toHaveURL(/\/$/);
      await expect(
        restrictedPage.getByRole("navigation", { name: "Side navigation" }),
      ).toBeVisible();

      const { headers, records } = await runFhirObservationsUiExport(
        restrictedPage,
        dateFrom,
        dateTo,
      );
      expect(headers).toEqual(COLUMNS);
      for (const cells of records) {
        expect(cells[headers.indexOf("Observation ID")]).not.toBe(
          synced.observationId,
        );
        expect(cells[headers.indexOf("Lab Section")]).not.toBe(
          synced.labSection,
        );
      }
    } finally {
      await restrictedContext.close();
    }
  });
});
