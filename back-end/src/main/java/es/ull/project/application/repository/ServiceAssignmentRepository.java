package es.ull.project.application.repository;

import es.ull.project.domain.entity.ServiceAssignment;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Repository interface for ServiceAssignment entities.
 *
 * Defines persistence operations for service assignments used by
 * application services without exposing storage details.
 */
public interface ServiceAssignmentRepository {

    /**
     * Delete a service assignment.
     *
     * @param entity ServiceAssignment to delete
     */
    public abstract void delete(ServiceAssignment entity);

    /**
     * Fetch all service assignments.
     *
     * @return list of service assignments
     */
    public abstract List<ServiceAssignment> fetchAll();

    /**
     * Find all service assignments (alias used by some services).
     *
     * @return list of service assignments
     */
    public abstract List<ServiceAssignment> findAll();

    /**
     * Save or update a service assignment.
     *
     * @param entity ServiceAssignment to persist
     * @return persisted ServiceAssignment
     */
    public abstract ServiceAssignment save(ServiceAssignment entity);

    /**
     * Persists every service assignment in the given order. Adapters that can write several documents
     * in one request should override this default, which calls {@link #save(ServiceAssignment)} once
     * per entity.
     *
     * @param entities service assignments to persist (null entries are ignored)
     * @return the persisted service assignments, in the given order
     */
    public default List<ServiceAssignment> saveAll(Collection<ServiceAssignment> entities) {
        List<ServiceAssignment> saved = new ArrayList<>();
        if (entities == null) {
            return saved;
        }
        for (ServiceAssignment entity : entities) {
            if (entity != null) {
                saved.add(this.save(entity));
            }
        }
        return saved;
    }

    /**
     * Find a service assignment by UUID.
     *
     * @param id assignment UUID
     * @return optional with the assignment if found
     */
    public abstract Optional<ServiceAssignment> findById(UUID id);

    /**
     * Finds all service assignments linked to the given infrastructure plan.
     *
     * @param infrastructurePlanId parent plan id
     * @return matching assignments, empty if id is null
     */
    List<ServiceAssignment> findByInfrastructurePlanId(UUID infrastructurePlanId);
}
