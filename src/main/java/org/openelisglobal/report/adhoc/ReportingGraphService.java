package org.openelisglobal.report.adhoc;

import java.util.List;

public interface ReportingGraphService {

    ReportingGraph getReportingGraph();

    ReportingGraph getGraphForEntity(String entityName);

    List<ReportingRelationshipMetadata> getConnectedEntities(String entityName);

    List<ReportingRelationshipMetadata> findRelationships(String sourceEntity, String targetEntity);

    void refresh();
}
