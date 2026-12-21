package es.ull.project.adapter.mongodb.repository;

import es.ull.project.adapter.mongodb.support.MongoBatchOperations;
import es.ull.project.adapter.mongodb.support.MongoEnumTypeCounts;
import es.ull.project.application.repository.VehicleRepository;
import es.ull.project.application.repository.query.VehicleSearchCriteria;
import es.ull.project.domain.entity.Vehicle;
import es.ull.project.domain.enumerate.VehicleType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Repository;

/**
 * MongoDB implementation of the VehicleRepository interface.
 *
 * This class provides concrete implementations for CRUD operations
 * on Vehicle entities using MongoDB as the data store.
 * Active when "memory" profile is NOT enabled (default).
 */
@Repository
@Profile("!memory")
public class VehicleMongoRepository implements VehicleRepository {

    public static final String COLLECTION_NAME = "vehicles";
    private static final String FIELD_VEHICLE_TYPE = "vehicleType";
    private static final String FIELD_NAME = "name";
    private static final String FIELD_ID = "id";
    private static final String REGEX_CASE_INSENSITIVE = "i";

    @Autowired
    private MongoTemplate mongoTemplate;

    /**
     * Delete a vehicle from the repository.
     *
     * @param entity Vehicle to delete
     */
    @Override
    public void delete(Vehicle entity) {
        if (entity == null) {
            return;
        }
        this.mongoTemplate.remove(entity, COLLECTION_NAME);
    }

    /**
     * Fetch all vehicles (domain naming).
     *
     * @return list of vehicles
     */
    @Override
    public List<Vehicle> fetchAll() {
        return this.mongoTemplate.findAll(Vehicle.class, COLLECTION_NAME);
    }

    /**
     * Find all vehicles (alias expected by some services).
     *
     * @return list of vehicles
     */
    @Override
    public List<Vehicle> findAll() {
        return this.mongoTemplate.findAll(Vehicle.class, COLLECTION_NAME);
    }

    /**
     * Find all vehicles using pagination.
     *
     * @param pageable pagination information
     * @return page of vehicles
     */
    @Override
    public Page<Vehicle> findAll(@NonNull Pageable pageable) {
        Query query = new Query().with(pageable);
        List<Vehicle> vehicles = this.mongoTemplate.find(query, Vehicle.class, COLLECTION_NAME);
        long total = this.mongoTemplate.count(new Query(), Vehicle.class, COLLECTION_NAME);
        return new PageImpl<>(vehicles, pageable, total);
    }

    /**
     * Find vehicles with pagination and an optional type filter.
     *
     * @param pageable    pagination and sort configuration
     * @param vehicleType optional vehicle type filter (null means no filter)
     * @return page of matching vehicles
     */
    @Override
    public Page<Vehicle> findAll(@NonNull Pageable pageable, VehicleType vehicleType) {
        Query dataQuery = new Query();
        Query countQuery = new Query();
        if (vehicleType != null) {
            Criteria criteria = Criteria.where(FIELD_VEHICLE_TYPE).is(vehicleType);
            dataQuery.addCriteria(criteria);
            countQuery.addCriteria(criteria);
        }
        dataQuery.with(pageable);
        List<Vehicle> vehicles = this.mongoTemplate.find(dataQuery, Vehicle.class, COLLECTION_NAME);
        long total = this.mongoTemplate.count(countQuery, Vehicle.class, COLLECTION_NAME);
        return new PageImpl<>(vehicles, pageable, total);
    }

    /**
     * Find vehicles with pagination and search criteria.
     *
     * @param pageable pagination and sort configuration
     * @param criteria search criteria with optional filters
     * @return page of matching vehicles
     */
    @Override
    public Page<Vehicle> findAll(@NonNull Pageable pageable, @NonNull VehicleSearchCriteria criteria) {
        Query dataQuery = new Query();
        Query countQuery = new Query();
        List<Criteria> criterias = buildSearchCriterias(criteria);
        if (!criterias.isEmpty()) {
            Criteria combinedCriteria = new Criteria().andOperator(criterias.toArray(new Criteria[0]));
            dataQuery.addCriteria(combinedCriteria);
            countQuery.addCriteria(combinedCriteria);
        }
        dataQuery.with(pageable);
        List<Vehicle> vehicles = this.mongoTemplate.find(dataQuery, Vehicle.class, COLLECTION_NAME);
        long total = this.mongoTemplate.count(countQuery, Vehicle.class, COLLECTION_NAME);
        return new PageImpl<>(vehicles, pageable, total);
    }

    /**
     * Builds a list of MongoDB Criteria from search criteria.
     * Each non-null filter is converted to a corresponding Criteria object.
     *
     * @param criteria search criteria
     * @return list of Criteria objects
     */
    private List<Criteria> buildSearchCriterias(@NonNull VehicleSearchCriteria criteria) {
        List<Criteria> criterias = new ArrayList<>();
        if (criteria.getVehicleType() != null) {
            criterias.add(Criteria.where(FIELD_VEHICLE_TYPE).is(criteria.getVehicleType()));
        }
        if (criteria.getName() != null) {
            criterias.add(Criteria.where(FIELD_NAME).regex(criteria.getName(), REGEX_CASE_INSENSITIVE));
        }
        return criterias;
    }

    /**
     * Save or update a vehicle.
     *
     * @param entity Vehicle to persist
     * @return persisted Vehicle
     */
    @Override
    public Vehicle save(Vehicle entity) {
        if (entity == null) {
            return null;
        }
        return this.mongoTemplate.save(entity, COLLECTION_NAME);
    }

    /**
     * Find a vehicle by UUID.
     *
     * @param id vehicle UUID
     * @return optional containing the vehicle if found
     */
    @Override
    public Optional<Vehicle> findById(UUID id) {
        Query query = new Query(Criteria.where(FIELD_ID).is(id));
        Vehicle vehicle = this.mongoTemplate.findOne(query, Vehicle.class, COLLECTION_NAME);
        return Optional.ofNullable(vehicle);
    }

    /**
     * Counts all vehicles in the collection.
     *
     * @return total vehicle count
     */
    @Override
    public long count() {
        return MongoEnumTypeCounts.countAll(this.mongoTemplate, Vehicle.class, COLLECTION_NAME);
    }

    /**
     * Counts vehicles grouped by {@link VehicleType}.
     *
     * @return map with every vehicle type and its count
     */
    @Override
    public Map<VehicleType, Long> countByVehicleType() {
        return MongoEnumTypeCounts.countByEnumField(
                this.mongoTemplate,
                Vehicle.class,
                COLLECTION_NAME,
                FIELD_VEHICLE_TYPE,
                VehicleType.class);
    }

    /**
     * Finds every vehicle whose identifier is in the given collection with a single
     * {@code $in} query instead of one query per identifier.
     *
     * @param ids vehicle identifiers (null identifiers are ignored)
     * @return the vehicles found, in no particular order
     */
    @Override
    public List<Vehicle> findAllById(Collection<UUID> ids) {
        return MongoBatchOperations.findAllById(this.mongoTemplate, Vehicle.class, COLLECTION_NAME, ids);
    }
}
