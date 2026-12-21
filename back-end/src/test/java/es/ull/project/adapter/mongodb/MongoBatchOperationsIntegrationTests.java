package es.ull.project.adapter.mongodb;

import com.mongodb.ConnectionString;
import es.ull.project.adapter.mongodb.repository.ContainerDailyStateMongoRepository;
import es.ull.project.adapter.mongodb.repository.ContainerMongoRepository;
import es.ull.project.adapter.mongodb.repository.DailyPlanMongoRepository;
import es.ull.project.adapter.mongodb.repository.FacilityMongoRepository;
import es.ull.project.adapter.mongodb.repository.ServiceAssignmentMongoRepository;
import es.ull.project.adapter.mongodb.repository.VehicleMongoRepository;
import es.ull.project.application.repository.ContainerDailyStateRepository;
import es.ull.project.application.repository.ContainerRepository;
import es.ull.project.application.repository.DailyPlanRepository;
import es.ull.project.application.repository.FacilityRepository;
import es.ull.project.application.repository.ServiceAssignmentRepository;
import es.ull.project.application.repository.VehicleRepository;
import es.ull.project.domain.entity.Container;
import es.ull.project.domain.entity.ContainerDailyState;
import es.ull.project.domain.entity.DailyPlan;
import es.ull.project.domain.entity.Facility;
import es.ull.project.domain.entity.InfrastructurePlan;
import es.ull.project.domain.entity.ServiceAssignment;
import es.ull.project.domain.entity.Stop;
import es.ull.project.domain.entity.Vehicle;
import es.ull.project.domain.enumerate.ContainerStatus;
import es.ull.project.domain.enumerate.FacilityStatus;
import es.ull.project.domain.enumerate.FacilityType;
import es.ull.project.domain.enumerate.InfrastructurePlanExecutionState;
import es.ull.project.domain.enumerate.InfrastructurePlanValidityState;
import es.ull.project.domain.enumerate.ServiceZone;
import es.ull.project.domain.enumerate.StopType;
import es.ull.project.domain.enumerate.VehicleType;
import es.ull.project.domain.enumerate.WasteType;
import es.ull.project.domain.valueobject.capacity.CollectedVolumeLiters;
import es.ull.project.domain.valueobject.capacity.CollectedWeightKilograms;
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
import es.ull.project.domain.valueobject.location.Distance;
import es.ull.project.domain.valueobject.location.Location;
import es.ull.project.domain.valueobject.name.Name;
import es.ull.project.domain.valueobject.route.RouteSequence;
import es.ull.project.domain.valueobject.time.PlanDay;
import es.ull.project.domain.valueobject.time.PlanningPeriod;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.bson.Document;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.test.context.ActiveProfiles;

/**
 * Integration tests of the batched MongoDB operations against a real MongoDB.
 *
 * <p>They check that {@code saveAll} stores exactly the document that {@code save} stores
 * (so the custom writing converters are applied), that it replaces instead of duplicating
 * and that {@code findAllById} reads through the custom reading converters. They are skipped
 * when the MongoDB of {@code spring.data.mongodb.uri} is not reachable (override it with
 * {@code -Dspring.data.mongodb.uri=...}, e.g. port 27018 for the Docker stack).
 */
@SpringBootTest
@ActiveProfiles("test")
class MongoBatchOperationsIntegrationTests {

    private static final int CONNECT_TIMEOUT_MILLIS = 500;
    private static final int DEFAULT_MONGO_PORT = 27017;
    private static final String HOST_PORT_SEPARATOR = ":";
    private static final String MONGO_NOT_REACHABLE = "MongoDB not reachable at ";
    private static final String NAME_PREFIX = "batch-it-";
    private static final String ADDRESS = "Calle Integracion 1";
    private static final String GIS_REFERENCE = "GIS-BATCH-IT";
    private static final String PERIOD_VALUE = "2026";
    private static final String COLLECTION_FACILITIES = "facilities";
    private static final String COLLECTION_VEHICLES = "vehicles";
    private static final double LATITUDE = 28.47;
    private static final double LONGITUDE = -16.25;
    private static final double CAPACITY = 1000.0;
    private static final double DEMAND = 100.0;
    private static final double COST = 0.03;
    private static final double BUDGET = 1000.0;
    private static final int UNLOADING_MINUTES = 10;
    private static final int VEHICLE_CAPACITY = 88;
    private static final LocalDate SERVICE_DATE = LocalDate.of(2026, 12, 21);
    private static final LocalTime COLLECTED_AT = LocalTime.of(8, 30);

