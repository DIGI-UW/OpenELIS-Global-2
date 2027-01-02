package org.openelisglobal.analyzer.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.dictionarycategory.service.DictionaryCategoryService;
import org.openelisglobal.dictionarycategory.valueholder.DictionaryCategory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * The maintenance event types, from the EQUIPMENT_MAINTENANCE_TYPE dictionary,
 * shared by the maintenance log and the required checks.
 */
@Component
public class MaintenanceEventTypes {

    public static final String CATEGORY = "EQUIPMENT_MAINTENANCE_TYPE";

    private final DictionaryService dictionaryService;
    private final DictionaryCategoryService dictionaryCategoryService;

    @Autowired
    public MaintenanceEventTypes(DictionaryService dictionaryService,
            DictionaryCategoryService dictionaryCategoryService) {
        this.dictionaryService = dictionaryService;
        this.dictionaryCategoryService = dictionaryCategoryService;
    }

    /** Every type, active or not, in sort order. */
    public List<InstrumentKindOption> all() {
        DictionaryCategory category = dictionaryCategoryService.getDictionaryCategoryByName(CATEGORY);
        if (category == null || category.getId() == null) {
            return List.of();
        }
        List<Dictionary> entries = dictionaryService.getDictionaryEntriesByCategoryId(category.getId());
        if (entries == null) {
            return List.of();
        }
        return entries.stream()
                .sorted((left, right) -> Integer.compare(left.getSortOrder() == null ? 0 : left.getSortOrder(),
                        right.getSortOrder() == null ? 0 : right.getSortOrder()))
                .map(entry -> new InstrumentKindOption(entry.getId(), entry.getLocalAbbreviation(),
                        entry.getLocalizedName(), IActionConstants.YES.equals(entry.getIsActive())))
                .toList();
    }

    public Map<String, InstrumentKindOption> byId() {
        Map<String, InstrumentKindOption> byId = new LinkedHashMap<>();
        all().forEach(type -> byId.putIfAbsent(type.id(), type));
        return byId;
    }
}
