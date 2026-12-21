export const TEXT_MACRO_CONTEXTS = Object.freeze([
  "MICROBIOLOGY_CLINICAL_HISTORY",
  "MICROBIOLOGY_CASE_NOTE",
  "MICROBIOLOGY_CULTURE_READING",
  "MICROBIOLOGY_OVERRIDE_REASON",
  "MICROBIOLOGY_AMENDMENT_REASON",
  "PATHOLOGY_GROSS_DESCRIPTION",
  "PATHOLOGY_MICROSCOPIC_DESCRIPTION",
  "RESULT_NOTE",
  "RESULT_INTERPRETATION",
  "VALIDATION_NOTE",
  "VALIDATION_RETEST_NOTE",
  "VALIDATION_MODIFY_REASON",
]);

export const TEXT_MACRO_CATEGORIES = Object.freeze([
  "CLINICAL",
  "GRAM_STAIN",
  "COLONY",
  "CULTURE",
  "ORGANISMS",
  "AST",
  "REPORTING",
  "TIMELINE",
  "RESULT_NOTES",
  "VALIDATION_NOTES",
  "SAMPLE_QUALITY",
  "JUSTIFICATION",
]);

/**
 * The categories each field offers in full, as the server's TextMacroContext
 * lists them. Fields not named here offer only the phrases ticked for them.
 */
export const TEXT_MACRO_CONTEXT_CATEGORIES = Object.freeze({
  RESULT_NOTE: ["RESULT_NOTES", "SAMPLE_QUALITY", "REPORTING"],
  RESULT_INTERPRETATION: ["RESULT_NOTES", "REPORTING"],
  VALIDATION_NOTE: ["VALIDATION_NOTES", "RESULT_NOTES", "REPORTING"],
  VALIDATION_RETEST_NOTE: ["VALIDATION_NOTES", "SAMPLE_QUALITY"],
  VALIDATION_MODIFY_REASON: ["JUSTIFICATION", "VALIDATION_NOTES"],
});

export const contextsOfferingCategory = (category) =>
  TEXT_MACRO_CONTEXTS.filter((context) =>
    (TEXT_MACRO_CONTEXT_CATEGORIES[context] || []).includes(category),
  );

export const createEmptyTextMacro = () => ({
  code: "",
  expansionText: "",
  category: "",
  contexts: [],
  active: true,
});
