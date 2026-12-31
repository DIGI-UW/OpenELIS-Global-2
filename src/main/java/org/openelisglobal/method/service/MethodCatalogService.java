package org.openelisglobal.method.service;

import java.util.List;
import org.openelisglobal.analyzer.service.AnalyzerMethodCoverageService.MethodAnalyzer;
import org.openelisglobal.method.valueholder.Method;

/** The master list of methods an administrator manages (#3481). */
public interface MethodCatalogService {

    class MethodCatalogItem {
        public String id;
        public String code;
        public String name;
        public String nameEnglish;
        public String nameFrench;
        public String source;
        public int linkedTestCount;
        public boolean active;
        /** The analyzers of the model the method is for. */
        public List<MethodAnalyzer> analyzers = List.of();
    }

    /**
     * Every filter is optional; q matches part of a code or a name, and analyzerId
     * leaves the method of that analyzer's model.
     */
    List<MethodCatalogItem> getCatalog(String source, String q, boolean activeOnly, String analyzerId);

    MethodCatalogItem getItem(String methodId);

    /**
     * Adds a USER method. A blank French name takes the English one. Throws
     * IllegalArgumentException for a bad name or code and
     * LIMSDuplicateRecordException for a name already taken.
     */
    Method createUserMethod(String nameEnglish, String nameFrench, String code, boolean active, String sysUserId);

    /**
     * The method for results of an analyzer model: the one already used for it,
     * else the lab's own method with the model's name, else a new PLUGIN method.
     * Its name and code are made from the model, with a number when they are taken.
     */
    Method findOrCreateForModel(String model, String sysUserId);

    /**
     * Changes a USER method's names or status; a null leaves that one as it is. The
     * code never changes. Throws MethodReadOnlyException for the MANUAL method.
     */
    void updateUserMethod(String methodId, String nameEnglish, String nameFrench, Boolean active, String sysUserId);
}
