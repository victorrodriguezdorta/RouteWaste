package es.ull.project.application.algorithm;

import com.fasterxml.jackson.databind.JsonNode;
import es.ull.project.adapter.memory.InMemoryContainerDailyStateRepository;
import es.ull.project.adapter.memory.InMemoryContainerRepository;
import es.ull.project.adapter.memory.InMemoryFacilityRepository;
import es.ull.project.adapter.memory.InMemoryInfrastructurePlanRepository;
import es.ull.project.adapter.memory.InMemoryServiceAssignmentRepository;
import es.ull.project.adapter.memory.InMemoryVehicleRepository;
import es.ull.project.adapter.rest.serialization.algorithm.JacksonAlgorithmExecutionPayloadSerializer;
import es.ull.project.application.service.algorithm.PersistAlgorithmExecutionResultService;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionResult;
import es.ull.project.application.usecase.algorithm.ResolvedFacilityVehiclesSelection;
import es.ull.project.configuration.RestConfiguration;
import es.ull.project.contract.ContractDocuments;
import es.ull.project.domain.entity.Container;
import es.ull.project.domain.entity.Facility;
import es.ull.project.domain.entity.InfrastructurePlan;
import es.ull.project.domain.entity.Vehicle;
import es.ull.project.domain.enumerate.FacilityStatus;
import es.ull.project.domain.enumerate.FacilityType;
import es.ull.project.domain.enumerate.InfrastructurePlanValidityState;
import es.ull.project.domain.enumerate.ServiceZone;
import es.ull.project.domain.enumerate.VehicleType;
import es.ull.project.domain.enumerate.WasteType;
import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import es.ull.project.domain.valueobject.algorithm.AveragePickupTimeMinutes;
import es.ull.project.domain.valueobject.algorithm.AverageTransferTimeMinutes;
import es.ull.project.domain.valueobject.algorithm.CollectionStartTime;
import es.ull.project.domain.valueobject.algorithm.GreedyWeights;
import es.ull.project.domain.valueobject.algorithm.MaxDailyDistanceKilometers;
import es.ull.project.domain.valueobject.algorithm.NumberOfDays;
import es.ull.project.domain.valueobject.capacity.ContainerCapacityLiters;
import es.ull.project.domain.valueobject.capacity.ProcessingCapacityKilogramsPerDay;
import es.ull.project.domain.valueobject.capacity.StorageCapacityKilograms;
import es.ull.project.domain.valueobject.capacity.UnloadingTime;
import es.ull.project.domain.valueobject.capacity.VehicleCapacityKilograms;
import es.ull.project.domain.valueobject.capacity.VehicleCapacityLiters;
import es.ull.project.domain.valueobject.cost.MaximumBudget;
import es.ull.project.domain.valueobject.cost.OpeningFixedCost;
import es.ull.project.domain.valueobject.cost.TransportationVariableCost;
import es.ull.project.domain.valueobject.demand.DailyWasteDemandLitersPerDay;
import es.ull.project.domain.valueobject.location.Location;
import es.ull.project.domain.valueobject.name.Name;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

/**
 * Contract tests of the algorithm message bodies on the back-end side.
 *
 * <ul>
 *   <li>Producer: the request the back-end serializes follows
 *       {@code contract/schemas/algorithm-request.schema.json}. With
 *       {@code -Droutewaste.contract.regenerate=true} it is also written as
 *       {@code contract/examples/algorithm-request.example.json}, which the algorithm module
 *       solves in its own contract test.</li>
 *   <li>Consumer: the solution the algorithm produced for that example
 *       ({@code contract/examples/algorithm-solution.example.json}) follows the solution schema and
 *       is stored by {@link PersistAlgorithmExecutionResultService} with the same fixture
 *       entities.</li>
 * </ul>
 */
class AlgorithmPayloadContractTests {

