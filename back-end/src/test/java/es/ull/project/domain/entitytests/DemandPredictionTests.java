package es.ull.project.domain.entitytests;

import es.ull.project.domain.entity.DemandPrediction;
import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import es.ull.project.domain.valueobject.demand.ContainerDemandUpdate;
import es.ull.project.domain.valueobject.demand.DailyWasteDemandLitersPerDay;
import es.ull.project.domain.valueobject.time.ExecutedAt;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class DemandPredictionTests {

    private static final UUID PLAN_ID = UUID.fromString("0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d");
    private static final ExecutedAt PREDICTED_AT = new ExecutedAt("2026-12-29T10:00:00Z");
    private static final AlgorithmJsonPayload RESULT = new AlgorithmJsonPayload("{\"containers\":[]}");
    private static final DailyWasteDemandLitersPerDay PREVIOUS = new DailyWasteDemandLitersPerDay(40.0);
    private static final DailyWasteDemandLitersPerDay PREDICTED = new DailyWasteDemandLitersPerDay(55.5);
    private static final int TWO_UPDATES = 2;
    private static final long ONE_CHANGE = 1L;
    private static final long ONE_APPLIED = 1L;

    /**
     * Should keep the values and count the containers whose demand changed and the ones the
     * prediction applies to.
     */
    @Test
    void constructorKeepsTheValues() {
        DemandPrediction prediction = new DemandPrediction(PLAN_ID, PREDICTED_AT, RESULT, this.updates());
        assertEquals(PLAN_ID, prediction.getInfrastructurePlanId());
        assertEquals(PREDICTED_AT, prediction.getPredictedAt());
        assertEquals(RESULT, prediction.getResult());
        assertEquals(TWO_UPDATES, prediction.getContainerUpdates().size());
        assertEquals(ONE_CHANGE, prediction.countChangedContainers());
        assertEquals(ONE_APPLIED, prediction.countAppliedContainers());
    }

    /**
     * Should not be modified through the given list or the returned one.
     */
    @Test
    void updatesAreImmutable() {
        List<ContainerDemandUpdate> updates = new ArrayList<>(this.updates());
        DemandPrediction prediction = new DemandPrediction(PLAN_ID, PREDICTED_AT, RESULT, updates);
        updates.clear();
        assertEquals(TWO_UPDATES, prediction.getContainerUpdates().size());
        assertThrows(UnsupportedOperationException.class, () -> prediction.getContainerUpdates().clear());
    }

    /**
     * Should reject missing values.
     */
    @Test
    void constructorRejectsMissingValues() {
        assertThrows(IllegalArgumentException.class, () -> new DemandPrediction(null, PREDICTED_AT, RESULT, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new DemandPrediction(PLAN_ID, null, RESULT, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new DemandPrediction(PLAN_ID, PREDICTED_AT, null, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new DemandPrediction(PLAN_ID, PREDICTED_AT, RESULT, null));
    }

    /**
     * Should be identified by its plan.
     */
    @Test
    void equalsHashCodeAndToString() {
        DemandPrediction prediction = new DemandPrediction(PLAN_ID, PREDICTED_AT, RESULT, this.updates());
        DemandPrediction samePlan = new DemandPrediction(PLAN_ID, PREDICTED_AT, RESULT, List.of());
        assertEquals(prediction, samePlan);
        assertEquals(prediction.hashCode(), samePlan.hashCode());
        assertNotEquals(prediction, new DemandPrediction(UUID.randomUUID(), PREDICTED_AT, RESULT, this.updates()));
        assertTrue(prediction.toString().contains(PLAN_ID.toString()));
    }

    private List<ContainerDemandUpdate> updates() {
        return List.of(
                new ContainerDemandUpdate(UUID.randomUUID(), PREVIOUS, PREDICTED, false),
                new ContainerDemandUpdate(UUID.randomUUID(), PREVIOUS, PREDICTED, true));
    }
}
