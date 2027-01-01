/** The outcomes an event can have, in the order the form offers them. */
export const MAINTENANCE_OUTCOMES = [
  "COMPLETED",
  "IN_PROGRESS",
  "FAILED",
  "NEEDS_FOLLOW_UP",
];

/** Carbon Tag colour per outcome; the word is always shown beside it. */
export const OUTCOME_TAG_TYPE = {
  COMPLETED: "green",
  IN_PROGRESS: "blue",
  FAILED: "red",
  NEEDS_FOLLOW_UP: "magenta",
};

/** A complete yyyy-mm-dd date, as typed or picked. */
export const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/;

/** A Date as yyyy-mm-dd in the browser's own calendar day. */
export const toIsoDate = (date) => {
  if (!(date instanceof Date) || Number.isNaN(date.getTime())) {
    return "";
  }
  const month = String(date.getMonth() + 1).padStart(2, "0");
  const day = String(date.getDate()).padStart(2, "0");
  return `${date.getFullYear()}-${month}-${day}`;
};

/** The date part of an ISO timestamp, for "on {date}" lines. */
export const datePart = (timestamp) =>
  timestamp ? String(timestamp).slice(0, 10) : "";

/**
 * The words for a refusal: its message key in the user's language when the
 * catalogue has it, else what the server said.
 */
export const refusalText = (intl, response) => {
  const key = response?.messageKey;
  if (key && intl.messages && intl.messages[key]) {
    return intl.formatMessage({ id: key }, response.messageArgs || {});
  }
  return (
    response?.error ||
    response?.message ||
    intl.formatMessage({ id: "analyzer.maintenance.error.generic" })
  );
};
