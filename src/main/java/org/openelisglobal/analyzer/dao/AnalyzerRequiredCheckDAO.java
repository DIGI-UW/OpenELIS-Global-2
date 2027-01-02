package org.openelisglobal.analyzer.dao;

import java.util.Collection;
import java.util.List;
import org.openelisglobal.analyzer.valueholder.AnalyzerRequiredCheck;
import org.openelisglobal.common.dao.BaseDAO;

public interface AnalyzerRequiredCheckDAO extends BaseDAO<AnalyzerRequiredCheck, String> {

    /**
     * The checks of the given instruments (all instruments when empty), oldest
     * first; deactivated ones only when asked.
     */
    List<AnalyzerRequiredCheck> findChecks(Collection<String> analyzerIds, boolean includeInactive);
}
