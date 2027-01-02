/**
 * OGC-1200 FR-I1: a test's QC placement rules, the preview of what they come
 * to, and the checks the server applies. The layout mirrors the server's
 * planner: blanks at the start, controls at the start, then the samples, a
 * duplicate after every Nth sample, a repeating blank or control after every
 * Nth sample but the last, and the controls at the end.
 */

export const EMPTY_PLACEMENT = {
  blanksAtStart: 0,
  blankEvery: null,
  controlsAtStart: [],
  controlsAtEnd: [],
  controlEvery: null,
  controlEveryLevel: null,
  duplicateEvery: null,
  duplicatePick: "EVERY_NTH",
};

export const PREVIEW_BATCH_SIZE = 40;
export const MAX_BLANKS_AT_START = 20;
export const MAX_INTERVAL = 999;

const positive = (value) => Number.isInteger(value) && value > 0;

const repeatsControl = (rules) =>
  positive(rules.controlEvery) && !!rules.controlEveryLevel;

/** The rules as the server keeps them, from what the form holds. */
export const placementFrom = (stored) => ({
  ...EMPTY_PLACEMENT,
  ...(stored || {}),
  controlsAtStart: stored?.controlsAtStart || [],
  controlsAtEnd: stored?.controlsAtEnd || [],
  duplicatePick: stored?.duplicatePick || "EVERY_NTH",
});

export const isEmptyPlacement = (rules) =>
  !(rules.blanksAtStart > 0) &&
  !positive(rules.blankEvery) &&
  rules.controlsAtStart.length === 0 &&
  rules.controlsAtEnd.length === 0 &&
  !repeatsControl(rules) &&
  !positive(rules.duplicateEvery);

/** How many blanks, controls and duplicates a batch of the given size gets. */
export const placementPreview = (rules, samples) => {
  if (isEmptyPlacement(rules) || samples < 1) {
    return { blanks: 0, controls: 0, duplicates: 0, positions: 0 };
  }
  let blanks = rules.blanksAtStart;
  let controls = rules.controlsAtStart.length + rules.controlsAtEnd.length;
  let duplicates = 0;
  for (let i = 1; i <= samples; i++) {
    if (positive(rules.duplicateEvery) && i % rules.duplicateEvery === 0) {
      duplicates++;
    }
    if (
      i < samples &&
      positive(rules.blankEvery) &&
      i % rules.blankEvery === 0
    ) {
      blanks++;
    }
    if (i < samples && repeatsControl(rules) && i % rules.controlEvery === 0) {
      controls++;
    }
  }
  return {
    blanks,
    controls,
    duplicates,
    positions: samples + blanks + controls + duplicates,
  };
};

const isInterval = (value) =>
  value === null ||
  value === undefined ||
  (Number.isInteger(value) && value >= 1 && value <= MAX_INTERVAL);

/** The message key of what keeps the rules from saving, or null. */
export const placementProblem = (rules) => {
  if (
    !Number.isInteger(rules.blanksAtStart) ||
    rules.blanksAtStart < 0 ||
    rules.blanksAtStart > MAX_BLANKS_AT_START
  ) {
    return "error.testCatalog.qc.placement.blanksAtStart";
  }
  if (
    !isInterval(rules.blankEvery) ||
    !isInterval(rules.controlEvery) ||
    !isInterval(rules.duplicateEvery)
  ) {
    return "error.testCatalog.qc.placement.every";
  }
  const hasInterval =
    rules.controlEvery !== null && rules.controlEvery !== undefined;
  if (hasInterval !== !!rules.controlEveryLevel) {
    return "error.testCatalog.qc.placement.repeatingControl";
  }
  return null;
};
