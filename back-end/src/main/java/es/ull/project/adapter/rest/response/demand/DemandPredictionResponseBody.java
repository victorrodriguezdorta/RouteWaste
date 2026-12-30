package es.ull.project.adapter.rest.response.demand;

import com.fasterxml.jackson.annotation.JsonRawValue;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Daily demand prediction computed for an infrastructure plan before its algorithm execution.
 */
public class DemandPredictionResponseBody {

    /**
     * Plan whose execution used the prediction.
     */
    public String infrastructurePlanId;

    /**
     * Time the prediction was received (ISO-8601).
     */
    public String predictedAt;

    /**
     * Number of containers sent to the algorithm with their predicted demand.
     */
    public long appliedContainers;

    /**
     * Daily demand of every container in the request and predicted.
     */
    public List<ContainerDemandUpdateResponseBody> containerUpdates;

    /**
     * Prediction document of the demand worker ({@code contract/schemas/demand-result.schema.json}):
     * dataset, parameters, Voronoi regions, grid cells and demand of every container.
     */
    @JsonRawValue
    @Schema(type = "object", description = "Prediction document of the demand worker (demand-result.schema.json)")
    public String prediction;
}
