package org.openelisglobal.report.adhoc;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public record ReportingGraph(List<ReportingGraphNode> nodes, List<ReportingGraphEdge> edges) {

    public ReportingGraph {
        nodes = List.copyOf(nodes);
        edges = List.copyOf(edges);
    }

    public List<ReportingGraphEdge> getConnectedEdges(String entityName) {
        List<ReportingGraphEdge> connected = new ArrayList<>();
        for (ReportingGraphEdge edge : edges) {
            if (entityName.equals(edge.sourceEntity()) || entityName.equals(edge.targetEntity())) {
                connected.add(edge);
            }
        }
        return Collections.unmodifiableList(connected);
    }

    public List<List<String>> traverse(String entityName, int maxDepth) {
        if (maxDepth < 0) {
            return List.of();
        }
        List<List<String>> paths = new ArrayList<>();
        traverse(entityName, maxDepth, new LinkedHashSet<>(Set.of(entityName)), paths);
        return Collections.unmodifiableList(paths);
    }

    private void traverse(String current, int remainingDepth, LinkedHashSet<String> visited, List<List<String>> paths) {
        paths.add(List.copyOf(visited));
        if (remainingDepth == 0) {
            return;
        }
        for (ReportingGraphEdge edge : edges) {
            String next = null;
            if (current.equals(edge.sourceEntity())) {
                next = edge.targetEntity();
            } else if (current.equals(edge.targetEntity())) {
                next = edge.sourceEntity();
            }
            if (next != null && visited.add(next)) {
                traverse(next, remainingDepth - 1, visited, paths);
                visited.remove(next);
            }
        }
    }
}
