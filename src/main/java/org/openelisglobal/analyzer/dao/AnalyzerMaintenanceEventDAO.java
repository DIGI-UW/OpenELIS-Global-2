package org.openelisglobal.analyzer.dao;

import java.util.Collection;
import java.util.List;
import org.openelisglobal.analyzer.valueholder.AnalyzerMaintenanceEvent;
import org.openelisglobal.common.dao.BaseDAO;

public interface AnalyzerMaintenanceEventDAO extends BaseDAO<AnalyzerMaintenanceEvent, String> {

    /**
     * The events of the given instruments (all instruments when empty), newest
     * performed first; archived ones only when asked.
     */
    List<AnalyzerMaintenanceEvent> findEvents(Collection<String> analyzerIds, boolean includeArchived);
}
