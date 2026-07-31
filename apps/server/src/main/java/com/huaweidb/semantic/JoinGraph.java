package com.huaweidb.semantic;

import com.huaweidb.contracts.v1.SemanticCatalog;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

public final class JoinGraph {

    private static final Comparator<Edge> EDGE_ORDER =
            Comparator.comparing((Edge edge) -> edge.join().joinId())
                    .thenComparing(Edge::destination);

    private final Set<String> datasets;
    private final Map<String, List<Edge>> adjacency;

    public JoinGraph(SemanticCatalog catalog) {
        Objects.requireNonNull(catalog, "catalog");
        datasets =
                catalog.datasets().stream()
                        .map(SemanticCatalog.Dataset::datasetId)
                        .collect(java.util.stream.Collectors.toUnmodifiableSet());
        Map<String, List<Edge>> mutable = new HashMap<>();
        for (SemanticCatalog.Join join : catalog.joins()) {
            if (!datasets.contains(join.leftDatasetId())
                    || !datasets.contains(join.rightDatasetId())) {
                throw new IllegalArgumentException("Join references an unavailable dataset");
            }
            mutable.computeIfAbsent(join.leftDatasetId(), ignored -> new ArrayList<>())
                    .add(new Edge(join.rightDatasetId(), join));
            mutable.computeIfAbsent(join.rightDatasetId(), ignored -> new ArrayList<>())
                    .add(new Edge(join.leftDatasetId(), join));
        }
        mutable.values().forEach(edges -> edges.sort(EDGE_ORDER));
        adjacency =
                mutable.entrySet().stream()
                        .collect(
                                java.util.stream.Collectors.toUnmodifiableMap(
                                        Map.Entry::getKey, entry -> List.copyOf(entry.getValue())));
    }

    public Optional<JoinPath> resolve(Collection<String> requiredDatasetIds) {
        Objects.requireNonNull(requiredDatasetIds, "requiredDatasetIds");
        TreeSet<String> required = new TreeSet<>(requiredDatasetIds);
        if (required.stream().anyMatch(dataset -> !datasets.contains(dataset))) {
            return Optional.empty();
        }
        if (required.size() < 2) {
            return Optional.of(new JoinPath(List.of()));
        }

        LinkedHashSet<String> connected = new LinkedHashSet<>();
        connected.add(required.getFirst());
        LinkedHashSet<SemanticCatalog.Join> selected = new LinkedHashSet<>();
        while (!connected.containsAll(required)) {
            String target =
                    required.stream()
                            .filter(dataset -> !connected.contains(dataset))
                            .findFirst()
                            .orElseThrow();
            Optional<PathSegment> segment = shortestPath(connected, target);
            if (segment.isEmpty()) {
                return Optional.empty();
            }
            selected.addAll(segment.orElseThrow().joins());
            connected.addAll(segment.orElseThrow().datasets());
        }
        return Optional.of(new JoinPath(new ArrayList<>(selected)));
    }

    private Optional<PathSegment> shortestPath(Set<String> sources, String target) {
        ArrayDeque<String> queue = new ArrayDeque<>();
        Map<String, Previous> previous = new HashMap<>();
        new TreeSet<>(sources)
                .forEach(
                        source -> {
                            queue.add(source);
                            previous.put(source, null);
                        });
        while (!queue.isEmpty()) {
            String current = queue.removeFirst();
            if (current.equals(target)) {
                return Optional.of(reconstruct(previous, target));
            }
            for (Edge edge : adjacency.getOrDefault(current, List.of())) {
                if (!previous.containsKey(edge.destination())) {
                    previous.put(edge.destination(), new Previous(current, edge.join()));
                    queue.addLast(edge.destination());
                }
            }
        }
        return Optional.empty();
    }

    private static PathSegment reconstruct(Map<String, Previous> previous, String target) {
        List<SemanticCatalog.Join> joins = new ArrayList<>();
        Set<String> pathDatasets = new HashSet<>();
        String current = target;
        pathDatasets.add(current);
        while (previous.get(current) != null) {
            Previous step = previous.get(current);
            joins.add(step.join());
            current = step.dataset();
            pathDatasets.add(current);
        }
        java.util.Collections.reverse(joins);
        return new PathSegment(joins, pathDatasets);
    }

    public record JoinPath(List<SemanticCatalog.Join> joins) {

        public JoinPath {
            joins = List.copyOf(Objects.requireNonNull(joins, "joins"));
        }
    }

    private record Edge(String destination, SemanticCatalog.Join join) {}

    private record Previous(String dataset, SemanticCatalog.Join join) {}

    private record PathSegment(List<SemanticCatalog.Join> joins, Set<String> datasets) {}
}
