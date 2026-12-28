package org.openelisglobal.report.adhoc;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import jakarta.persistence.EntityManagerFactory;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.springframework.beans.factory.annotation.Autowired;

public class ReportingMetadataAndGraphIntegrationTest extends BaseWebContextSensitiveTest {

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private ReportingMetadataService metadataService;
    private ReportingGraphService graphService;

    @Before
    public void setUpReportingServices() throws Exception {
        executeDataSetWithStateManagement("testdata/reporting-sample-testing.xml");
        metadataService = new ReportingMetadataServiceImpl(entityManagerFactory);
        graphService = new ReportingGraphServiceImpl(metadataService);
    }

    @Test
    public void discoversActualPersistenceEntitiesAndConstructsGraph() {
        assertFalse(metadataService.getAvailableEntities().isEmpty());
        assertTrue(metadataService.getAvailableEntities().stream()
                .anyMatch(entity -> entity.javaType().getName().startsWith("org.openelisglobal.")));

        ReportingGraph graph = graphService.getReportingGraph();
        assertFalse(graph.nodes().isEmpty());
    }
}
