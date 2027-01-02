import { format, isValid, parse } from "date-fns";
import { labNow } from "../../utils/labClock";

export const BATCH_ENDPOINT = "/rest/batch-workplans";

export const QC_OVERRIDE_PERMISSION = "qa.qc.override";

export const MAX_BATCH_NAME_LENGTH = 100;

/** QC statuses that expand their batch tile on load (FR-QC-008). */
export const AUTO_EXPAND_QC = ["OVERDUE", "FAILED", "VIOLATION", "LOT_EXPIRED"];

export const statusTagType = (status) => {
  switch (status) {
    case "ACTIVE":
      return "blue";
    case "COMPLETED":
      return "green";
    case "ARCHIVED":
      return "gray";
    case "DRAFT":
    default:
      return "purple";
  }
};

/** FR-QC-004: the Carbon Tag kind for each QC status. */
export const qcTagType = (status) => {
  switch (status) {
    case "PASS":
      return "green";
    case "OVERDUE":
    case "FAILED":
    case "VIOLATION":
      return "red";
    case "ESTABLISHMENT":
      return "purple";
    case "NOT_RUN":
    case "LOT_EXPIRED":
    case "NO_CONTROL_LOT":
    default:
      return "gray";
  }
};

/** FR-WP-005: Routine gray, ASAP purple, STAT red. */
export const priorityTagType = (priority) => {
  switch (priority) {
    case "STAT":
    case "FUTURE_STAT":
      return "red";
    case "ASAP":
    case "TIMED":
      return "purple";
    case "ROUTINE":
    default:
      return "gray";
  }
};

/** Notification kind for a non-pass QC status (FR-QC-005). */
export const qcNotificationKind = (status) =>
  status === "ESTABLISHMENT" || status === "NOT_RUN" ? "warning" : "error";

export const parseJson = async (response) => {
  if (!response) {
    return null;
  }
  try {
    return await response.json();
  } catch {
    return null;
  }
};

const displayPattern = (dateLocale) =>
  dateLocale === "fr-FR" ? "dd/MM/yyyy" : "MM/dd/yyyy";

/**
 * A date typed in the site's display format, as yyyy-MM-dd, or "" when it is
 * empty or not a date.
 */
export const displayDateToIso = (text, dateLocale) => {
  if (!text) {
    return "";
  }
  const parsed = parse(text, displayPattern(dateLocale), labNow());
  return isValid(parsed) ? format(parsed, "yyyy-MM-dd") : "";
};

export const isoToDisplayDate = (date, dateLocale) =>
  date ? format(date, displayPattern(dateLocale)) : "";

const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/;

/** A yyyy-MM-dd date from a page address, or "" when it is not a real date. */
export const isoDatePreset = (value) => {
  if (!ISO_DATE.test(value || "")) {
    return "";
  }
  const parsed = parse(value, "yyyy-MM-dd", labNow());
  return isValid(parsed) && format(parsed, "yyyy-MM-dd") === value ? value : "";
};

/** A yyyy-MM-dd date in the site's display format, or "" when there is none. */
export const isoTextToDisplayDate = (value, dateLocale) =>
  value
    ? isoToDisplayDate(parse(value, "yyyy-MM-dd", labNow()), dateLocale)
    : "";

/**
 * The LocalDateTime the bench QC capture expects ("yyyy-MM-ddTHH:mm:00"), from
 * a display date and an HH:mm time, or null when either is incomplete.
 */
export const toLocalDateTime = (displayDate, time, dateLocale) => {
  const isoDate = displayDateToIso(displayDate, dateLocale);
  if (!isoDate || !/^([01]\d|2[0-3]):[0-5]\d$/.test(time || "")) {
    return null;
  }
  return `${isoDate}T${time}:00`;
};

/**
 * Whether a display date and HH:mm time name the minute of `now`, the lab's
 * current minute: a control timed then is stamped by the server when it is
 * saved, which a minute's precision or a skewed browser clock cannot misorder
 * against a release made in that minute.
 */
