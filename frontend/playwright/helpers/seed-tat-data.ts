import { Page } from "@playwright/test";

/**
 * TAT E2E test data seeding helpers.
 *
 * Runs the real result-entry → validation chain on existing fixture
 * sample accessions so the TAT Report has `analysis.released_date`
 * populated. Mirrors the React UI save pattern exactly
 * (SearchResultForm.js:1918-1933) — same endpoint, same payload shape.
 *
 * Prerequisite: fixture samples already exist (loaded by
 * `load-test-fixtures.sh` in the core E2E setup). Callers
 * pass accessions that already have an analysis in a status that shows
 * up in /rest/LogbookResults (e.g. NotStarted).
 *
 * All network calls use `page.evaluate(fetch)` so they share the
 * browser's authenticated session (JSESSIONID + CSRF in localStorage).
 */

const API_PREFIX = "/api/OpenELIS-Global";

async function apiCall<T = unknown>(
  page: Page,
  path: string,
  init: { method?: "GET" | "POST"; body?: unknown } = {},
): Promise<T> {
  const result = await page.evaluate(
    async ({ p, m, b }) => {
      const csrf = localStorage.getItem("CSRF") || "";
      const res = await fetch(p, {
        method: m,
        credentials: "include",
        headers: {
          "Content-Type": "application/json",
          Accept: "application/json",
          "X-CSRF-Token": csrf,
        },
        body: b ? JSON.stringify(b) : undefined,
      });
      const text = await res.text().catch(() => "");
      return { status: res.status, text };
    },
    { p: path, m: init.method ?? "GET", b: init.body },
  );
  if (result.status < 200 || result.status >= 300) {
    throw new Error(
      `API ${init.method ?? "GET"} ${path} failed: HTTP ${result.status}: ${result.text.substring(0, 400)}`,
    );
  }
  try {
    return JSON.parse(result.text) as T;
  } catch {
    throw new Error(
      `API ${init.method ?? "GET"} ${path} returned non-JSON: ${result.text.substring(0, 400)}`,
    );
  }
}

interface LogbookItem {
  resultType?: string;
  defaultResultValue?: string;
  dictionaryResults?: { id: string; value: string }[];
  shadowResultValue?: string;
  reportable?: string | boolean;
}

interface LogbookResponse {
  testResult?: LogbookItem[];
}

interface ValidationResponse {
  resultList?: { isAccepted?: string | boolean }[];
}

/**
 * Pick a valid result value for the given item by type.
 * Dictionary/multi-select tests expect a dictionary row ID (not a
 * numeric literal); numeric/text accept the string fallback.
 */
function valueForItem(item: LogbookItem, numericFallback: string): string {
  const t = (item.resultType || "").toUpperCase();
  if (t === "D" || t === "M") {
    return (
      item.defaultResultValue ||
      item.dictionaryResults?.[0]?.id ||
      numericFallback
    );
  }
  return numericFallback;
}

/**
 * Enter results for all analyses on an EXISTING accession.
 *
 * Mirrors the React UI save pattern at `SearchResultForm.js:1918-1933`:
 * fetch the logbook view, mutate the in-memory state (coerce
 * `reportable` Y/N → boolean, delete the nested `result` object, set
 * `shadowResultValue` — the field the user's input is bound to), POST
 * the whole thing back unchanged otherwise.
 *
 * Why `shadowResultValue` matters: the backend routes items by
 * `ResultUtil.areResults()` (ResultUtil.java:206-212), which gates on
 * `shadowResultValue`. If blank, the item is shunted to
 * `analysisOnlyChangeResults` and no Result row is created — which is
 * why the prior helper (sending `resultValue` only) persisted nothing
 * despite returning HTTP 200.
 */
