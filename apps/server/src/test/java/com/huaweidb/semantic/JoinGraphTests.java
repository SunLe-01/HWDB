package com.huaweidb.semantic;

import static org.assertj.core.api.Assertions.assertThat;

import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.SemanticCatalog;
import java.util.List;
import org.junit.jupiter.api.Test;

class JoinGraphTests {

    @Test
    void resolvesStableShortestPathAcrossAllowedJoins() {
        JoinGraph graph = new JoinGraph(catalog(false));

        JoinGraph.JoinPath first =
                graph.resolve(List.of("dataset:regions", "dataset:orders")).orElseThrow();
        JoinGraph.JoinPath second =
                graph.resolve(List.of("dataset:orders", "dataset:regions")).orElseThrow();

        assertThat(first.joins())
                .extracting(SemanticCatalog.Join::joinId)
                .containsExactly("join:orders-customers", "join:customers-regions");
        assertThat(second).isEqualTo(first);
    }

    @Test
    void rejectsDisconnectedDatasetSet() {
        JoinGraph graph = new JoinGraph(catalog(true));

        assertThat(graph.resolve(List.of("dataset:orders", "dataset:isolated"))).isEmpty();
    }

    @Test
    void handlesSingleAndUnavailableDatasetsWithoutLeakingPaths() {
        JoinGraph graph = new JoinGraph(catalog(false));

        assertThat(graph.resolve(List.of("dataset:orders")))
                .contains(new JoinGraph.JoinPath(List.of()));
        assertThat(graph.resolve(List.of("dataset:unavailable"))).isEmpty();
    }

    private static SemanticCatalog catalog(boolean includeIsolated) {
        List<SemanticCatalog.Dataset> datasets =
                includeIsolated
                        ? List.of(
                                dataset("dataset:orders"),
                                dataset("dataset:customers"),
                                dataset("dataset:regions"),
                                dataset("dataset:isolated"))
                        : List.of(
                                dataset("dataset:orders"),
                                dataset("dataset:customers"),
                                dataset("dataset:regions"));
        return new SemanticCatalog(
                ContractVersions.V1,
                "semantic-v1",
                "1.0.0",
                SemanticCatalog.PublicationStatus.PUBLISHED,
                List.of(
                        new SemanticCatalog.Domain(
                                "retail_sales",
                                "Retail Sales",
                                SemanticCatalog.Classification.INTERNAL,
                                "owner")),
                datasets,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(
                        join("join:orders-customers", "dataset:orders", "dataset:customers"),
                        join("join:customers-regions", "dataset:customers", "dataset:regions")));
    }

    private static SemanticCatalog.Dataset dataset(String id) {
        return new SemanticCatalog.Dataset(
                id,
                "retail_sales",
                SemanticCatalog.DatasetType.DIMENSION,
                "mysql.retail." + id.substring(id.indexOf(':') + 1),
                SemanticCatalog.QualityStatus.VERIFIED,
                SemanticCatalog.RefreshStatus.CURRENT,
                SemanticCatalog.Classification.INTERNAL);
    }

    private static SemanticCatalog.Join join(String id, String left, String right) {
        return new SemanticCatalog.Join(
                id,
                left,
                "field:" + left.substring(left.indexOf(':') + 1) + ".id",
                right,
                "field:" + right.substring(right.indexOf(':') + 1) + ".id",
                SemanticCatalog.JoinCardinality.MANY_TO_ONE);
    }
}
