package org.openelisglobal.report.adhoc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.springframework.beans.factory.annotation.Autowired;

public class ReportingGraphServiceImplTest extends BaseWebContextSensitiveTest {

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private ReportingGraphServiceImpl graphService;

    @Before
    public void setUpFixture() throws Exception {
        executeDataSetWithStateManagement("testdata/reporting-sample-testing.xml");
        ReportingMetadataService metadataService = new ReportingMetadataServiceImpl(entityManagerFactory);
        graphService = new ReportingGraphServiceImpl(metadataService);
    }

    @Test
    public void constructsNodesAndRelationshipsFromPersistenceMetadata() {
        ReportingGraph graph = graphService.getReportingGraph();

        assertFalse(graph.nodes().isEmpty());
        for (ReportingGraphEdge edge : graph.edges()) {
            assertTrue("Missing source node for " + edge.sourceEntity(),
                    graph.nodes().stream().anyMatch(node -> node.entityKey().equals(edge.sourceEntity())));
            assertTrue("Missing target node for " + edge.targetEntity(),
                    graph.nodes().stream().anyMatch(node -> node.entityKey().equals(edge.targetEntity())));
        }
    }

    @Test
    public void graphLookupAndTraversalAreBounded() {
        ReportingGraph graph = graphService.getReportingGraph();
        String entityName = graph.nodes().get(0).entityKey();

        List<List<String>> paths = graph.traverse(entityName, 1);

        assertFalse(paths.isEmpty());
        assertEquals(List.of(entityName), paths.get(0));
        assertTrue(paths.stream().allMatch(path -> path.size() <= 2));
        assertTrue(graphService.getGraphForEntity(entityName).nodes().stream()
                .anyMatch(node -> node.entityKey().equals(entityName)));
    }

    @Test
    public void unknownEntityProducesEmptySubgraph() {
        ReportingGraph graph = graphService.getGraphForEntity("Unknown");

        assertTrue(graph.nodes().isEmpty());
        assertTrue(graph.edges().isEmpty());
    }
}
