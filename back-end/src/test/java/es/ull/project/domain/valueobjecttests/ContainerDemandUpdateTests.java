package es.ull.project.domain.valueobjecttests;

import es.ull.project.domain.valueobject.demand.ContainerDemandUpdate;
import es.ull.project.domain.valueobject.demand.DailyWasteDemandLitersPerDay;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class ContainerDemandUpdateTests {

    private static final UUID CONTAINER_ID = UUID.fromString("3d5f7b9c-1e3a-4c4d-8f6b-8c0e2a4d6f8b");
    private static final DailyWasteDemandLitersPerDay PREVIOUS = new DailyWasteDemandLitersPerDay(40.0);
    private static final DailyWasteDemandLitersPerDay PREDICTED = new DailyWasteDemandLitersPerDay(55.5);

    /**
     * Should keep the values and tell that a covered container with another demand changes.
     */
    @Test
    void coveredContainerWithAnotherDemandChanges() {
        ContainerDemandUpdate update = new ContainerDemandUpdate(CONTAINER_ID, PREVIOUS, PREDICTED, false);
        assertEquals(CONTAINER_ID, update.getContainerId());
        assertEquals(PREVIOUS, update.getPreviousDemand());
        assertEquals(PREDICTED, update.getPredictedDemand());
        assertFalse(update.isOutOfCoverage());
        assertTrue(update.isApplied());
        assertTrue(update.changesDemand());
        assertEquals(PREDICTED, update.getResultingDemand());
    }

    /**
     * Should keep the previous demand of a container outside the grid.
     */
    @Test
    void containerOutOfCoverageKeepsItsDemand() {
        ContainerDemandUpdate update = new ContainerDemandUpdate(CONTAINER_ID, PREVIOUS, PREDICTED, true);
        assertFalse(update.isApplied());
        assertFalse(update.changesDemand());
        assertEquals(PREVIOUS, update.getResultingDemand());
    }

    /**
     * Should not change a container whose predicted demand is the current one.
     */
    @Test
    void sameDemandDoesNotChange() {
        ContainerDemandUpdate update = new ContainerDemandUpdate(CONTAINER_ID, PREVIOUS, PREVIOUS, false);
        assertFalse(update.changesDemand());
        assertTrue(update.isApplied());
    }

    /**
     * Should reject missing values.
     */
    @Test
    void constructorRejectsMissingValues() {
        assertThrows(IllegalArgumentException.class, () -> new ContainerDemandUpdate(null, PREVIOUS, PREDICTED, false));
        assertThrows(IllegalArgumentException.class, () -> new ContainerDemandUpdate(CONTAINER_ID, null, PREDICTED, false));
        assertThrows(IllegalArgumentException.class, () -> new ContainerDemandUpdate(CONTAINER_ID, PREVIOUS, null, false));
    }

    /**
     * Should compare by value and describe the update.
     */
    @Test
    void equalsHashCodeAndToString() {
        ContainerDemandUpdate update = new ContainerDemandUpdate(CONTAINER_ID, PREVIOUS, PREDICTED, false);
        ContainerDemandUpdate same = new ContainerDemandUpdate(CONTAINER_ID, PREVIOUS, PREDICTED, false);
        assertEquals(update, same);
        assertEquals(update.hashCode(), same.hashCode());
        assertNotEquals(update, new ContainerDemandUpdate(CONTAINER_ID, PREVIOUS, PREDICTED, true));
        assertNotEquals(update, new ContainerDemandUpdate(UUID.randomUUID(), PREVIOUS, PREDICTED, false));
        assertTrue(update.toString().contains(CONTAINER_ID.toString()));
    }
}