export const isCurrentMinute = (displayDate, time, dateLocale, now) =>
  toLocalDateTime(displayDate, time, dateLocale) ===
  format(now, "yyyy-MM-dd'T'HH:mm:00");

export const formatDateTime = (intl, value) =>
  value
    ? intl.formatDate(new Date(value), {
        year: "numeric",
        month: "short",
        day: "2-digit",
        hour: "2-digit",
        minute: "2-digit",
      })
    : "";

export const formatDate = (intl, value) =>
  value
    ? intl.formatDate(new Date(value), {
        year: "numeric",
        month: "short",
        day: "2-digit",
      })
    : "";

/** The test names a batch's control lot statuses talk about. */
export const qcSubjects = (qc) => {
  const lot = (qc?.lots || []).find(
    (candidate) => candidate.status === qc.status,
  );
  return {
    test: lot?.testName || (qc?.testsWithoutControlLot || []).join(", ") || "",
    instrument: qc?.instrumentName || "",
    lot,
  };
};

/** The most rows the pending tests page answers at once. */
export const PRINT_PAGE_SIZE = 100;

/** The query keys of the pending list that a printed list carries over. */
export const PRINT_LIST_KEYS = [
  "search",
  "testId",
  "panelId",
  "testSectionId",
  "priority",
  "fromDate",
  "toDate",
  "sort",
  "direction",
];

/**
 * The query of a printed list: the pending list's filters, search and sort,
 * without its page (OGC-1807).
 */
export const printListQuery = (search) => {
  const source = new URLSearchParams(search);
  const kept = new URLSearchParams();
  PRINT_LIST_KEYS.forEach((key) =>
    source.getAll(key).forEach((value) => kept.append(key, value)),
  );
  return kept;
};

const byLabNumber = (left, right) => {
  const a = left.accessionNumber || "";
  const b = right.accessionNumber || "";
  if (a !== b) return a < b ? -1 : 1;
  return Number(left.analysisId) - Number(right.analysisId);
};

/**
 * Every row of a printed list (OGC-1807 FR-A2): the chosen tests when there
 * are any, read in groups of {@link PRINT_PAGE_SIZE} and put in lab number
 * order, else every page of the filtered list in the list's own order. A test
 * that is no longer pending drops out. Resolves to null when any page fails,
 * so a partial list is never printed, and when the list stops being wanted
 * before its last page, so a page left behind reads no further.
 *
 * @param fetchPage resolves the parsed answer of one pending tests page query
 * @param stillWanted asked before each page; false stops the reading
 */
export const loadPrintRows = async (
  query,
  chosenIds,
  fetchPage,
  stillWanted = () => true,
) => {
  const valid = (page) => page && Array.isArray(page.items);
  if (chosenIds && chosenIds.length > 0) {
    const rows = [];
    for (let at = 0; at < chosenIds.length; at += PRINT_PAGE_SIZE) {
      if (!stillWanted()) return null;
      const params = new URLSearchParams();
      chosenIds
        .slice(at, at + PRINT_PAGE_SIZE)
        .forEach((id) => params.append("analysisId", id));
      params.set("page", "1");
      params.set("pageSize", String(PRINT_PAGE_SIZE));
      const page = await fetchPage(params);
      if (!valid(page)) return null;
      rows.push(...page.items);
    }
    return rows.sort(byLabNumber);
  }
  const rows = [];
  const seen = new Set();
  let pages = 1;
  for (let number = 1; number <= pages; number++) {
    if (!stillWanted()) return null;
    const params = new URLSearchParams(query);
    params.set("page", String(number));
    params.set("pageSize", String(PRINT_PAGE_SIZE));
    const page = await fetchPage(params);
    if (!valid(page)) return null;
    if (number === 1) {
      pages = Math.max(1, Math.ceil(Number(page.total || 0) / PRINT_PAGE_SIZE));
    }
    page.items.forEach((row) => {
      if (seen.has(row.analysisId)) return;
      seen.add(row.analysisId);
      rows.push(row);
    });
  }
  return rows;
};
