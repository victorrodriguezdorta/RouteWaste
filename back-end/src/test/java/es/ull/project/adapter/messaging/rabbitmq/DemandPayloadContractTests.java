package es.ull.project.adapter.messaging.rabbitmq;

import com.fasterxml.jackson.databind.JsonNode;
import es.ull.project.application.usecase.demand.DemandPredictionOutcome;
import es.ull.project.application.usecase.demand.DemandPredictionRequest;
import es.ull.project.application.usecase.demand.PredictedContainerDemand;
import es.ull.project.configuration.RestConfiguration;
import es.ull.project.contract.ContractDocuments;
import es.ull.project.domain.entity.Container;
import es.ull.project.domain.enumerate.ServiceZone;
import es.ull.project.domain.enumerate.WasteType;
import es.ull.project.domain.valueobject.capacity.ContainerCapacityLiters;
import es.ull.project.domain.valueobject.demand.DailyWasteDemandLitersPerDay;
import es.ull.project.domain.valueobject.demand.DemandPredictionParameters;
import es.ull.project.domain.valueobject.location.Location;
import es.ull.project.domain.valueobject.name.Name;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

/**
 * Contract tests of the demand message bodies on the back-end side.
 *
 * <ul>
 *   <li>Producer: the request the back-end builds follows
 *       {@code contract/schemas/demand-request.schema.json}. With
 *       {@code -Droutewaste.contract.regenerate=true} it is also written as
 *       {@code contract/examples/demand-request.example.json}, which the demand worker predicts in
 *       its own contract test (with the real population grid of Tenerife).</li>
 *   <li>Consumer: the result the worker produced for that example
 *       ({@code contract/examples/demand-result.example.json}) follows the result schema and is
 *       read back with a predicted demand for every container of the request.</li>
 * </ul>
 */
class DemandPayloadContractTests {

    private static final UUID ORGANIC_SMALL_ID = UUID.fromString("5a1c2e3f-4b5d-4c6e-8f7a-9b0c1d2e3f40");
    private static final UUID ORGANIC_LARGE_ID = UUID.fromString("6b2d3f4a-5c6e-4d7f-9a8b-0c1d2e3f4a51");
    private static final UUID ORGANIC_EAST_ID = UUID.fromString("7c3e4a5b-6d7f-4e8a-8b9c-1d2e3f4a5b62");
    private static final UUID PACKAGING_ID = UUID.fromString("8d4f5b6c-7e8a-4f9b-9c0d-2e3f4a5b6c73");
    private static final String ORGANIC_SMALL_NAME = "contract-demand-organic-small";
    private static final String ORGANIC_LARGE_NAME = "contract-demand-organic-large";
    private static final String ORGANIC_EAST_NAME = "contract-demand-organic-east";
    private static final String PACKAGING_NAME = "contract-demand-packaging";
    private static final String ADDRESS_PREFIX = "Calle Demanda ";
    private static final String GIS_PREFIX = "GIS-DEMAND-";
    private static final double LA_LAGUNA_LATITUDE = 28.4874;
    private static final double LA_LAGUNA_LONGITUDE = -16.3159;
    private static final double EAST_LATITUDE = 28.4890;
    private static final double EAST_LONGITUDE = -16.3140;
    private static final double PACKAGING_LATITUDE = 28.4880;
    private static final double PACKAGING_LONGITUDE = -16.3150;
    private static final double SMALL_LITERS = 1000.0;
    private static final double LARGE_LITERS = 3000.0;
    private static final double PACKAGING_LITERS = 1100.0;
    private static final double CURRENT_DEMAND = 40.0;
    private static final double RADIUS_METERS = 300.0;
    private static final int CELL_SUBDIVISIONS = 2;
    private static final double GENERATION_RATE = 6.5;
    private static final String FIELD_CONTAINERS = "containers";
    private static final String NOT_JSON = "not json";
    private static final String NO_CONTAINERS = "{\"cells\":[]}";
    private static final String CONTAINER_WITHOUT_DEMAND =
            "{\"containers\":[{\"containerId\":\"5a1c2e3f-4b5d-4c6e-8f7a-9b0c1d2e3f40\"}]}";
    private static final int FIRST = 1;
    private static final int SECOND = 2;
    private static final int THIRD = 3;
    private static final int FOURTH = 4;

