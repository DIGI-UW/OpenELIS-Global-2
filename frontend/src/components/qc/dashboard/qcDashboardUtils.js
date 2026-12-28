/**
 * QC Dashboard Shared Utilities
 *
 * Common helper functions for QC dashboard components.
 */

import { format } from "date-fns";
import { labWallClock } from "../../utils/labClock";
import {
  getFromOpenElisServer,
  postToOpenElisServerFullResponse,
} from "../../utils/Utils";

/** Error shown when a violation cannot be acknowledged. */
export const ACKNOWLEDGE_FAILED_KEY = "qc.violations.error.acknowledgeFailed";

/**
 * Reads the QC violations endpoint. The backend answers either with a bare
 * array or with an envelope, so both shapes are unwrapped here; onError runs
 * when the response is neither, leaving the caller to decide what to show.
 */
export const fetchViolations = (
  { unresolvedOnly = false } = {},
  onLoad,
  onError,
) => {
  const url = `/rest/qc/violations${unresolvedOnly ? "?unresolved=true" : ""}`;
  getFromOpenElisServer(url, (response) => {
    if (Array.isArray(response)) {
      onLoad(response);
    } else if (response && response.data) {
      onLoad(response.data.violations || response.data || []);
    } else {
      onError();
    }
  });
};

/** Acknowledges one violation. */
export const acknowledgeViolation = (violationId, onSuccess, onError) => {
  postToOpenElisServerFullResponse(
    `/rest/qc/violations/${violationId}/acknowledge`,
    JSON.stringify({}),
    (response) => (response.ok ? onSuccess() : onError()),
  );
};

/**
 * Maps a compliance color (GREEN/YELLOW/RED) to a Carbon Tag type.
 */
export const getComplianceTagType = (complianceColor) => {
  switch (complianceColor?.toUpperCase()) {
    case "GREEN":
      return "green";
    case "YELLOW":
      return "warm-gray";
    case "RED":
      return "red";
    case "NOT_CONFIGURED":
      return "gray";
    default:
      return "gray";
  }
};

/**
 * Returns the display label i18n key for a compliance color.
 */
export const getComplianceLabelKey = (complianceColor) => {
  switch (complianceColor?.toUpperCase()) {
    case "GREEN":
      return "qc.dashboard.instruments.status.green";
    case "YELLOW":
      return "qc.dashboard.instruments.status.yellow";
    case "RED":
      return "qc.dashboard.instruments.status.red";
    case "NOT_CONFIGURED":
      return "qc.dashboard.instruments.status.notConfigured";
    default:
      return "qc.dashboard.instruments.status.unknown";
  }
};

/**
 * Maps a violation severity to a Carbon Tag type.
 */
export const getSeverityTagType = (severity) => {
  return severity === "REJECTION" ? "red" : "warm-gray";
};

/**
 * Returns a Carbon Tag type based on a z-score (sigma value).
 * < 2σ   -> green (in control)
 * 2-3σ   -> warm-gray (warning)
 * >= 3σ  -> red (rejection)
 */
export const getZScoreBadgeType = (zScore) => {
  if (zScore == null) return "gray";
  const val = Math.abs(parseFloat(zScore));
  if (Number.isNaN(val)) return "gray";
  if (val >= 3) return "red";
  if (val >= 2) return "warm-gray";
  return "green";
};

/**
 * Formats a stored time in the site's date format (the pattern from
 * useSiteDateFormat) and a 24-hour time. An instant, sent as epoch milliseconds
 * or as ISO text with a zone, is shown on the lab's clock. ISO text without a
 * zone names no instant to convert, so its date and time are shown as sent.
 */
export const formatTimestamp = (value, datePattern) => {
  if (!value) return "—";
  const date = new Date(value);
  if (isNaN(date.getTime())) return "—";
  const isInstant =
    typeof value !== "string" || /(Z|[+-]\d{2}:?\d{2})$/.test(value);
  return format(isInstant ? labWallClock(date) : date, `${datePattern} HH:mm`);
};

/**
 * Filters an array of items by a time period relative to now.
 * period values: "24h", "72h", "7d", "30d", "all"
 */
export const filterByTimePeriod = (items, dateField, period) => {
  if (period === "all" || !period) return items;

  const now = new Date();
  let cutoff;
  switch (period) {
    case "24h":
      cutoff = new Date(now.getTime() - 24 * 60 * 60 * 1000);
      break;
    case "72h":
      cutoff = new Date(now.getTime() - 72 * 60 * 60 * 1000);
      break;
    case "7d":
      cutoff = new Date(now.getTime() - 7 * 24 * 60 * 60 * 1000);
      break;
    case "30d":
      cutoff = new Date(now.getTime() - 30 * 24 * 60 * 60 * 1000);
      break;
    default:
      return items;
  }

  return items.filter((item) => {
    const itemDate = new Date(item[dateField]);
    return itemDate >= cutoff;
  });
};