export async function enterResults(
  page: Page,
  accessionNumber: string,
  numericFallback = "5.5",
): Promise<void> {
  const logbook = await apiCall<LogbookResponse>(
    page,
    `${API_PREFIX}/rest/LogbookResults?labNumber=${accessionNumber}`,
  );

  if ((logbook.testResult ?? []).length === 0) {
    throw new Error(
      `enterResults(${accessionNumber}): LogbookResults returned 0 analyses. ` +
        `Confirm the accession exists, has at least one analysis, and is in an allowable status (NotStarted/Entered).`,
    );
  }

  const body = JSON.parse(JSON.stringify(logbook)) as LogbookResponse;
  for (const item of body.testResult ?? []) {
    const m = item as Record<string, unknown>;
    const value = valueForItem(item, numericFallback);
    m.reportable = m.reportable === "N" ? false : true;
    // Set BOTH resultValue and shadowResultValue. Jackson calls setters in
    // property order on deserialization, and TestResultItem.setResultValue
    // (line 571-574) cascades via `setShadowResultValue(results)`. If we set
    // only `shadowResultValue`, the GET-echoed `resultValue: ""` runs its
    // setter afterward and clobbers shadowResultValue back to "". Setting
    // both fields to the same value makes the cascade a no-op.
    m.resultValue = value;
    m.shadowResultValue = value;
    // Required: ResultsUpdateDataSet.isUpdated (line 123) gates on
    // item.getIsModified() AND areResults(). In the UI, React's onChange
    // handler sets isModified=true on rows the user edits; our automated
    // seed must do the same explicitly.
    m.isModified = true;
    // OGC-1417: the server refuses a critical value, or one outside the valid
    // range, until the person entering it has acknowledged it. A seed stands
    // in for that person, so it gives the acknowledgement the modal asks for.
    m.criticalAcknowledged = true;
    m.invalidResultConfirmed = true;
    delete m.result;
  }

  await apiCall(page, `${API_PREFIX}/rest/LogbookResults`, {
    method: "POST",
    body,
  });
}

/**
 * Accept/release all results on an EXISTING accession.
 *
 * Mirrors the UI AccessionValidation save: GET echo back with
 * `isAccepted` flipped to true. After this returns,
 * `analysis.released_date` is populated.
 */
export async function validateResults(
  page: Page,
  accessionNumber: string,
): Promise<void> {
  const validation = await apiCall<ValidationResponse>(
    page,
    `${API_PREFIX}/rest/AccessionValidation?accessionNumber=${accessionNumber}`,
  );

  if ((validation.resultList ?? []).length === 0) {
    throw new Error(
      `validateResults(${accessionNumber}): AccessionValidation returned 0 results. ` +
        `Ensure enterResults() was called first and persisted.`,
    );
  }

  const body = JSON.parse(JSON.stringify(validation)) as ValidationResponse;
  for (const item of body.resultList ?? []) {
    item.isAccepted = true;
  }

  await apiCall(page, `${API_PREFIX}/rest/AccessionValidation`, {
    method: "POST",
    body,
  });
}

/**
 * Complete the analysis chain on an EXISTING accession: result entry
 * + validation. Populates `started_date`, `completed_date`, and
 * `released_date` on the analysis.
 */
export async function completeAnalysisChain(
  page: Page,
  accessionNumber: string,
): Promise<void> {
  await enterResults(page, accessionNumber);
  await validateResults(page, accessionNumber);
}

export async function completeAnalysisChains(
  page: Page,
  accessionNumbers: string[],
): Promise<void> {
  for (const accession of accessionNumbers) {
    await completeAnalysisChain(page, accession);
  }
}

/**
 * Provision fresh accessions via `createSampleOrder` and run the full
 * analysis chain on each (enter results + validate). Returns the
 * generated accession numbers.
 *
 * Works in any environment with foundational fixtures loaded, including
 * the core-mode Playwright CI job that runs specs under `tests/demo/core/`.
 *
 * Each accession ends up with `released_date` populated, which is what
 * the TAT Report queries.
 */
export async function createAndCompleteAccessions(
  page: Page,
  count: number,
): Promise<string[]> {
  const accessionNumbers: string[] = [];
  for (let i = 0; i < count; i++) {
    const accession = await createSampleOrder(page, {
      labNo: "",
      receivedDate: "",
      receivedTime: "",
    });
    if (!accession) {
      throw new Error(
        `createAndCompleteAccessions: createSampleOrder returned no accession at index ${i} of ${count}`,
      );
    }
    await completeAnalysisChain(page, accession);
    accessionNumbers.push(accession);
  }
  return accessionNumbers;
}

/* ---------------------------------------------------------------------
 * createSampleOrder — create a fresh sample order from scratch.
 *
 * Consumer: `seed-esig-data.ts` (E-Signature flow tests need a newly
 * created accession, not a fixture one). Kept here rather than in its
 * own file because it's a sibling of the fixture-based seed helpers
 * above and both serve E2E setup.
 * ------------------------------------------------------------------- */