    private final DemandPredictionJsonCodec codec = new DemandPredictionJsonCodec(
            new RestConfiguration().objectMapper(Jackson2ObjectMapperBuilder.json()));

    private final List<Container> containers = List.of(
            container(ORGANIC_SMALL_ID, ORGANIC_SMALL_NAME, LA_LAGUNA_LATITUDE, LA_LAGUNA_LONGITUDE,
                    WasteType.ORGANIC, SMALL_LITERS, FIRST),
            container(ORGANIC_LARGE_ID, ORGANIC_LARGE_NAME, LA_LAGUNA_LATITUDE, LA_LAGUNA_LONGITUDE,
                    WasteType.ORGANIC, LARGE_LITERS, SECOND),
            container(ORGANIC_EAST_ID, ORGANIC_EAST_NAME, EAST_LATITUDE, EAST_LONGITUDE,
                    WasteType.ORGANIC, SMALL_LITERS, THIRD),
            container(PACKAGING_ID, PACKAGING_NAME, PACKAGING_LATITUDE, PACKAGING_LONGITUDE,
                    WasteType.PACKAGING, PACKAGING_LITERS, FOURTH));

    /**
     * Should build requests that follow the request schema (and regenerate the example on demand).
     */
    @Test
    void requestFollowsTheRequestSchema() {
        String json = this.codec.requestBody(this.request());

        Set<String> errors = ContractDocuments.validate(
                ContractDocuments.DEMAND_REQUEST_SCHEMA, ContractDocuments.parse(json));

        assertTrue(errors.isEmpty(), errors.toString());
        if (ContractDocuments.regenerate()) {
            ContractDocuments.write(ContractDocuments.DEMAND_REQUEST_EXAMPLE, json);
        }
    }

    /**
     * Should keep the committed request example in line with the codec and the schema.
     */
    @Test
    void requestExampleMatchesTheCodec() {
        JsonNode example = ContractDocuments.readJson(ContractDocuments.DEMAND_REQUEST_EXAMPLE);

        assertTrue(ContractDocuments.validate(ContractDocuments.DEMAND_REQUEST_SCHEMA, example).isEmpty());
        assertEquals(ContractDocuments.parse(this.codec.requestBody(this.request())), example,
                "Regenerate it with -D" + ContractDocuments.REGENERATE_PROPERTY + "=true");
    }

    /**
     * Should read the result the demand worker produced for the request example: one predicted
     * demand per container of the request.
     */
    @Test
    void resultExampleFollowsTheSchemaAndIsRead() {
        JsonNode result = ContractDocuments.readJson(ContractDocuments.DEMAND_RESULT_EXAMPLE);
        Set<String> errors = ContractDocuments.validate(ContractDocuments.DEMAND_RESULT_SCHEMA, result);
        assertTrue(errors.isEmpty(), errors.toString());

        DemandPredictionOutcome outcome = this.codec.outcome(result.toString());

        assertEquals(result.path(FIELD_CONTAINERS).size(), outcome.containers().size());
        assertEquals(
                this.containers.stream().map(Container::getId).collect(Collectors.toSet()),
                outcome.containers().stream().map(PredictedContainerDemand::containerId)
                        .collect(Collectors.toSet()));
        assertFalse(outcome.containers().stream().anyMatch(PredictedContainerDemand::outOfCoverage));
        assertEquals(result.toString(), outcome.result().getJson());
    }

    /**
     * Should reject results that are not JSON, have no containers or lack a demand.
     */
    @Test
    void invalidResultsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> this.codec.outcome(NOT_JSON));
        assertThrows(IllegalArgumentException.class, () -> this.codec.outcome(NO_CONTAINERS));
        assertThrows(IllegalArgumentException.class, () -> this.codec.outcome(CONTAINER_WITHOUT_DEMAND));
    }

    private DemandPredictionRequest request() {
        return new DemandPredictionRequest(this.containers, new DemandPredictionParameters(
                RADIUS_METERS, CELL_SUBDIVISIONS, GENERATION_RATE));
    }

    private static Container container(UUID id, String name, double latitude, double longitude,
            WasteType wasteType, double liters, int index) {
        return new Container(id, new Name(name),
                new Location(latitude, longitude, ADDRESS_PREFIX + index, GIS_PREFIX + index),
                wasteType, new ContainerCapacityLiters(liters), new DailyWasteDemandLitersPerDay(CURRENT_DEMAND),
                ServiceZone.DISTRICT);
    }
}
