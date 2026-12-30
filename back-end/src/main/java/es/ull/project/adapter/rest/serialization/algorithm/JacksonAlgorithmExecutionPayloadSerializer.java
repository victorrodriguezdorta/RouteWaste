package es.ull.project.adapter.rest.serialization.algorithm;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import es.ull.project.adapter.rest.mapper.AlgorithmExecutionResponseMapper;
import es.ull.project.adapter.rest.response.algorithm.AlgorithmExecutionResponseBody;
import es.ull.project.application.exception.AlgorithmExecutionException;
import es.ull.project.application.repository.algorithm.AlgorithmExecutionPayloadSerializer;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionResult;
import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import es.ull.project.domain.valueobject.algorithm.MaxDailyDistanceKilometers;
import es.ull.project.domain.valueobject.cost.MaximumBudget;
import es.ull.project.domain.valueobject.demand.DailyWasteDemandLitersPerDay;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Jackson-based serializer for algorithm runner input payloads.
 */
@Component
public class JacksonAlgorithmExecutionPayloadSerializer implements AlgorithmExecutionPayloadSerializer {

    private static final String ERR_SERIALIZE = "Failed to serialize the processed algorithm payload";
    private static final String ERR_UPDATE_DEMANDS = "Failed to update the container demands of the algorithm payload";
    private static final String ERR_READ_DEMANDS = "Failed to read the container demands of the algorithm payload";
    private static final String FIELD_SELECTED_CONTAINERS = "selectedContainers";
    private static final String FIELD_ID = "id";
    private static final String FIELD_DAILY_DEMAND = "dailyDemandLitersPerDay";
    private static final String FIELD_LITERS_PER_DAY = "litersPerDay";

    private final ObjectMapper objectMapper;

    /**
     * Creates the serializer.
     *
     * @param objectMapper shared JSON mapper
     */
    public JacksonAlgorithmExecutionPayloadSerializer(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * Serializes the processed algorithm execution data into a JSON payload.
     *
     * @param result    execution input resolved from domain data
     * @param maxBudget maximum budget constraint applied to the payload
     * @return JSON payload accepted by the algorithm runner
     */
    @Override
    public AlgorithmJsonPayload serialize(
            AlgorithmExecutionResult result, MaximumBudget maxBudget, MaxDailyDistanceKilometers maxDailyDistance) {
        AlgorithmExecutionResponseBody responseBody = AlgorithmExecutionResponseMapper.toResponseBody(result);
        responseBody.maxBudget = maxBudget;
        responseBody.maxDailyDistanceKilometers = maxDailyDistance;
        try {
            return new AlgorithmJsonPayload(this.objectMapper.writeValueAsString(responseBody));
        } catch (JsonProcessingException exception) {
            throw new AlgorithmExecutionException(ERR_SERIALIZE, exception);
        }
    }

    /**
     * Replaces the daily demand of the given selected containers in a payload.
     *
     * @param payload JSON payload built by {@link #serialize}
     * @param demands new daily demand by container identifier
     * @return updated JSON payload (the same payload when there is nothing to change)
     */
    @Override
    public AlgorithmJsonPayload withContainerDemands(
            AlgorithmJsonPayload payload, Map<UUID, DailyWasteDemandLitersPerDay> demands) {
        if (demands == null || demands.isEmpty()) {
            return payload;
        }
        try {
            JsonNode root = this.objectMapper.readTree(payload.getJson());
            for (JsonNode container : root.path(FIELD_SELECTED_CONTAINERS)) {
                DailyWasteDemandLitersPerDay demand = this.demandOf(container, demands);
                if (demand != null && container instanceof ObjectNode containerNode) {
                    containerNode.putObject(FIELD_DAILY_DEMAND).put(FIELD_LITERS_PER_DAY, demand.getLitersPerDay());
                }
            }
            return new AlgorithmJsonPayload(this.objectMapper.writeValueAsString(root));
        } catch (JsonProcessingException | IllegalArgumentException exception) {
            throw new AlgorithmExecutionException(ERR_UPDATE_DEMANDS, exception);
        }
    }

    /**
     * Reads the daily demand of the selected containers of a payload.
     *
     * @param payload JSON payload built by {@link #serialize}
     * @return daily demand by container identifier, in payload order
     */
    @Override
    public Map<UUID, DailyWasteDemandLitersPerDay> containerDemands(AlgorithmJsonPayload payload) {
        Map<UUID, DailyWasteDemandLitersPerDay> demands = new LinkedHashMap<>();
        try {
            JsonNode root = this.objectMapper.readTree(payload.getJson());
            for (JsonNode container : root.path(FIELD_SELECTED_CONTAINERS)) {
                String id = container.path(FIELD_ID).asText(null);
                JsonNode litersPerDay = container.path(FIELD_DAILY_DEMAND).path(FIELD_LITERS_PER_DAY);
                if (id != null && litersPerDay.isNumber()) {
                    demands.put(UUID.fromString(id), new DailyWasteDemandLitersPerDay(litersPerDay.asDouble()));
                }
            }
            return demands;
        } catch (JsonProcessingException | IllegalArgumentException exception) {
            throw new AlgorithmExecutionException(ERR_READ_DEMANDS, exception);
        }
    }

    /**
     * Returns the new demand of a serialized container.
     *
     * @param container serialized container
     * @param demands   new daily demand by container identifier
     * @return new demand, or null when the container keeps its demand
     */
    private DailyWasteDemandLitersPerDay demandOf(JsonNode container, Map<UUID, DailyWasteDemandLitersPerDay> demands) {
        String id = container.path(FIELD_ID).asText(null);
        return id == null ? null : demands.get(UUID.fromString(id));
    }
}
