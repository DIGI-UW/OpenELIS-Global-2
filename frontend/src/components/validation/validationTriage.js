import { releaseScope } from "./validationSearch";
/**
 * OGC-1027 (Validation v4 slice V1) — pure triage rules for the validation
 * queue: which "Check before release" chips a row carries, which lane it sits
 * in, and how the filter chips narrow the queue.
 *
 * No React, no I/O: the backend row is the only input, so the rules are
 * unit-tested directly and the component just renders the outcome.
 *
 * The lane is the server's verdict (OGC-1226 FR-5, FR-6): the backend evaluates
 * the one clearance rule on the rows it serves and marks each row `clear`; this
 * module reads that mark and never derives a lane of its own. Chips are still
 * derived here from the row's signals, and a blank chip cell is never read as
 * "QC passed" (FR-A2).
 */

export const QC_PASS = "PASS";
export const QC_FAIL = "FAIL";

export const LANE_CLEAR = "clear";
export const LANE_NEEDS_REVIEW = "needsReview";

/** Filter chip keys, in display order. */
export const FILTERS = [
  "all",
  "needsReview",
  "nce",
  "qcFail",
  "modified",
  "ackPending",
  "critical",
  "abnormal",
];

/** "Check before release" chips, in display order. */
export const SIGNAL_KEYS = [
  "critical",
  "nce",
  "qcFail",
  "modified",
  "ackPending",
  "nonconforming",
  "rangeNotApplied",
];

const isTrue = (value) => value === true;

/** The range reason of a result whose order has no patient (OGC-1239). */
const NO_PATIENT_RANGE_REASON = "result.rangeNotApplied.noPatient";

const hasText = (value) => typeof value === "string" && value.trim().length > 0;

/**
 * A multi-select answer comes as a JSON object of comma-separated choices per
 * group; the server sends "{}" for a row with nothing chosen.
 */
const hasSelection = (value) => {
  if (!hasText(value)) {
    return false;
  }
  try {
    const parsed = JSON.parse(value);
    return parsed !== null && typeof parsed === "object"
      ? Object.values(parsed).some((group) => hasText(String(group ?? "")))
      : hasText(String(parsed));
  } catch {
    return true;
  }
};

/**
 * The signals a row carries. In range and abnormal judge the row's value, so a
 * row with no value yet (a test referred out, waiting for the reference
 * laboratory) is neither: the server reports such a value as not normal, which
 * read as "Abnormal" on a result nobody had entered (OGC-1750).
 */
export function deriveSignals(row) {
  const source = row || {};
  const rangeNotApplied = hasText(source.rangeNotAppliedReason);
  const rangeKnown = !rangeNotApplied && hasText(source.normalRange);
  const answered =
    hasText(source.result) || hasSelection(source.multiSelectResultValues);
  const qcStatus =
    source.qcStatus === QC_PASS
      ? QC_PASS
      : source.qcStatus === QC_FAIL
        ? QC_FAIL
        : null;
  return {
    nce: isTrue(source.nceOpen),
    qcFail: qcStatus === QC_FAIL,
    modified: isTrue(source.modified),
    ackPending: isTrue(source.ackPending),
    nonconforming: isTrue(source.nonconforming),
    critical: isTrue(source.critical),
    rangeNotApplied,
    rangeKnown,
    inRange: rangeKnown && answered && source.normal === true,
    abnormal: rangeKnown && answered && source.normal === false,
  };
}

export function activeSignalChips(signals) {
  return SIGNAL_KEYS.filter((key) => signals[key] === true);
}

/** The lane the server put the row in; anything but an explicit clear is Needs-review. */
export function laneOf(row) {
  return row && row.clear === true ? LANE_CLEAR : LANE_NEEDS_REVIEW;
}

export function matchesFilter(signals, lane, filter) {
  switch (filter) {
    case "needsReview":
      return lane === LANE_NEEDS_REVIEW;
    case "nce":
      return signals.nce;
    case "qcFail":
      return signals.qcFail;
    case "modified":
      return signals.modified;
    case "ackPending":
      return signals.ackPending;
    case "critical":
      return signals.critical;
    case "abnormal":
      return signals.abnormal;
    case "all":
    default:
      return true;
  }
}

/** Annotates every row of the whole queue with its signals, lane and chips. */
export function triageRows(rows) {
  return (rows || []).map((row) => {
    const signals = deriveSignals(row);
    const lane = laneOf(row);
    return { row, signals, lane, chips: activeSignalChips(signals) };
  });
}

/** The signals carried most often across the given rows, most frequent first. */
function dominantSignals(items) {
  const counts = new Map();
  for (const item of items) {
    const carried = [...item.chips];
    if (item.signals.abnormal && !item.signals.critical) {
      carried.push("abnormal");
    }
    for (const key of carried) {
      counts.set(key, (counts.get(key) || 0) + 1);
    }
  }
  return [...counts.entries()]
    .sort((a, b) => b[1] - a[1])
    .slice(0, 3)
    .map(([key]) => key);
}