    @Value("${spring.data.mongodb.uri}")
    private String mongoUri;

    @Autowired
    private MongoTemplate mongoTemplate;

    @Autowired
    private ContainerRepository containerRepository;

    @Autowired
    private FacilityRepository facilityRepository;

    @Autowired
    private VehicleRepository vehicleRepository;

    @Autowired
    private ContainerDailyStateRepository containerDailyStateRepository;

    @Autowired
    private DailyPlanRepository dailyPlanRepository;

    @Autowired
    private ServiceAssignmentRepository serviceAssignmentRepository;

    private final Map<String, List<UUID>> createdIds = new HashMap<>();

    private Facility facility;
    private Vehicle vehicle;
    private List<Container> containers;
    private InfrastructurePlan plan;

    /**
     * Skips the test when MongoDB is not reachable and stores the master entities.
     */
    @BeforeEach
    void setUp() {
        Assumptions.assumeTrue(this.isMongoReachable(), MONGO_NOT_REACHABLE + this.mongoUri);
        this.facility = new Facility(
                new Name(NAME_PREFIX + COLLECTION_FACILITIES),
                FacilityType.TRANSFER_STATION,
                new Location(LATITUDE, LONGITUDE, ADDRESS, GIS_REFERENCE),
                new StorageCapacityKilograms(CAPACITY),
                new ProcessingCapacityKilogramsPerDay(CAPACITY),
                new UnloadingTime(UNLOADING_MINUTES),
                new OpeningFixedCost(DEMAND),
                FacilityStatus.OPEN);
        this.vehicle = new Vehicle(
                new Name(NAME_PREFIX + COLLECTION_VEHICLES),
                VehicleType.COLLECTION_TRUCK,
                new VehicleCapacityKilograms(VEHICLE_CAPACITY),
                new VehicleCapacityLiters(VEHICLE_CAPACITY),
                new TransportationVariableCost(COST));
        this.containers = List.of(this.container(1), this.container(2), this.container(3));
        this.facilityRepository.save(this.facility);
        this.vehicleRepository.save(this.vehicle);
        this.containers.forEach(this.containerRepository::save);
        this.track(FacilityMongoRepository.COLLECTION_NAME, List.of(this.facility.getId()));
        this.track(VehicleMongoRepository.COLLECTION_NAME, List.of(this.vehicle.getId()));
        this.track(ContainerMongoRepository.COLLECTION_NAME, this.ids(this.containers, Container::getId));
        this.plan = new InfrastructurePlan(
                new PlanningPeriod(PERIOD_VALUE),
                null,
                new MaximumBudget(BUDGET),
                null,
                null,
                null,
                InfrastructurePlanValidityState.VALID,
                InfrastructurePlanExecutionState.COMPLETED);
    }

    /**
     * Removes every document created by the test.
     */
    @AfterEach
    void tearDown() {
        this.createdIds.forEach((collection, ids) -> this.mongoTemplate.remove(
                new Query(Criteria.where(MongoFields.ID).in(ids)), collection));
        this.createdIds.clear();
    }

    /**
     * Verifies that findAllById reads existing entities with the custom converters and
     * ignores missing identifiers, duplicates and nulls.
     */
    @Test
    void findAllByIdReadsExistingEntitiesOnly() {
        List<UUID> requested = new ArrayList<>(this.ids(this.containers, Container::getId));
        requested.add(this.containers.get(0).getId());
        requested.add(UUID.randomUUID());
        requested.add(null);
        List<Container> found = this.containerRepository.findAllById(requested);
        assertEquals(Set.copyOf(this.ids(this.containers, Container::getId)),
                Set.copyOf(this.ids(found, Container::getId)));
        assertEquals(this.containers.get(0).getName(), found.stream()
                .filter(container -> container.getId().equals(this.containers.get(0).getId()))
                .findFirst().orElseThrow().getName());
        assertEquals(this.facility.getId(),
                this.facilityRepository.findAllById(List.of(this.facility.getId())).get(0).getId());
        assertEquals(this.vehicle.getId(),
                this.vehicleRepository.findAllById(List.of(this.vehicle.getId())).get(0).getId());
    }

