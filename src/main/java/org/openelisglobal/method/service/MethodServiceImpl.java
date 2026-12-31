package org.openelisglobal.method.service;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.exception.LIMSDuplicateRecordException;
import org.openelisglobal.common.service.AuditableBaseObjectServiceImpl;
import org.openelisglobal.localization.service.LocalizationService;
import org.openelisglobal.localization.valueholder.Localization;
import org.openelisglobal.method.dao.MethodDAO;
import org.openelisglobal.method.valueholder.Method;
import org.openelisglobal.testmethod.valueholder.TestMethod;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.DependsOn;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@DependsOn({ "springContext" })
public class MethodServiceImpl extends AuditableBaseObjectServiceImpl<Method, String> implements MethodService {
    @Autowired
    protected MethodDAO baseObjectDAO;

    @Autowired
    private LocalizationService localizationService;

    private Map<String, String> methodUnitIdToNameMap;

    MethodServiceImpl() {
        super(Method.class);
        this.auditTrailLog = true;
    }

    @Override
    protected MethodDAO getBaseObjectDAO() {
        return baseObjectDAO;
    }

    @Override
    @Transactional(readOnly = true)
    public Method findById(String id) {
        return getBaseObjectDAO().get(id).orElse(null);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Method> getMethods(String filter) {
        return getBaseObjectDAO().getMethods(filter);
    }

    @Override
    public void delete(Method method) {
        Method oldMethod = get(method.getId());
        oldMethod.setIsActive(IActionConstants.NO);
        oldMethod.setSysUserId(method.getSysUserId());
        updateDelete(oldMethod);
    }

    @Override
    @Transactional
    public String insert(Method method) {
        method.setCode(normalizeNewCode(method.getCode()));
        // A renamed method keeps its old method.name, so the shown names count too.
        if (getBaseObjectDAO().duplicateMethodExists(method)
                || isNameTaken(null, method.getMethodName(), shownName(method, Locale.FRENCH))) {
            throw new LIMSDuplicateRecordException("Duplicate record exists for " + method.getMethodName());
        }
        return super.insert(method);
    }

    @Override
    public Method save(Method method) {
        if (getBaseObjectDAO().duplicateMethodExists(method)) {
            throw new LIMSDuplicateRecordException("Duplicate record exists for " + method.getMethodName());
        }
        return super.save(method);
    }

    @Override
    public Method update(Method method) {
        if (getBaseObjectDAO().duplicateMethodExists(method)) {
            throw new LIMSDuplicateRecordException("Duplicate record exists for " + method.getMethodName());
        }
        return super.update(method);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Method> getAllInActiveMethods() {
        return getBaseObjectDAO().getAllInActiveMethods();
    }

    @Override
    public void refreshNames() {
        methodNamesChanged();
    }

    public void methodNamesChanged() {
        createMethodToNameMap();
    }

    @Override
    @Transactional(readOnly = true)
    public List<Method> getAllActiveMethods() {
        return getBaseObjectDAO().getAllActiveMethods();
    }

    private synchronized void createMethodToNameMap() {
        methodUnitIdToNameMap = new HashMap<>();

        List<Method> methods = baseObjectDAO.getAll();

        for (Method method : methods) {
            methodUnitIdToNameMap.put(method.getId(), buildMethodName(method).replace("\n", " "));
        }
    }

    public Map<String, String> getMethodUnitIdToNameMap() {
        return methodUnitIdToNameMap;
    }

    private String buildMethodName(Method method) {
        return method.getLocalization().getLocalizedValue();
    }

    @Override
    public String normalizeNewCode(String code) {
        String normalized = code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
        if (!normalized.matches(CODE_PATTERN)) {
            throw new IllegalArgumentException("Code must be 2-16 letters, digits or hyphens");
        }
        return normalized;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isNameTaken(String methodId, String nameEnglish, String nameFrench) {
        return getAll().stream().filter(other -> !other.getId().equals(methodId))
                .anyMatch(other -> sameName(other.getMethodName(), nameEnglish)
                        || sameName(shownName(other, Locale.ENGLISH), nameEnglish)
                        || sameName(shownName(other, Locale.FRENCH), nameFrench));
    }

    private static String shownName(Method method, Locale locale) {
        return method.getLocalization() == null ? null : method.getLocalization().getLocalizedValue(locale);
    }

    private static boolean sameName(String existing, String candidate) {
        return existing != null && candidate != null && existing.trim().equalsIgnoreCase(candidate.trim());
    }

    @Override
    @Transactional(readOnly = true)
    public Method getManualMethod() {
        return getBaseObjectDAO().getManualMethod();
    }

    @Override
    @Transactional(readOnly = true)
    public int countUsage(String methodId) {
        return getBaseObjectDAO().countUsage(methodId);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Integer> countLinkedTestsByMethod() {
        return getBaseObjectDAO().countLinkedTestsByMethod();
    }

    @Override
    @Transactional(readOnly = true)
    public Method getByPluginId(String pluginId) {
        return pluginId == null ? null : getBaseObjectDAO().getByPluginId(pluginId);
    }

    @Override
    @Transactional
    public Method useForModel(String methodId, String pluginId, String sysUserId) {
        return change(getUserMethod(methodId), sysUserId, method -> method.setPluginId(pluginId));
    }

    @Override
    @Transactional
    public Method setPluginMethodActive(String methodId, boolean active, String sysUserId) {
        Method method = get(methodId);
        if (!Method.SOURCE_PLUGIN.equals(method.getSource())) {
            throw new IllegalArgumentException("Method " + methodId + " was not made for an analyzer model");
        }
        return setActive(method, active, sysUserId);
    }

    private Method getUserMethod(String methodId) {
        Method method = get(methodId);
        if (!Method.SOURCE_USER.equals(method.getSource())) {
            throw new MethodReadOnlyException(method.getSource());
        }
        return method;
    }

    @Override
    @Transactional
    public Method setUserMethodActive(String methodId, boolean active, String sysUserId) {
        return setActive(getUserMethod(methodId), active, sysUserId);
    }

    private Method setActive(Method method, boolean active, String sysUserId) {
        String isActive = active ? IActionConstants.YES : IActionConstants.NO;
        if (isActive.equals(method.getIsActive())) {
            return method;
        }
        return change(method, sysUserId, changed -> changed.setIsActive(isActive));
    }

    /** Saves a change and audits it against the method as it was before. */
    private Method change(Method method, String sysUserId, Consumer<Method> change) {
        Method stored;
        try {
            stored = (Method) method.clone();
        } catch (CloneNotSupportedException e) {
            throw new IllegalStateException(e);
        }
        change.accept(method);
        method.setSysUserId(sysUserId);
        return updateAgainst(method, stored);
    }

    /**
     * The description of a name saved for one method. The seeded methods' names
     * have another one: they were looked up by text, so a test may share them, and
     * deleting a test's name deletes the test.
     */
    private static final String OWN_NAME = "method name";

    @Override
    @Transactional
    public void deleteUserMethod(String methodId, String sysUserId) {
        Method method = getUserMethod(methodId);
        int usageCount = countUsage(methodId);
        if (usageCount > 0) {
            throw new MethodInUseException(usageCount);
        }
        for (TestMethod link : getBaseObjectDAO().getRemovedTestLinks(methodId)) {
            auditTrailService.saveHistory(null, link, sysUserId, IActionConstants.AUDIT_TRAIL_DELETE, "TEST_METHOD");
        }
        getBaseObjectDAO().deleteRemovedTestLinks(methodId);
        method.setSysUserId(sysUserId);
        super.delete(method);
        Localization names = method.getLocalization();
        if (names != null && OWN_NAME.equals(names.getDescription())) {
            names.setSysUserId(sysUserId);
            localizationService.delete(names);
        }
    }
}
