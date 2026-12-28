package org.openelisglobal.report.adhoc;

import java.util.List;
import java.util.Optional;

public interface ReportingMetadataService {

    List<ReportingEntityMetadata> getAvailableEntities();

    Optional<ReportingEntityMetadata> getEntity(String entityName);

    List<ReportingFieldMetadata> getFields(String entityName);

    List<ReportingRelationshipMetadata> getRelationships(String entityName);

    void refresh();
}