    /**
     * Verifies that saveAll of container daily states stores the same documents as save
     * and replaces them when called again.
     */
    @Test
    void containerDailyStatesSaveAllMatchesSaveAndUpserts() {
        List<ContainerDailyState> states = List.of(this.dailyState(0), this.dailyState(1), this.dailyState(2));
        this.assertSaveAllMatchesSave(
                ContainerDailyStateMongoRepository.COLLECTION_NAME,
                states,
                ContainerDailyState::getId,
                this.containerDailyStateRepository::save,
                this.containerDailyStateRepository::saveAll);
        assertEquals(states.size(),
                this.containerDailyStateRepository.findByInfrastructurePlanId(this.plan.getId()).size());
    }

    /**
     * Verifies that saveAll of daily plans (with stops) stores the same documents as save
     * and replaces them when called again.
     */
    @Test
    void dailyPlansSaveAllMatchesSaveAndUpserts() {
        List<DailyPlan> dailyPlans = List.of(this.dailyPlan(1), this.dailyPlan(2));
        this.assertSaveAllMatchesSave(
                DailyPlanMongoRepository.COLLECTION_NAME,
                dailyPlans,
                DailyPlan::getId,
                this.dailyPlanRepository::save,
                this.dailyPlanRepository::saveAll);
        List<DailyPlan> read = this.dailyPlanRepository.findByInfrastructurePlanId(this.plan.getId());
        assertEquals(dailyPlans.size(), read.size());
        assertEquals(this.containers.size() + 1, read.get(0).getStops().size());
    }

    /**
     * Verifies that saveAll of service assignments stores the same documents as save
     * and replaces them when called again.
     */
    @Test
    void serviceAssignmentsSaveAllMatchesSaveAndUpserts() {
        List<ServiceAssignment> assignments = List.of(
                new ServiceAssignment(this.plan, this.facility, this.containers),
                new ServiceAssignment(this.plan, this.facility, this.containers.subList(0, 1)));
        this.assertSaveAllMatchesSave(
                ServiceAssignmentMongoRepository.COLLECTION_NAME,
                assignments,
                ServiceAssignment::getId,
                this.serviceAssignmentRepository::save,
                this.serviceAssignmentRepository::saveAll);
        List<ServiceAssignment> read = this.serviceAssignmentRepository.findByInfrastructurePlanId(this.plan.getId());
        assertEquals(assignments.size(), read.size());
    }

    /**
     * Stores the entities one by one with save, keeps the raw documents, deletes them, stores
     * them again with saveAll (twice) and checks that the raw documents are identical and
     * not duplicated.
     *
     * @param <T>        entity type
     * @param collection collection name
     * @param entities   entities to store
     * @param idOf       identifier extractor
     * @param save       single save
     * @param saveAll    batched save
     */
    private <T> void assertSaveAllMatchesSave(
            String collection,
            List<T> entities,
            Function<T, UUID> idOf,
            Function<T, T> save,
            Function<Collection<T>, List<T>> saveAll) {
        List<UUID> ids = this.ids(entities, idOf);
        this.track(collection, ids);
        entities.forEach(save::apply);
        Map<UUID, Document> savedOneByOne = this.rawDocuments(collection, ids);
        assertEquals(entities.size(), savedOneByOne.size());
        this.mongoTemplate.remove(new Query(Criteria.where(MongoFields.ID).in(ids)), collection);
        assertEquals(0, this.rawDocuments(collection, ids).size());
        List<T> withNull = new ArrayList<>(entities);
        withNull.add(null);
        assertEquals(entities.size(), saveAll.apply(withNull).size());
        assertEquals(savedOneByOne, this.rawDocuments(collection, ids));
        saveAll.apply(entities);
        assertEquals(savedOneByOne, this.rawDocuments(collection, ids));
    }

    /**
     * Reads raw documents by identifier.
     *
     * @param collection collection name
     * @param ids        identifiers
     * @return raw documents indexed by identifier
     */
    private Map<UUID, Document> rawDocuments(String collection, List<UUID> ids) {
        List<Document> documents = this.mongoTemplate.find(
                new Query(Criteria.where(MongoFields.ID).in(ids)), Document.class, collection);
        documents.forEach(document -> assertNotNull(document.get(MongoFields.ID)));
        return documents.stream().collect(Collectors.toMap(
                document -> (UUID) document.get(MongoFields.ID), Function.identity()));
    }

