package org.openelisglobal.method.service;

import java.util.List;
import java.util.Map;
import org.openelisglobal.common.service.BaseObjectService;
import org.openelisglobal.method.valueholder.Method;

public interface MethodService extends BaseObjectService<Method, String> {
    List<Method> getMethods(String filter);

    List<Method> getAllInActiveMethods();

    Map<String, String> getMethodUnitIdToNameMap();

    void refreshNames();

    List<Method> getAllActiveMethods();

    /**
     * Nullable lookup by id — returns null instead of throwing
     * ObjectNotFoundException when the method does not exist. Use on read paths
     * that must tolerate a dangling reference (e.g. an orphaned test_method link).
     */
    Method findById(String id);

    /** What a new method's code must look like. Older codes may not match it. */
    String CODE_PATTERN = "^[A-Z0-9-]{2,16}$";

    /** The built-in manual method, or null when the database has none. */
    Method getManualMethod();

    /**
     * The method of an analyzer model, by {@link Method#pluginIdOf}, or null when
     * the model has none.
     */
    Method getByPluginId(String pluginId);

    /**
     * Gives a USER method the model it is used for, so that it stays the model's
     * method whatever it is renamed to.
     */
    Method useForModel(String methodId, String pluginId, String sysUserId);

    /** Turns the method made for an analyzer model on or off. */
    Method setPluginMethodActive(String methodId, boolean active, String sysUserId);

    /**
     * The code trimmed and in upper case. Throws IllegalArgumentException unless it
     * then fits CODE_PATTERN.
     */
    String normalizeNewCode(String code);

    /**
     * Whether a method other than methodId (null for a new one) already has or
     * shows the English name, or shows the French one. Names are compared trimmed
     * and case-insensitively; a null name is not checked.
     */
    boolean isNameTaken(String methodId, String nameEnglish, String nameFrench);

    /** How many tests, ranges, results and cultures refer to a method. */
    int countUsage(String methodId);

    /** The number of tests each method is linked to, by method id. */
    Map<String, Integer> countLinkedTestsByMethod();

    /**
     * Turns a USER method on or off. Throws MethodReadOnlyException for the MANUAL
     * method.
     */
    Method setUserMethodActive(String methodId, boolean active, String sysUserId);

    /**
     * Deletes a USER method's row. {@link #delete} only turns a method off. Throws
     * MethodReadOnlyException for the MANUAL method and MethodInUseException when
     * anything refers to it. The names saved with the method are deleted too.
     */
    void deleteUserMethod(String methodId, String sysUserId);
}
