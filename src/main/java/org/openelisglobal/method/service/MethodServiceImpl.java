package org.openelisglobal.method.service;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.exception.LIMSDuplicateRecordException;
import org.openelisglobal.common.service.AuditableBaseObjectServiceImpl;
import org.openelisglobal.method.dao.MethodDAO;
import org.openelisglobal.method.valueholder.Method;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.DependsOn;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@DependsOn({ "springContext" })
public class MethodServiceImpl extends AuditableBaseObjectServiceImpl<Method, String> implements MethodService {
    @Autowired
    protected MethodDAO baseObjectDAO;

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
    public String insert(Method method) {
        // The screen that adds a method by name only sends no code, and every method
        // needs one.
        if (method.getCode() == null || method.getCode().isBlank()) {
            method.setCode(generateCode(method.getMethodName()));
        } else {
            validateNewCode(method.getCode());
        }
        if (getBaseObjectDAO().duplicateMethodExists(method)) {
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

    private static final int CODE_MAX_LENGTH = 16;

    /**
     * A code built from the name by the rule the 072-method-code-backfill changeset
     * used: upper case, one hyphen for each run of other characters, 16 characters
     * at most, and a number when the code is taken.
     */
    private String generateCode(String methodName) {
        String base = methodName.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", "-").replaceAll("^-", "");
        base = base.substring(0, Math.min(base.length(), CODE_MAX_LENGTH)).replaceAll("-$", "");
        if (base.length() < 2) {
            base = "METHOD";
        }
        String code = base;
        for (int n = 2; getBaseObjectDAO().codeExists(code); n++) {
            String suffix = "-" + n;
            code = base.substring(0, Math.min(base.length(), CODE_MAX_LENGTH - suffix.length())) + suffix;
        }
        return code;
    }

    @Override
    public void validateNewCode(String code) {
        if (code == null || !code.matches(CODE_PATTERN)) {
            throw new IllegalArgumentException("Code must be 2-16 uppercase letters, digits or hyphens");
        }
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
        Method method = getUserMethod(methodId);
        String isActive = active ? IActionConstants.YES : IActionConstants.NO;
        if (isActive.equals(method.getIsActive())) {
            return method;
        }
        Method stored;
        try {
            stored = (Method) method.clone();
        } catch (CloneNotSupportedException e) {
            throw new IllegalStateException(e);
        }
        method.setIsActive(isActive);
        method.setSysUserId(sysUserId);
        return updateAgainst(method, stored);
    }

    @Override
    @Transactional
    public void deleteUserMethod(String methodId, String sysUserId) {
        Method method = getUserMethod(methodId);
        int usageCount = countUsage(methodId);
        if (usageCount > 0) {
            throw new MethodInUseException(usageCount);
        }
        getBaseObjectDAO().deleteRemovedTestLinks(methodId);
        method.setSysUserId(sysUserId);
        super.delete(method);
    }
}