    /**
     * Registers created identifiers for cleanup.
     *
     * @param collection collection name
     * @param ids        identifiers
     */
    private void track(String collection, List<UUID> ids) {
        this.createdIds.computeIfAbsent(collection, key -> new ArrayList<>()).addAll(ids);
    }

    /**
     * Maps entities to their identifiers.
     *
     * @param <T>      entity type
     * @param entities entities
     * @param idOf     identifier extractor
     * @return identifiers in order
     */
    private <T> List<UUID> ids(List<T> entities, Function<T, UUID> idOf) {
        return entities.stream().map(idOf).toList();
    }

    /**
     * Builds a container fixture.
     *
     * @param index distinguishes fixtures
     * @return container
     */
    private Container container(int index) {
        return new Container(
                new Name(NAME_PREFIX + index),
                new Location(LATITUDE + index, LONGITUDE, ADDRESS, GIS_REFERENCE),
                WasteType.ORGANIC,
                new ContainerCapacityLiters(CAPACITY),
                new DailyWasteDemandLitersPerDay(DEMAND),
                ServiceZone.DISTRICT);
    }

    /**
     * Builds a container daily state fixture.
     *
     * @param index container index (also used for the plan day)
     * @return container daily state
     */
    private ContainerDailyState dailyState(int index) {
        return new ContainerDailyState(
                this.plan,
                this.containers.get(index),
                new PlanDay(index + 1),
                CollectedVolumeLiters.fromLiters(DEMAND * (index + 1)),
                new ContainerCapacityLiters(CAPACITY),
                new DailyWasteDemandLitersPerDay(DEMAND),
                index == 0 ? ContainerStatus.CORRECT : ContainerStatus.OVERFLOWED,
                index == 0 ? null : CollectedVolumeLiters.fromLiters(DEMAND),
                index == 0 ? null : COLLECTED_AT);
    }

    /**
     * Builds a daily plan fixture with one stop per container and a final facility stop.
     *
     * @param day plan day
     * @return daily plan
     */
    private DailyPlan dailyPlan(int day) {
        DailyPlan dailyPlan = new DailyPlan(this.plan, this.facility, SERVICE_DATE.plusDays(day), new PlanDay(day), this.vehicle);
        dailyPlan.updateRouteMetrics(
                CollectedWeightKilograms.fromKilograms(DEMAND),
                CollectedVolumeLiters.fromLiters(DEMAND),
                Distance.fromMeters(CAPACITY));
        int sequence = 1;
        for (Container container : this.containers) {
            dailyPlan.addStop(this.stop(sequence++, StopType.CONTAINER, container));
        }
        dailyPlan.addStop(this.stop(sequence, StopType.FACILITY, null));
        return dailyPlan;
    }

    /**
     * Builds a stop fixture.
     *
     * @param sequence  route sequence
     * @param type      stop type
     * @param container container, or null for a facility stop
     * @return stop
     */
    private Stop stop(int sequence, StopType type, Container container) {
        return new Stop(
                RouteSequence.of(sequence),
                type,
                container,
                CollectedWeightKilograms.fromKilograms(DEMAND),
                CollectedVolumeLiters.fromLiters(DEMAND),
                Distance.fromMeters(DEMAND),
                Distance.fromMeters(DEMAND * sequence),
                null,
                null,
                COLLECTED_AT.plusMinutes(sequence));
    }

    /**
     * Checks with a short TCP connect that the configured MongoDB host is listening.
     *
     * @return true when the first host of the connection string accepts connections
     */
    private boolean isMongoReachable() {
        String hostAndPort = new ConnectionString(this.mongoUri).getHosts().get(0);
        String[] parts = hostAndPort.split(HOST_PORT_SEPARATOR);
        int port = parts.length > 1 ? Integer.parseInt(parts[1]) : DEFAULT_MONGO_PORT;
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(parts[0], port), CONNECT_TIMEOUT_MILLIS);
            return true;
        } catch (IOException ex) {
            return false;
        }
    }
}
