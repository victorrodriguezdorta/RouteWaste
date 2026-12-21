package es.ull.project.adapter.mongodb.repository;

import es.ull.project.adapter.mongodb.MongoFields;
import es.ull.project.adapter.mongodb.support.MongoBatchOperations;
import es.ull.project.application.repository.ServiceAssignmentRepository;
import es.ull.project.domain.entity.ServiceAssignment;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;

/**
 * MongoDB implementation of the ServiceAssignmentRepository interface.
 *
 * This class provides concrete implementations for CRUD operations
 * on ServiceAssignment entities using MongoDB as the data store.
 * Active when "memory" profile is NOT enabled (default).
 */
@Repository
@Profile("!memory")
public class ServiceAssignmentMongoRepository implements ServiceAssignmentRepository {

    public static final String COLLECTION_NAME = "serviceassignments";
    private static final String FIELD_ID = "id";

    @Autowired
    private MongoTemplate mongoTemplate;

    /**
     * Delete a service assignment.
     *
     * @param entity ServiceAssignment to delete
     */
    @Override
    public void delete(ServiceAssignment entity) {
        if (entity == null) {
            return;
        }
        this.mongoTemplate.remove(entity, COLLECTION_NAME);
    }

    /**
     * Fetch all service assignments.
     *
     * @return list of service assignments
     */
    @Override
    public List<ServiceAssignment> fetchAll() {
        return this.mongoTemplate.findAll(ServiceAssignment.class, COLLECTION_NAME);
    }

    /**
     * Find all service assignments (alias used by some services).
     *
     * @return list of service assignments
     */
    @Override
    public List<ServiceAssignment> findAll() {
        return this.mongoTemplate.findAll(ServiceAssignment.class, COLLECTION_NAME);
    }

    /**
     * Save or update a service assignment.
     *
     * @param entity ServiceAssignment to persist
     * @return persisted ServiceAssignment
     */
    @Override
    public ServiceAssignment save(ServiceAssignment entity) {
        if (entity == null) {
            return null;
        }
        return this.mongoTemplate.save(entity, COLLECTION_NAME);
    }

    /**
     * Find a service assignment by UUID.
     *
     * @param id assignment UUID
     * @return optional with the assignment if found
     */
    @Override
    public Optional<ServiceAssignment> findById(UUID id) {
        Query query = new Query(Criteria.where(FIELD_ID).is(id));
        ServiceAssignment serviceAssignment = this.mongoTemplate.findOne(query, ServiceAssignment.class, COLLECTION_NAME);
        return Optional.ofNullable(serviceAssignment);
    }

    /**
     * Finds all service assignments for an infrastructure plan.
     *
     * @param infrastructurePlanId parent plan id
     * @return assignments whose {@code infrastructurePlanId} field matches
     */
    @Override
    public List<ServiceAssignment> findByInfrastructurePlanId(UUID infrastructurePlanId) {
        if (infrastructurePlanId == null) {
            return List.of();
        }
        Query query = new Query(Criteria.where(MongoFields.INFRASTRUCTURE_PLAN_ID).is(infrastructurePlanId));
        return this.mongoTemplate.find(query, ServiceAssignment.class, COLLECTION_NAME);
    }

    /**
     * Persists every service assignment with a single ordered bulk write of upserts, equivalent
     * to calling {@link #save(ServiceAssignment)} once per entity.
     *
     * @param entities service assignments to persist (null entries are ignored)
     * @return the persisted service assignments, in the given order
     */
    @Override
    public List<ServiceAssignment> saveAll(Collection<ServiceAssignment> entities) {
        return MongoBatchOperations.upsertAll(
                this.mongoTemplate, ServiceAssignment.class, COLLECTION_NAME, entities, ServiceAssignment::getId);
    }
}