/**
 * OGC-1226 (FR-13 to FR-15) — why "Release all clear" cannot be used right now,
 * as every reason that applies with its count, in display order. Empty when the
 * button is usable. A row whose test has no reference value in the catalogue is
 * reported as such rather than as a risk, because the fix for it lives in the
 * Test Catalogue, not in the queue; a row whose range was not applied because
 * the patient's sex or age is missing is reported apart, since its fix is the
 * patient record; so is one not evaluated because its order has no patient
 * (OGC-1239), which has no patient record to fix.
 */
export function bulkUnavailableReasons(triaged, { bulkAllowed = true } = {}) {
  const reasons = [];
  if (!bulkAllowed) {
    reasons.push({ key: "bulkDisabled" });
  }
  const items = triaged || [];
  if (items.length === 0) {
    reasons.push({ key: "queueEmpty" });
    return reasons;
  }
  if (items.some((item) => item.lane === LANE_CLEAR)) {
    return reasons;
  }
  const withReference = items.filter((item) => item.signals.rangeKnown);
  const notEvaluated = items.filter((item) => item.signals.rangeNotApplied);
  const noPatient = notEvaluated.filter(
    (item) => item.row?.rangeNotAppliedReason === NO_PATIENT_RANGE_REASON,
  );
  const rangeNotApplied = notEvaluated.filter(
    (item) => item.row?.rangeNotAppliedReason !== NO_PATIENT_RANGE_REASON,
  );
  const noReference = items.filter(
    (item) => !item.signals.rangeKnown && !item.signals.rangeNotApplied,
  );
  if (withReference.length > 0) {
    reasons.push({
      key: "signals",
      count: withReference.length,
      dominant: dominantSignals(withReference),
    });
  }
  if (rangeNotApplied.length > 0) {
    reasons.push({ key: "rangeNotApplied", count: rangeNotApplied.length });
  }
  if (noPatient.length > 0) {
    reasons.push({ key: "noPatient", count: noPatient.length });
  }
  if (noReference.length > 0) {
    reasons.push({ key: "noReference", count: noReference.length });
  }
  return reasons;
}

/** Live counts per filter, always over the whole queue (FR-A3). */
export function countByFilter(triaged) {
  const counts = Object.fromEntries(FILTERS.map((filter) => [filter, 0]));
  for (const item of triaged) {
    for (const filter of FILTERS) {
      if (matchesFilter(item.signals, item.lane, filter)) {
        counts[filter] += 1;
      }
    }
  }
  return counts;
}

export function filterTriaged(triaged, filter) {
  return triaged.filter((item) =>
    matchesFilter(item.signals, item.lane, filter),
  );
}

/**
 * OGC-1364 v2: where a row stands in its sequential review. A row without the
 * policy needs one review.
 */
export function reviewStateOf(row) {
  const levels = Math.max(Number(row?.reviewLevels) || 1, 1);
  const level = Math.min(Math.max(Number(row?.reviewLevel) || 1, 1), levels);
  return {
    levels,
    level,
    finalLevel: level >= levels,
    roleName: row?.reviewRoleName || "",
    blockedReason: row?.reviewBlockedReason || null,
    signOffs: row?.signOffs || [],
    superseded: row?.supersededSignOffs || [],
  };
}

/**
 * OGC-1029 (FR-B2) — the rows "Release all clear" may touch: the Clear lane
 * only, at their last review level and signable by this user (OGC-1364 v2).
 */
export function clearRows(triaged) {
  return (triaged || [])
    .filter((item) => {
      const review = reviewStateOf(item.row);
      return (
        item.lane === LANE_CLEAR &&
        !item.row.selfValidationBlocked &&
        review.finalLevel &&
        !review.blockedReason
      );
    })
    .map((item) => item.row);
}

/**
 * OGC-1364 v2: a row whose next level someone else must sign. Only rows the
 * server marked for sequential sign-off (the policy is on) can wait for others.
 */
export function waitingForOthers(row) {
  if (!row || row.sequentialSignOff !== true) {
    return false;
  }
  return Boolean(row.reviewBlockedReason) || row.selfValidationBlocked === true;
}

/** The queue scoped to what this person can sign, unless the rest is asked for. */
export function scopeToSignable(triaged, showWaiting) {
  const items = triaged || [];
  return showWaiting
    ? items
    : items.filter((item) => !waitingForOthers(item.row));
}

/**
 * OGC-1364 v2: the rows "Sign level k for all clear" may touch: the Clear lane
 * at a level before their last, signable by this person.
 */
