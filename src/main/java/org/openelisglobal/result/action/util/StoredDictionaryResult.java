package org.openelisglobal.result.action.util;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.typeoftestresult.service.TypeOfTestResultServiceImpl;

/**
 * OGC-1234: the select-list options a results screen offers are the test's
 * active options. A result entered before its option was removed in the Test
 * Catalog editor (by hand, or by "Copy from test" replacing the configuration)
 * still holds that dictionary value; without it in the list the screen showed
 * the raw dictionary id, or nothing. The stored value is appended, by name, so
 * the result reads as entered and can be kept or changed.
 *
 * <p>
 * Each option is offered once: a test configured with the same answer twice
 * (two test_result rows naming one dictionary entry) listed it twice under one
 * key, entered or not (OGC-1239).
 */
public final class StoredDictionaryResult {

    private StoredDictionaryResult() {
    }

    public static List<IdValuePair> withStoredValue(List<IdValuePair> configured, Result result,
            DictionaryService dictionaryService) {
        if (configured == null) {
            return null;
        }
        List<IdValuePair> options = distinctById(configured);
        if (result == null || dictionaryService == null) {
            return options;
        }
        String value = result.getValue();
        if (GenericValidator.isBlankOrNull(value) || !value.trim().matches("\\d+")
                || !TypeOfTestResultServiceImpl.ResultType.isDictionaryVariant(result.getResultType())) {
            return options;
        }
        String id = value.trim();
        for (IdValuePair option : options) {
            if (id.equals(option.getId())) {
                return options;
            }
        }
        Dictionary dictionary = dictionaryService.getDataForId(id);
        if (dictionary == null) {
            return options;
        }
        String displayValue = dictionary.getLocalizedName();
        if (displayValue == null || "unknown".equals(displayValue)) {
            displayValue = GenericValidator.isBlankOrNull(dictionary.getLocalAbbreviation()) ? dictionary.getDictEntry()
                    : dictionary.getLocalAbbreviation();
        }
        options.add(new IdValuePair(id, displayValue));
        return options;
    }

    private static List<IdValuePair> distinctById(List<IdValuePair> options) {
        Set<String> seen = new HashSet<>();
        List<IdValuePair> distinct = new ArrayList<>();
        for (IdValuePair option : options) {
            if (seen.add(option.getId())) {
                distinct.add(option);
            }
        }
        return distinct;
    }
}
