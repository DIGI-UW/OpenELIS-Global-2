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

    /**
     * What each update this user made to the event changed, from the audit trail:
     * one {@code <field>old value</field>} list per update, oldest first.
     */
    List<String> changesBy(String eventId, String userId);

    /**
     * Holds the maintenance alert lock until the transaction ends, so two refreshes
     * running at once (saves of the same check, the hourly job) cannot both find no
     * open alert and open one each, nor record the same service status change
     * twice.
     */
    void lockAlerts();
}
