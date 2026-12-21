package es.ull.project.application.repository;

import es.ull.project.adapter.memory.InMemoryContainerDailyStateRepository;
import es.ull.project.adapter.memory.InMemoryContainerRepository;
import es.ull.project.domain.entity.Container;
import es.ull.project.domain.entity.ContainerDailyState;
import es.ull.project.domain.entity.InfrastructurePlan;
import es.ull.project.domain.enumerate.ContainerStatus;
import es.ull.project.domain.enumerate.InfrastructurePlanExecutionState;
import es.ull.project.domain.enumerate.InfrastructurePlanValidityState;
import es.ull.project.domain.enumerate.ServiceZone;
import es.ull.project.domain.enumerate.WasteType;
import es.ull.project.domain.valueobject.capacity.CollectedVolumeLiters;
import es.ull.project.domain.valueobject.capacity.ContainerCapacityLiters;
import es.ull.project.domain.valueobject.cost.MaximumBudget;
import es.ull.project.domain.valueobject.demand.DailyWasteDemandLitersPerDay;
import es.ull.project.domain.valueobject.location.Location;
import es.ull.project.domain.valueobject.name.Name;
import es.ull.project.domain.valueobject.time.PlanDay;
import es.ull.project.domain.valueobject.time.PlanningPeriod;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

/**
 * Tests for the default batch methods of the repository ports ({@code findAllById} and
 * {@code saveAll}), which adapters without native batching (in memory) inherit.
 */
class RepositoryBatchDefaultMethodsTests {

    private static final String CONTAINER_NAME_PREFIX = "batch-container-";
    private static final String CONTAINER_ADDRESS = "Calle Batch 1";
    private static final String CONTAINER_GIS_REFERENCE = "GIS-BATCH";
    private static final String PERIOD_VALUE = "2026";
    private static final double LATITUDE = 28.47;
    private static final double LONGITUDE = -16.25;
    private static final double CAPACITY_LITERS = 1000.0;
    private static final double DEMAND_LITERS_PER_DAY = 100.0;
    private static final double BUDGET = 1000.0;

    /**
     * Verifies that findAllById returns every existing entity once and ignores
     * missing identifiers, duplicates and nulls.
     */
    @Test
    void findAllByIdReturnsExistingEntitiesAndIgnoresMissingDuplicatesAndNulls() {
        InMemoryContainerRepository repository = new InMemoryContainerRepository();
        Container first = this.container(1);
        Container second = this.container(2);
        repository.save(first);
        repository.save(second);
        List<UUID> ids = new ArrayList<>(Arrays.asList(
                first.getId(), second.getId(), first.getId(), UUID.randomUUID(), null));
        Set<UUID> found = repository.findAllById(ids).stream().map(Container::getId).collect(Collectors.toSet());
        assertEquals(Set.of(first.getId(), second.getId()), found);
        assertEquals(2, repository.findAllById(ids).size());
    }

    /**
     * Verifies that findAllById with a null or empty collection returns an empty list.
     */
    @Test
    void findAllByIdWithNoIdentifiersReturnsEmptyList() {
        InMemoryContainerRepository repository = new InMemoryContainerRepository();
        repository.save(this.container(1));
        assertTrue(repository.findAllById(null).isEmpty());
        assertTrue(repository.findAllById(List.of()).isEmpty());
    }

    /**
     * Verifies that saveAll persists every entity in order and ignores null entries.
     */
    @Test
    void saveAllPersistsEveryEntityAndIgnoresNulls() {
        InMemoryContainerDailyStateRepository repository = new InMemoryContainerDailyStateRepository();
        InfrastructurePlan plan = new InfrastructurePlan(
                new PlanningPeriod(PERIOD_VALUE),
                null,
                new MaximumBudget(BUDGET),
                null,
                null,
                null,
                InfrastructurePlanValidityState.VALID,
                InfrastructurePlanExecutionState.COMPLETED);
        ContainerDailyState first = this.dailyState(plan, 1);
        ContainerDailyState second = this.dailyState(plan, 2);
        List<ContainerDailyState> saved = repository.saveAll(Arrays.asList(first, null, second));
        assertEquals(List.of(first.getId(), second.getId()), saved.stream().map(ContainerDailyState::getId).toList());
        assertEquals(2, repository.findAll().size());
        assertTrue(repository.saveAll(null).isEmpty());
        assertEquals(2, repository.findAll().size());
    }

    /**
     * Builds a container fixture.
     *
     * @param index distinguishes fixtures
     * @return container
     */
    private Container container(int index) {
        return new Container(
                new Name(CONTAINER_NAME_PREFIX + index),
                new Location(LATITUDE, LONGITUDE, CONTAINER_ADDRESS, CONTAINER_GIS_REFERENCE),
                WasteType.ORGANIC,
                new ContainerCapacityLiters(CAPACITY_LITERS),
                new DailyWasteDemandLitersPerDay(DEMAND_LITERS_PER_DAY),
                ServiceZone.DISTRICT);
    }

    /**
     * Builds a container daily state fixture.
     *
     * @param plan  parent plan
     * @param index distinguishes fixtures (also used as plan day)
     * @return container daily state
     */
    private ContainerDailyState dailyState(InfrastructurePlan plan, int index) {
        return new ContainerDailyState(
                plan,
                this.container(index),
                new PlanDay(index),
                CollectedVolumeLiters.fromLiters(DEMAND_LITERS_PER_DAY),
                new ContainerCapacityLiters(CAPACITY_LITERS),
                new DailyWasteDemandLitersPerDay(DEMAND_LITERS_PER_DAY),
                ContainerStatus.CORRECT,
                null,
                null);
    }
}