    private static final UUID FACILITY_NORTH_ID = UUID.fromString("7f1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d");
    private static final UUID FACILITY_SOUTH_ID = UUID.fromString("8a2c3d4e-5f6a-4b7c-9d8e-0f1a2b3c4d5e");
    private static final UUID VEHICLE_NORTH_ID = UUID.fromString("1b3d5f7a-9c1e-4a2b-8d4f-6a8c0e2b4d6f");
    private static final UUID VEHICLE_SOUTH_ID = UUID.fromString("2c4e6a8b-0d2f-4b3c-9e5a-7b9d1f3c5e7a");
    private static final UUID CONTAINER_ONE_ID = UUID.fromString("3d5f7b9c-1e3a-4c4d-8f6b-8c0e2a4d6f8b");
    private static final UUID CONTAINER_TWO_ID = UUID.fromString("4e6a8c0d-2f4b-4d5e-9a7c-9d1f3b5e7a9c");
    private static final UUID CONTAINER_THREE_ID = UUID.fromString("5f7b9d1e-3a5c-4e6f-8b8d-0e2a4c6f8b0d");
    private static final String FACILITY_NORTH_NAME = "contract-facility-north";
    private static final String FACILITY_SOUTH_NAME = "contract-facility-south";
    private static final String VEHICLE_NORTH_NAME = "contract-vehicle-north";
    private static final String VEHICLE_SOUTH_NAME = "contract-vehicle-south";
    private static final String CONTAINER_ONE_NAME = "contract-container-1";
    private static final String CONTAINER_TWO_NAME = "contract-container-2";
    private static final String CONTAINER_THREE_NAME = "contract-container-3";
    private static final String FACILITY_NORTH_ADDRESS = "Calle Contrato Norte 1, La Laguna";
    private static final String FACILITY_SOUTH_ADDRESS = "Calle Contrato Sur 2, Santa Cruz";
    private static final String CONTAINER_ADDRESS = "Calle Contenedor";
    private static final String GIS_PREFIX = "GIS-CONTRACT-";
    private static final String ADDRESS_SEPARATOR = " ";
    private static final String CURRENCY = "EUR";
    private static final String FIELD_DAILY_PLANS = "dailyPlans";
    private static final String FIELD_CONTAINER_STATES = "containerStateMonitoring";
    private static final double NORTH_LATITUDE = 28.4874;
    private static final double NORTH_LONGITUDE = -16.3159;
    private static final double SOUTH_LATITUDE = 28.4636;
    private static final double SOUTH_LONGITUDE = -16.2518;
    private static final double CONTAINER_OFFSET = 0.002;
    private static final double STORAGE_KILOGRAMS = 5000.0;
    private static final double PROCESSING_KILOGRAMS_PER_DAY = 2000.0;
    private static final double OPENING_COST = 50000.0;
    private static final double MAX_DAILY_DISTANCE_KILOMETERS = 25.0;
    private static final double EMPTY_FILLING = 0.0;
    private static final double VEHICLE_KILOGRAMS = 1000.0;
    private static final double VEHICLE_LITERS = 2000.0;
    private static final double COST_PER_KILOMETER = 0.03;
    private static final double CONTAINER_LITERS = 120.0;
    private static final double DEMAND_LITERS_PER_DAY = 40.0;
    private static final double BUDGET = 1_000_000.0;
    private static final double DISTANCE_WEIGHT = 0.6;
    private static final double FILL_WEIGHT = 0.4;
    private static final int UNLOADING_MINUTES = 30;
    private static final int DAYS = 2;
    private static final int PICKUP_MINUTES = 15;
    private static final int TRANSFER_MINUTES = 5;
    private static final int START_HOUR = 8;
    private static final int START_MINUTE = 0;
    private static final int FIRST = 1;
    private static final int SECOND = 2;
    private static final int THIRD = 3;

    private final Facility facilityNorth = facility(FACILITY_NORTH_ID, FACILITY_NORTH_NAME, NORTH_LATITUDE,
            NORTH_LONGITUDE, FACILITY_NORTH_ADDRESS);
    private final Facility facilitySouth = facility(FACILITY_SOUTH_ID, FACILITY_SOUTH_NAME, SOUTH_LATITUDE,
            SOUTH_LONGITUDE, FACILITY_SOUTH_ADDRESS);
    private final Vehicle vehicleNorth = vehicle(VEHICLE_NORTH_ID, VEHICLE_NORTH_NAME);
    private final Vehicle vehicleSouth = vehicle(VEHICLE_SOUTH_ID, VEHICLE_SOUTH_NAME);
    private final List<Container> containers = List.of(
            container(CONTAINER_ONE_ID, CONTAINER_ONE_NAME, NORTH_LATITUDE + CONTAINER_OFFSET, NORTH_LONGITUDE, FIRST),
            container(CONTAINER_TWO_ID, CONTAINER_TWO_NAME, SOUTH_LATITUDE + CONTAINER_OFFSET, SOUTH_LONGITUDE, SECOND),
            container(CONTAINER_THREE_ID, CONTAINER_THREE_NAME, SOUTH_LATITUDE - CONTAINER_OFFSET, SOUTH_LONGITUDE, THIRD));

    /**
     * Should serialize requests that follow the request schema (and regenerate the example on demand).
     */
    @Test
    void serializedRequestFollowsTheRequestSchema() {
        String json = this.serializeRequest();

        Set<String> errors = ContractDocuments.validate(ContractDocuments.REQUEST_SCHEMA, ContractDocuments.parse(json));

        assertTrue(errors.isEmpty(), errors.toString());
        if (ContractDocuments.regenerate()) {
            ContractDocuments.write(ContractDocuments.REQUEST_EXAMPLE, json);
        }
    }

    /**
     * Should keep the committed request example in line with the serializer and the schema.
     */
    @Test
    void requestExampleMatchesTheSerializer() {
        JsonNode example = ContractDocuments.readJson(ContractDocuments.REQUEST_EXAMPLE);

        assertTrue(ContractDocuments.validate(ContractDocuments.REQUEST_SCHEMA, example).isEmpty());
        assertEquals(ContractDocuments.parse(this.serializeRequest()), example,
                "Regenerate it with -D" + ContractDocuments.REGENERATE_PROPERTY + "=true");
    }

