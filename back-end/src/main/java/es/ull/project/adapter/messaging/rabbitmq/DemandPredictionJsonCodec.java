package es.ull.project.adapter.messaging.rabbitmq;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import es.ull.project.application.usecase.demand.DemandPredictionOutcome;
import es.ull.project.application.usecase.demand.DemandPredictionRequest;
import es.ull.project.application.usecase.demand.PredictedContainerDemand;
import es.ull.project.domain.entity.Container;
import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import es.ull.project.domain.valueobject.demand.DailyWasteDemandLitersPerDay;
import es.ull.project.domain.valueobject.demand.DemandPredictionParameters;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Converts demand predictions to and from the JSON bodies of the demand contract
 * ({@code contract/schemas/demand-request.schema.json} and {@code demand-result.schema.json}).
 */
public class DemandPredictionJsonCodec {

    static final String FIELD_RADIUS_METERS = "radiusMeters";
    static final String FIELD_CELL_SUBDIVISIONS = "cellSubdivisions";
    static final String FIELD_LITERS_PER_INHABITANT_PER_DAY = "litersPerInhabitantPerDay";
    static final String FIELD_CONTAINERS = "containers";
    static final String FIELD_ID = "id";
    static final String FIELD_NAME = "name";
    static final String FIELD_WASTE_TYPE = "wasteType";
    static final String FIELD_CAPACITY_LITERS = "capacityLiters";
    static final String FIELD_LATITUDE = "latitude";
    static final String FIELD_LONGITUDE = "longitude";
    static final String FIELD_CONTAINER_ID = "containerId";
    static final String FIELD_DAILY_DEMAND = "dailyDemandLitersPerDay";
    static final String FIELD_OUT_OF_COVERAGE = "outOfCoverage";

    private static final String ERR_SERIALIZE = "Could not serialize the demand prediction request";
    private static final String ERR_NOT_JSON = "The demand result is not valid JSON";
    private static final String ERR_NO_CONTAINERS = "The demand result has no containers array";
    private static final String ERR_FIELD_PREFIX = "The demand result has a container without a valid ";

    private final ObjectMapper objectMapper;

    /**
     * Creates the codec.
     *
     * @param objectMapper JSON mapper
     */
    public DemandPredictionJsonCodec(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * Builds the body of a demand request.
     *
     * @param request containers and prediction parameters
     * @return JSON body
     */
    public String requestBody(DemandPredictionRequest request) {
        DemandPredictionParameters parameters = request.parameters();
        ObjectNode root = this.objectMapper.createObjectNode();
        root.put(FIELD_RADIUS_METERS, parameters.getRadiusMeters());
        root.put(FIELD_CELL_SUBDIVISIONS, parameters.getCellSubdivisions());
        root.put(FIELD_LITERS_PER_INHABITANT_PER_DAY, parameters.getLitersPerInhabitantPerDay());
        ArrayNode containers = root.putArray(FIELD_CONTAINERS);
        for (Container container : request.containers()) {
            ObjectNode node = containers.addObject();
            node.put(FIELD_ID, container.getId().toString());
            node.put(FIELD_NAME, container.getName().getValue());
            // Informative only: the prediction treats every container the same.
            node.put(FIELD_WASTE_TYPE, container.getWasteType().name());
            node.put(FIELD_CAPACITY_LITERS, container.getCapacityLiters().getLiters());
            node.put(FIELD_LATITUDE, container.getLocation().getLatitude());
            node.put(FIELD_LONGITUDE, container.getLocation().getLongitude());
        }
        try {
            return this.objectMapper.writeValueAsString(root);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(ERR_SERIALIZE, exception);
        }
    }

    /**
     * Reads the body of a completed demand result.
     *
     * @param body JSON body
     * @return predicted demands and the whole prediction document
     * @throws IllegalArgumentException when the body is not a valid result
     */
    public DemandPredictionOutcome outcome(String body) {
        JsonNode root;
        try {
            root = this.objectMapper.readTree(body);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException(ERR_NOT_JSON, exception);
        }
        if (root == null || !root.path(FIELD_CONTAINERS).isArray()) {
            throw new IllegalArgumentException(ERR_NO_CONTAINERS);
        }
        List<PredictedContainerDemand> containers = new ArrayList<>();
        for (JsonNode container : root.path(FIELD_CONTAINERS)) {
            containers.add(new PredictedContainerDemand(
                    UUID.fromString(text(container, FIELD_CONTAINER_ID)),
                    new DailyWasteDemandLitersPerDay(number(container, FIELD_DAILY_DEMAND)),
                    container.path(FIELD_OUT_OF_COVERAGE).asBoolean(false)));
        }
        return new DemandPredictionOutcome(containers, new AlgorithmJsonPayload(body));
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.isTextual()) {
            throw new IllegalArgumentException(ERR_FIELD_PREFIX + field);
        }
        return value.asText();
    }

    private static double number(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.isNumber()) {
            throw new IllegalArgumentException(ERR_FIELD_PREFIX + field);
        }
        return value.asDouble();
    }
}
