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
        method.setCode(normalizeNewCode(method.getCode()));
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