export interface SampleConfig {
  labNo: string;
  /** Not sent: the order is dated with the server's own today. */
  receivedDate: string;
  /** "09:30"; empty for the server's time now. */
  receivedTime: string;
  priority?: "routine" | "stat";
  /** Sample type to order against; defaults to the seeded type used by TAT data. */
  sampleTypeId?: string;
  /** Comma-separated test ids for that sample type. */
  testIds?: string;
  /** Comma-separated panel ids those tests were ordered through. */
  panelIds?: string;
  /** Provider person id; defaults to the id seeded with the TAT data. */
  providerPersonId?: string;
  /** Referring site (organization) id; defaults to the TAT-seeded site. */
  referringSiteId?: string;
  /** Overrides for the new patient, e.g. a blank sex or birth date. */
  patient?: { gender?: string; birthDateForDisplay?: string };
  /** Tubes of the sample type to collect, each with the same tests; 1 by default. */
  tubes?: number;
  /** Marks the order as an EQA sample of this priority, as Add Order's EQA switch does. */
  eqaPriority?: "STANDARD" | "URGENT" | "CRITICAL";
  /** The EQA scheme enrollment an EQA order belongs to; the server refuses one without it. */
  eqaProgramId?: string;
}

/**
 * Today, a next visit date and the time now, as the server reports them.
 *
 * The server's zone is neither the runner's nor always UTC: the
 * analyzer-harness stack that dev-stack runs keeps Africa/Nairobi. The order
 * form checks its dates against the server's own today, so a date taken from
 * a UTC clock was a day behind it from 21:00 to 24:00 UTC, was read in the
 * wrong day/month order, and the order was refused with HTTP 400. The open
 * configuration endpoint carries the server's date and time, formatted the
 * way that deployment formats dates, so they are sent as they come. The next
 * visit must be strictly after today: the same day a year on (four years on
 * from 29 February) is, whichever order the deployment reads day and month in.
 */
export function serverOrderDates(configProps: {
  currentDateAsText?: string;
  currentTimeAsText?: string;
}): { today: string; nextVisit: string; time: string } {
  const today = String(configProps?.currentDateAsText || "");
  const time = String(configProps?.currentTimeAsText || "");
  const parts = today.split("/");
  if (
    parts.length !== 3 ||
    !parts.every((part) => /^\d+$/.test(part)) ||
    parts[2].length !== 4 ||
    !time
  ) {
    throw new Error(
      `open-configuration-properties reported the date "${today}" and the ` +
        `time "${time}"; an order seed needs both, as DD/MM/YYYY or ` +
        "MM/DD/YYYY and HH:MM, to date the order the way the server does.",
    );
  }
  const leapDay = [parts[0], parts[1]].sort().join("/") === "02/29";
  const nextVisit = [
    parts[0],
    parts[1],
    String(Number(parts[2]) + (leapDay ? 4 : 1)),
  ].join("/");
  return { today, nextVisit, time };
}

/**
 * Create a sample order via `/rest/SamplePatientEntry`.
 *
 * Creates the order, sample, and initial analyses (in NotStarted
 * state). Populates `orderCreated` (enteredDate), `collected`
 * (collectionDate), and `received` (receivedTimestamp) on the
 * analysis.
 *
 * Returns the generated accession number on success, or "" on server
 * error. Mirrors the exact browser payload captured from the React
 * UI's Add Order workflow — only dynamic values are parameterized.
 */
