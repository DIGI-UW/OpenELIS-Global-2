package org.openelisglobal.textmacro.valueholder;

import static org.openelisglobal.textmacro.valueholder.TextMacroCategory.JUSTIFICATION;
import static org.openelisglobal.textmacro.valueholder.TextMacroCategory.REPORTING;
import static org.openelisglobal.textmacro.valueholder.TextMacroCategory.RESULT_NOTES;
import static org.openelisglobal.textmacro.valueholder.TextMacroCategory.SAMPLE_QUALITY;
import static org.openelisglobal.textmacro.valueholder.TextMacroCategory.VALIDATION_NOTES;

import java.util.Arrays;
import java.util.List;

/**
 * A field that offers phrases. A field offers the phrases ticked for it and,
 * when it lists categories, every phrase in those categories, grouped in the
 * order listed.
 */
public enum TextMacroContext {
    MICROBIOLOGY_CLINICAL_HISTORY, MICROBIOLOGY_CASE_NOTE, MICROBIOLOGY_CULTURE_READING, MICROBIOLOGY_OVERRIDE_REASON,
    MICROBIOLOGY_AMENDMENT_REASON, PATHOLOGY_GROSS_DESCRIPTION, PATHOLOGY_MICROSCOPIC_DESCRIPTION,
    RESULT_NOTE(RESULT_NOTES, SAMPLE_QUALITY, REPORTING), RESULT_INTERPRETATION(RESULT_NOTES, REPORTING),
    VALIDATION_NOTE(VALIDATION_NOTES, RESULT_NOTES, REPORTING),
    VALIDATION_RETEST_NOTE(VALIDATION_NOTES, SAMPLE_QUALITY), VALIDATION_MODIFY_REASON(JUSTIFICATION, VALIDATION_NOTES);

    private final List<TextMacroCategory> categories;

    TextMacroContext(TextMacroCategory... categories) {
        this.categories = List.of(categories);
    }

    public List<TextMacroCategory> getCategories() {
        return categories;
    }

    /** Whether some field offers every phrase of the category. */
    public static boolean offersCategory(TextMacroCategory category) {
        return Arrays.stream(values()).anyMatch(context -> context.categories.contains(category));
    }
}