export function earlierLevelClearRows(triaged) {
  return (triaged || [])
    .filter((item) => {
      const review = reviewStateOf(item.row);
      return (
        item.lane === LANE_CLEAR &&
        item.row.sequentialSignOff === true &&
        !review.finalLevel &&
        !waitingForOthers(item.row)
      );
    })
    .map((item) => item.row);
}

/** The level a bulk signature signs when every row is at the same one, else null. */
export function nextLevelOf(rows) {
  const levels = new Set((rows || []).map((row) => reviewStateOf(row).level));
  return levels.size === 1 ? [...levels][0] : null;
}

/** The message after "Sign level k for all clear": signed, partly, or nothing. */
const SIGN_CLEAR_ERRORS = {
  bulkReleaseDisabled: "label.validation.bulk.error.signDisabled",
  sequentialSignOffOff: "label.validation.bulk.error.sequentialSignOffOff",
  signatureMismatch: "label.validation.review.error.signatureMismatch",
  signatureUnknown: "label.validation.review.error.signatureUnknown",
  noRows: "label.validation.bulk.error.nothingSigned",
};

export function signClearMessages(response) {
  if (!response || response.error || !Array.isArray(response.signed)) {
    return {
      id:
        SIGN_CLEAR_ERRORS[response?.error] ||
        "label.validation.bulk.error.signGeneric",
      values: {},
    };
  }
  const signed = response.signed.length;
  const skippedRows = Array.isArray(response.skipped) ? response.skipped : [];
  const skipped = skippedRows.length;
  if (signed === 0) {
    const allStale =
      skipped > 0 && skippedRows.every((row) => row && row.reason === "stale");
    return {
      id: allStale
        ? "label.validation.bulk.error.stale"
        : "label.validation.bulk.error.nothingSigned",
      values: {},
    };
  }
  if (skipped > 0) {
    return {
      id: "label.validation.bulk.signedPartial",
      values: { signed, skipped },
    };
  }
  return { id: "label.validation.bulk.signed", values: { count: signed } };
}

/**
 * OGC-1029 / OGC-1418 — the bulk request: the page's whole search (so the
 * server reloads the same queue and re-derives the lane itself) plus the
 * candidate rows with the validator's note. `params` is the page's query
 * string; an old ?type= address is read as the search it stands for.
 */
export function bulkReleaseRequest(results, params, rows) {
  const scope = releaseScope(params);
  const single =
    Boolean(scope.labNumberFrom) && scope.labNumberFrom === scope.labNumberTo;
  return {
    ...scope,
    accessionNumber: single
      ? (results && results.accessionNumber) || scope.labNumberFrom
      : "",
    testDate: "",
    doRange: !single,
    rows: (rows || []).map((row) => ({
      analysisId: row.analysisId,
      accessionNumber: row.accessionNumber,
      note: row.note || "",
      noteVisibility: row.noteVisibility || "",
      noteContext: row.noteContext || "VALIDATION",
    })),
  };
}

/**
 * OGC-1608 — the messages a successful bulk release shows: what was released
 * (and skipped), and the tests that were only validated in part because another
 * of their components is still to be resulted or validated.
 */
export function bulkSuccessMessages(response) {
  const released = response?.released?.length || 0;
  const skipped = response?.skipped?.length || 0;
  const accepted = response?.accepted?.length || 0;
  const messages = [];
  if (skipped > 0) {
    messages.push({
      id: "label.validation.bulk.partial",
      values: { released, skipped },
    });
  } else if (released > 0) {
    messages.push({
      id: "label.validation.bulk.success",
      values: { count: released },
    });
  }
  if (accepted > 0) {
    messages.push({
      id: "label.validation.bulk.accepted",
      values: { count: accepted },
    });
  }
  return messages;
}

export function lockedCaseMessageKey(response) {
  // i18n-keys: label.validation.review.error.*
  return response?.error === "MICROBIOLOGY_CASE_LOCKED" &&
    ["FINAL_CASE_LOCKED", "TERMINAL_CASE_LOCKED"].includes(response.message)
    ? `label.validation.review.error.${response.message}`
    : null;
}

/** i18n key describing why a bulk release did nothing (or failed). */
export function bulkOutcomeKey(response) {
  const code = response && response.error;
  const locked = lockedCaseMessageKey(response);
  if (locked) {
    return locked;
  }
  if (code === "bulkReleaseDisabled" || code === "qcAcknowledgmentRequired") {
    return `label.validation.bulk.error.${code}`;
  }
  if (
    !code &&
    response &&
    Array.isArray(response.released) &&
    response.released.length === 0
  ) {
    const skipped = Array.isArray(response.skipped) ? response.skipped : [];
    if (skipped.length > 0 && skipped.every((s) => s && s.reason === "stale")) {
      return "label.validation.bulk.error.stale";
    }
    return "label.validation.bulk.error.nothingReleased";
  }
  return "label.validation.bulk.error.generic";
}