export async function createSampleOrder(
  page: Page,
  config: SampleConfig,
): Promise<string> {
  const { receivedTime, priority } = config;
  const sampleTypeId = config.sampleTypeId || "2";
  const testIds = config.testIds || "13";
  const providerPersonId = config.providerPersonId || "9000002";
  const referringSiteId = config.referringSiteId || "9000100";

  // Open the app so the browser has the session the requests below use.
  // The home page, not an order form: the order form generates a lab
  // number as it opens.
  await page.goto("/", {
    waitUntil: "domcontentloaded",
    timeout: 15_000,
  });

  const configRes = await page.request.get(
    `${API_PREFIX}/rest/open-configuration-properties`,
  );
  const server = serverOrderDates(await configRes.json());
  const today = server.today;
  const time = receivedTime || server.time;
  const uniqueId = String(Date.now());

  // Step 1: generate accession number via the same endpoint the UI uses.
  const genResult = await page.evaluate(async () => {
    const csrf = localStorage.getItem("CSRF") || "";
    const r = await fetch(
      "/api/OpenELIS-Global/rest/SampleEntryGenerateScanProvider",
      {
        credentials: "include",
        headers: { "X-CSRF-Token": csrf },
      },
    );
    return r.text();
  });
  const generatedLabNo = JSON.parse(genResult).body || "";
  if (!generatedLabNo) {
    console.warn("createSampleOrder: failed to generate accession number");
    return "";
  }

  // Step 2: POST — mirrors the exact browser payload shape.
  const form = {
    rememberSiteAndRequester: false,
    currentDate: null,
    projects: null,
    customNotificationLogic: false,
    patientEmailNotificationTestIds: [],
    patientSMSNotificationTestIds: [],
    providerEmailNotificationTestIds: [],
    providerSMSNotificationTestIds: [],
    patientUpdateStatus: "NO_ACTION",
    referralItems: [],
    referralOrganizations: null,
    referralReasons: null,
    sampleTypes: null,
    sampleXML:
      `<?xml version="1.0" encoding="utf-8"?>` +
      `<samples>` +
      (
        `<sample sampleID='${sampleTypeId}' date='' time='' ` +
        `collector='' quantity='' uom='' tests='${testIds}' testSectionMap='' testSampleTypeMap='' ` +
        `panels='${config.panelIds || ""}' rejected='false' rejectReasonId='' initialConditionIds='' ` +
        `storageLocationId='' storageLocationType='' storagePositionCoordinate='' ` +
        `gpsLatitude='' gpsLongitude='' gpsAccuracy='' gpsCaptureMethod='' ` +
        `numOrderLabels='1' numSpecimenLabels='1'/>`
      ).repeat(Math.max(1, config.tubes || 1)) +
      `</samples>`,
    patientProperties: {
      patientPK: "",
      patientUpdateStatus: "ADD",
      firstName: "Esig",
      lastName: "Testpatient",
      gender: "M",
      birthDateForDisplay: "01/01/1990",
      nationalId: uniqueId,
      subjectNumber: uniqueId,
      ...config.patient,
    },
    patientSearch: null,
    patientEnhancedSearch: null,
    patientClinicalProperties: null,
    sampleOrderItems: {
      newRequesterName: "",
      orderTypes: [],
      orderType: "",
      externalOrderNumber: "",
      labNo: generatedLabNo,
      requestDate: today,
      receivedDateForDisplay: today,
      receivedTime: time,
      nextVisitDate: server.nextVisit,
      requesterSampleID: "",
      referringPatientNumber: "",
      referringSiteId: referringSiteId,
      referringSiteDepartmentId: "",
      referringSiteCode: "",
      referringSiteName: "",
      referringSiteDepartmentName: "",
      referringSiteList: [],
      referringSiteDepartmentList: [],
      providersList: [],
      providerId: providerPersonId,
      providerPersonId: providerPersonId,
      providerFirstName: "Jim",
      providerLastName: "Jam",
      facilityAddressStreet: "",
      facilityAddressCommune: "",
      facilityPhone: "",
      facilityFax: "",
      paymentOptionSelection: "",
      paymentOptions: [],
      modified: true,
      sampleId: "",
      readOnly: false,
      billingReferenceNumber: "",
      testLocationCode: "",
      otherLocationCode: "",
      testLocationCodeList: [],
      program: "",
      programList: [],
      contactTracingIndexName: "",
      contactTracingIndexRecordNumber: "",
      priorityList: [],
      priority: priority ? priority.toUpperCase() : "ROUTINE",
      programId: "2",
      additionalQuestions: null,
      isEQASample: Boolean(config.eqaPriority),
      eqaProgramId: config.eqaProgramId || "",
      eqaProviderOrganizationId: "",
      eqaProviderSampleId: "",
      eqaParticipantId: "",
      eqaDeadline: "",
      eqaPriority: config.eqaPriority || "STANDARD",
    },
    initialSampleConditionList: [],
    sampleNatureList: null,
    testSectionList: [],
    warning: false,
    useReferral: false,
    rejectReasonList: null,
  };

  const result = await page.evaluate(async (formData) => {
    const csrf = localStorage.getItem("CSRF") || "";
    const res = await fetch("/api/OpenELIS-Global/rest/SamplePatientEntry", {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "X-CSRF-Token": csrf,
      },
      credentials: "include",
      body: JSON.stringify(formData),
    });
    const text = await res.text().catch(() => "");
    return { status: res.status, ok: res.ok, text };
  }, form);

  if (!result.ok) {
    console.warn(
      `createSampleOrder: server returned HTTP ${result.status}: ${result.text.substring(0, 200)}`,
    );
    return "";
  }
  try {
    const responseForm = JSON.parse(result.text);
    const responseLabNo = responseForm?.sampleOrderItems?.labNo || "";
    if (responseLabNo) {
      console.log(`createSampleOrder: ${responseLabNo}`);
      return responseLabNo;
    }

    console.warn(
      `createSampleOrder: no labNo in response (HTTP ${result.status})`,
    );
    return "";
  } catch {
    console.warn(
      `createSampleOrder: non-JSON response (HTTP ${result.status})`,
    );
    return "";
  }
}
