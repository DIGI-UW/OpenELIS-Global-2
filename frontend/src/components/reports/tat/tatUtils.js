/**
 * Format TAT hours as a human-readable string (e.g., "2h 30m").
 */
export function formatTat(hours) {
  if (hours == null) return "—";
  const totalMinutes = Math.round(hours * 60);
  const h = Math.floor(totalMinutes / 60);
  const m = totalMinutes % 60;
  if (h === 0 && m === 0) return "0h 0m";
  if (h === 0) return `${m}m`;
  if (m === 0) return `${h}h`;
  return `${h}h ${m}m`;
}

/** Trend bucket sizes, offered by the TAT trend and by every QI rate report. */
export const INTERVALS = [
  { id: "DAILY", labelKey: "reports.tat.daily" },
  { id: "WEEKLY", labelKey: "reports.tat.weekly" },
  { id: "MONTHLY", labelKey: "reports.tat.monthly" },
];

/**
 * How a tile shows a window's movement against the prior window: an arrow, the
 * size of the move, and whether that direction is good news. A difference
 * smaller than `flat` is no movement at all.
 */
export function windowDelta(diff, flat, format, higherBetter) {
  const isFlat = Math.abs(diff) < flat;
  return {
    tone: isFlat ? "flat" : (higherBetter ? diff > 0 : diff < 0) ? "good" : "bad",
    arrow: isFlat ? "—" : diff < 0 ? "↓" : "↑",
    text: isFlat ? "" : format(Math.abs(diff)),
  };
}

/**
 * Delta of a window's mean TAT vs the equal-length prior window. Under a
 * minute of difference reads as flat. Null when either window has no runs.
 * Shared by the QI Dashboard TAT tile and the QA Overview QI rollup.
 */
export function tatDelta(current, prior) {
  if (!(current?.totalCount > 0) || !(prior?.totalCount > 0)) return null;
  return windowDelta(current.mean - prior.mean, 1 / 60, formatTat, false);
}

/**
 * Delta of a percentage metric vs the prior window, to 2dp. `higherBetter`
 * says which direction is good news — compliance rises, rejections fall.
 */
export function pctDelta(current, prior, higherBetter) {
  if (current == null || prior == null) return null;
  return windowDelta(
    current - prior,
    0.005,
    (d) => `${d.toFixed(2)}%`,
    higherBetter,
  );
}

/** Matches TATReportRestController.MAX_DATE_RANGE_DAYS (leap-year inclusive). */
export const MAX_DATE_RANGE_DAYS = 366;

const ISO_DATE_RE = /^(\d{4})-(\d{2})-(\d{2})$/;
const MS_PER_DAY = 86_400_000;

function parseIsoDateUtc(value) {
  if (typeof value !== "string") return null;
  const match = ISO_DATE_RE.exec(value);
  if (!match) return null;
  const year = Number(match[1]);
  const month = Number(match[2]);
  const day = Number(match[3]);
  const utc = Date.UTC(year, month - 1, day);
  const check = new Date(utc);
  if (
    check.getUTCFullYear() !== year ||
    check.getUTCMonth() !== month - 1 ||
    check.getUTCDate() !== day
  ) {
    return null;
  }
  return utc;
}

/**
 * Validate a TAT report date range before opening CSV export.
 * Returns an i18n message key on error, or null when valid.
 */
export function validateTatDateRange(fromDate, toDate) {
  const from = parseIsoDateUtc(fromDate);
  const to = parseIsoDateUtc(toDate);
  if (from === null || to === null) {
    return "reports.tat.error.invalidDateRange";
  }
  if (from > to) {
    return "reports.tat.error.fromAfterTo";
  }
  if ((to - from) / MS_PER_DAY > MAX_DATE_RANGE_DAYS) {
    return "reports.tat.error.dateRangeExceeded";
  }
  return null;
}
