package org.openelisglobal.report.adhoc;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public class ReportingGraphServiceImpl implements ReportingGraphService {

    private final ReportingMetadataService metadataService;
    private volatile ReportingGraph graph;

    public ReportingGraphServiceImpl(ReportingMetadataService metadataService) {
        this.metadataService = metadataService;
    }

    @Override
    public ReportingGraph getReportingGraph() {
        ensureInitialized();
        return graph;
    }

    @Override
    public ReportingGraph getGraphForEntity(String entityName) {
        ReportingGraph fullGraph = getReportingGraph();
        if (entityName == null) {
            return fullGraph;
        }
        String resolvedName = resolveEntityName(entityName, fullGraph);
        if (resolvedName == null) {
            return new ReportingGraph(List.of(), List.of());
        }
        Set<String> connectedEntityNames = new LinkedHashSet<>(Set.of(resolvedName));
        List<ReportingGraphEdge> incidentEdges = new ArrayList<>();
        for (ReportingGraphEdge edge : fullGraph.edges()) {
            if (resolvedName.equals(edge.sourceEntity()) || resolvedName.equals(edge.targetEntity())) {
                incidentEdges.add(edge);
                connectedEntityNames.add(edge.sourceEntity());
                connectedEntityNames.add(edge.targetEntity());
            }
        }
        List<ReportingGraphNode> nodes = fullGraph.nodes().stream()
                .filter(node -> connectedEntityNames.contains(node.entityKey())).toList();
        return new ReportingGraph(nodes, List.copyOf(incidentEdges));
    }

    @Override
    public List<ReportingRelationshipMetadata> getConnectedEntities(String entityName) {
        if (entityName == null) {
            return List.of();
        }
        ReportingGraph graph = getReportingGraph();
        String resolvedName = resolveEntityName(entityName, graph);
        if (resolvedName == null) {
            return List.of();
        }
        List<ReportingRelationshipMetadata> relationships = new ArrayList<>();
        for (ReportingGraphEdge edge : graph.edges()) {
            if (resolvedName.equals(edge.sourceEntity()) || resolvedName.equals(edge.targetEntity())) {
                relationships.add(toRelationship(edge));
            }
        }
        return List.copyOf(relationships);
    }

    @Override
    public List<ReportingRelationshipMetadata> findRelationships(String sourceEntity, String targetEntity) {
        if (sourceEntity == null || targetEntity == null) {
            return List.of();
        }
        ReportingGraph graph = getReportingGraph();
        String resolvedSource = resolveEntityName(sourceEntity, graph);
        String resolvedTarget = resolveEntityName(targetEntity, graph);
        if (resolvedSource == null || resolvedTarget == null) {
            return List.of();
        }
        List<ReportingRelationshipMetadata> relationships = new ArrayList<>();
        for (ReportingGraphEdge edge : graph.edges()) {
            if ((resolvedSource.equals(edge.sourceEntity()) && resolvedTarget.equals(edge.targetEntity()))
                    || (resolvedTarget.equals(edge.sourceEntity()) && resolvedSource.equals(edge.targetEntity()))) {
                relationships.add(toRelationship(edge));
            }
        }
        return List.copyOf(relationships);
    }

    @Override
    public void refresh() {
        metadataService.refresh();
        synchronized (this) {
            graph = null;
            ensureInitialized();
        }
    }

    private void ensureInitialized() {
        if (graph != null) {
            return;
        }
        synchronized (this) {
            if (graph == null) {
                graph = constructGraph();
            }
        }
    }

    private ReportingGraph constructGraph() {
        List<ReportingEntityMetadata> entities = metadataService.getAvailableEntities();
        List<ReportingGraphNode> nodes = new ArrayList<>();
        Map<String, ReportingGraphNode> nodesByKey = new LinkedHashMap<>();
        for (ReportingEntityMetadata entity : entities) {
            ReportingGraphNode node = new ReportingGraphNode(entity.entityName(), entity.javaType(),
                    entity.javaType().getSimpleName(), entity.reportingEligible());
            nodes.add(node);
            nodesByKey.put(entity.entityName(), node);
        }
        List<ReportingGraphEdge> edges = new ArrayList<>();
        for (ReportingEntityMetadata entity : entities) {
            for (ReportingRelationshipMetadata relationship : metadataService.getRelationships(entity.entityName())) {
                edges.add(new ReportingGraphEdge(relationship));
            }
        }
        return new ReportingGraph(nodes, edges);
    }

    private String resolveEntityName(String entityName, ReportingGraph graph) {
        for (ReportingGraphNode node : graph.nodes()) {
            if (node.entityKey().equals(entityName) || node.javaType().getSimpleName().equalsIgnoreCase(entityName)) {
                return node.entityKey();
            }
        }
        String lowerCase = entityName.toLowerCase(Locale.ROOT);
        for (ReportingGraphNode node : graph.nodes()) {
            if (node.entityKey().toLowerCase(Locale.ROOT).equals(lowerCase)) {
                return node.entityKey();
            }
        }
        return null;
    }

    private ReportingRelationshipMetadata toRelationship(ReportingGraphEdge edge) {
        return new ReportingRelationshipMetadata(edge.sourceEntity(), edge.targetEntity(), edge.relationshipProperty(),
                edge.cardinality(), edge.direction(), edge.optional(), edge.joinInformation());
    }
}
