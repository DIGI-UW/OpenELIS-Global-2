package org.openelisglobal.method.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.openelisglobal.audittrail.dao.AuditTrailService;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.exception.LIMSDuplicateRecordException;
import org.openelisglobal.common.valueholder.BaseObject;
import org.openelisglobal.localization.service.LocalizationService;
import org.openelisglobal.localization.valueholder.Localization;
import org.openelisglobal.method.valueholder.Method;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MethodCatalogServiceImpl implements MethodCatalogService {

    /** method.name is VARCHAR(20). */
    private static final int NAME_MAX_LENGTH = 20;

    @Autowired
    private MethodService methodService;

    @Autowired
    private LocalizationService localizationService;

    @Autowired
    private AuditTrailService auditTrailService;

    @Override
    @Transactional(readOnly = true)
    public List<MethodCatalogItem> getCatalog(String source, String q, boolean activeOnly) {
        Map<String, Integer> linkedTests = methodService.countLinkedTestsByMethod();
        String term = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        List<MethodCatalogItem> items = new ArrayList<>();
        for (Method method : methodService.getAll()) {
            MethodCatalogItem item = toItem(method, linkedTests);
            if ((source == null || source.isBlank() || source.equalsIgnoreCase(item.source))
                    && (!activeOnly || item.active) && (contains(item.code, term) || contains(item.name, term)
                            || contains(item.nameEnglish, term) || contains(item.nameFrench, term))) {
                items.add(item);
            }
        }
        items.sort(Comparator.comparing(item -> item.name, String.CASE_INSENSITIVE_ORDER));
        return items;
    }

    private static boolean contains(String value, String term) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(term);
    }

    @Override
    @Transactional(readOnly = true)
    public MethodCatalogItem getItem(String methodId) {
        return toItem(methodService.get(methodId), methodService.countLinkedTestsByMethod());
    }

    private MethodCatalogItem toItem(Method method, Map<String, Integer> linkedTests) {
        Localization names = method.getLocalization();
        MethodCatalogItem item = new MethodCatalogItem();
        item.id = method.getId();
        item.code = method.getCode();
        item.name = method.getLocalizedValue() == null ? method.getMethodName() : method.getLocalizedValue();
        item.nameEnglish = names == null ? method.getMethodName() : names.getLocalizedValue(Locale.ENGLISH);
        item.nameFrench = names == null ? null : names.getLocalizedValue(Locale.FRENCH);
        item.source = method.getSource();
        item.linkedTestCount = linkedTests.getOrDefault(method.getId(), 0);
        item.active = IActionConstants.YES.equals(method.getIsActive());
        return item;
    }

    @Override
    @Transactional
    public Method createUserMethod(String nameEnglish, String nameFrench, String code, boolean active,
            String sysUserId) {
        String english = requireName(nameEnglish);
        String french = nameFrench == null || nameFrench.isBlank() ? english : nameFrench.trim();
        String newCode = methodService.normalizeNewCode(code);

        Method method = new Method();
        method.setMethodName(english);
        method.setDescription(english);
        method.setCode(newCode);
        method.setIsActive(active ? IActionConstants.YES : IActionConstants.NO);
        method.setNameKey("method." + english.replaceAll(" ", "_"));
        method.setSysUserId(sysUserId);
        method.setLocalization(insertNames(english, french, sysUserId));
        methodService.insert(method);
        return method;
    }

    private static String requireName(String name) {
        if (name == null || name.isBlank() || name.trim().length() > NAME_MAX_LENGTH) {
            throw new IllegalArgumentException("nameEnglish must be 1-" + NAME_MAX_LENGTH + " characters");
        }
        return name.trim();
    }

    /** French for "fr", English for every other active locale. */
    private Localization insertNames(String english, String french, String sysUserId) {
        Localization names = new Localization();
        names.setDescription("method name");
        names.setSysUserId(sysUserId);
        for (Locale locale : names.getAllActiveLocales()) {
            String language = locale.getLanguage();
            names.setLocalizedValue(language, "fr".equals(language) ? french : english);
        }
        localizationService.insert(names);
        return names;
    }

    @Override
    @Transactional
    public void updateUserMethod(String methodId, String nameEnglish, String nameFrench, Boolean active,
            String sysUserId) {
        Method method = methodService.get(methodId);
        if (!Method.SOURCE_USER.equals(method.getSource())) {
            throw new MethodReadOnlyException(method.getSource());
        }
        if (nameEnglish != null || nameFrench != null) {
            rename(method, nameEnglish, nameFrench, sysUserId);
        }
        if (active != null) {
            methodService.setUserMethodActive(methodId, active, sysUserId);
        }
    }

    /**
     * Like Manage Methods, a rename changes what is shown and leaves method.name.
     */
    private void rename(Method method, String nameEnglish, String nameFrench, String sysUserId) {
        String english = nameEnglish == null ? null : requireName(nameEnglish);
        String french = nameFrench == null || nameFrench.isBlank() ? null : nameFrench.trim();
        if (methodService.isNameTaken(method.getId(), english, french)) {
            throw new LIMSDuplicateRecordException("A method with this name already exists");
        }
        Localization names = method.getLocalization();
        if (names == null) {
            throw new IllegalArgumentException("This method has no translated name to change");
        }
        ShownNames before = new ShownNames(method.getId(), names);
        if (english != null) {
            names.setLocalizedValue("en", english);
        }
        if (french != null) {
            names.setLocalizedValue("fr", french);
        }
        names.setSysUserId(sysUserId);
        localizationService.update(names);
        auditTrailService.saveHistory(new ShownNames(method.getId(), names), before, sysUserId,
                IActionConstants.AUDIT_TRAIL_UPDATE, "METHOD");
    }

    /**
     * What the audit trail compares for a rename. The names have a row of their
     * own, so the method itself does not change.
     */
    private static class ShownNames extends BaseObject<String> {

        private static final long serialVersionUID = 1L;

        private String id;
        private String nameEnglish;
        private String nameFrench;

        ShownNames(String id, Localization names) {
            this.id = id;
            nameEnglish = names.getLocalizedValue(Locale.ENGLISH);
            nameFrench = names.getLocalizedValue(Locale.FRENCH);
        }

        @Override
        public String getId() {
            return id;
        }

        @Override
        public void setId(String id) {
            this.id = id;
        }
    }
}