    /**
     * Should store the solution the algorithm produced for the request example.
     */
    @Test
    void solutionExampleFollowsTheSchemaAndIsStored() {
        JsonNode solution = ContractDocuments.readJson(ContractDocuments.SOLUTION_EXAMPLE);
        Set<String> errors = ContractDocuments.validate(ContractDocuments.SOLUTION_SCHEMA, solution);
        assertTrue(errors.isEmpty(), errors.toString());
        InMemoryFacilityRepository facilityRepository = new InMemoryFacilityRepository();
        InMemoryVehicleRepository vehicleRepository = new InMemoryVehicleRepository();
        InMemoryContainerRepository containerRepository = new InMemoryContainerRepository();
        InMemoryServiceAssignmentRepository serviceAssignmentRepository = new InMemoryServiceAssignmentRepository();
        TestInMemoryDailyPlanRepository dailyPlanRepository = new TestInMemoryDailyPlanRepository();
        InMemoryContainerDailyStateRepository containerDailyStateRepository = new InMemoryContainerDailyStateRepository();
        facilityRepository.save(this.facilityNorth);
        facilityRepository.save(this.facilitySouth);
        vehicleRepository.save(this.vehicleNorth);
        vehicleRepository.save(this.vehicleSouth);
        this.containers.forEach(containerRepository::save);
        PersistAlgorithmExecutionResultService service = new PersistAlgorithmExecutionResultService(
                new InMemoryInfrastructurePlanRepository(), serviceAssignmentRepository, dailyPlanRepository,
                containerDailyStateRepository, facilityRepository, containerRepository, vehicleRepository);

        InfrastructurePlan plan = service.persist(new AlgorithmJsonPayload(solution.toString()),
                new NumberOfDays(DAYS), new AveragePickupTimeMinutes(PICKUP_MINUTES), null, null);

        assertEquals(InfrastructurePlanValidityState.VALID, plan.getValidityState());
        assertFalse(plan.getServiceAssignments().isEmpty());
        assertEquals(solution.path(FIELD_DAILY_PLANS).size(), plan.getDailyPlanIds().size());
        assertEquals(solution.path(FIELD_CONTAINER_STATES).size(), plan.getContainerDailyStates().size());
    }

    private String serializeRequest() {
        AlgorithmExecutionResult result = new AlgorithmExecutionResult(
                List.of(new ResolvedFacilityVehiclesSelection(this.facilityNorth, List.of(this.vehicleNorth)),
                        new ResolvedFacilityVehiclesSelection(this.facilitySouth, List.of(this.vehicleSouth))),
                this.containers,
                new NumberOfDays(DAYS),
                new AveragePickupTimeMinutes(PICKUP_MINUTES),
                new CollectionStartTime(LocalTime.of(START_HOUR, START_MINUTE)),
                new AverageTransferTimeMinutes(TRANSFER_MINUTES),
                new GreedyWeights(DISTANCE_WEIGHT, FILL_WEIGHT));
        JacksonAlgorithmExecutionPayloadSerializer serializer = new JacksonAlgorithmExecutionPayloadSerializer(
                new RestConfiguration().objectMapper(Jackson2ObjectMapperBuilder.json()));
        return serializer.serialize(
                result, new MaximumBudget(BUDGET, CURRENCY), new MaxDailyDistanceKilometers(MAX_DAILY_DISTANCE_KILOMETERS))
                .getJson();
    }

    private static Facility facility(UUID id, String name, double latitude, double longitude, String address) {
        return new Facility(id, new Name(name), FacilityType.TRANSFER_STATION,
                new Location(latitude, longitude, address, GIS_PREFIX + name),
                new StorageCapacityKilograms(STORAGE_KILOGRAMS),
                new ProcessingCapacityKilogramsPerDay(PROCESSING_KILOGRAMS_PER_DAY),
                new UnloadingTime(UNLOADING_MINUTES), new OpeningFixedCost(OPENING_COST), FacilityStatus.OPEN,
                new DailyWasteDemandLitersPerDay(EMPTY_FILLING));
    }

    private static Vehicle vehicle(UUID id, String name) {
        return new Vehicle(id, new Name(name), VehicleType.COLLECTION_TRUCK, new VehicleCapacityKilograms(VEHICLE_KILOGRAMS),
                new VehicleCapacityLiters(VEHICLE_LITERS), new TransportationVariableCost(COST_PER_KILOMETER));
    }

    private static Container container(UUID id, String name, double latitude, double longitude, int index) {
        return new Container(id, new Name(name), new Location(latitude, longitude, CONTAINER_ADDRESS + ADDRESS_SEPARATOR + index,
                GIS_PREFIX + index), WasteType.ORGANIC, new ContainerCapacityLiters(CONTAINER_LITERS),
                new DailyWasteDemandLitersPerDay(DEMAND_LITERS_PER_DAY), ServiceZone.DISTRICT);
    }
}
