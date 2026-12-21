package es.ull.project.application.repository;

import es.ull.project.domain.entity.ContainerDailyState;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Repository abstraction for ContainerDailyState persistence.
 */
public interface ContainerDailyStateRepository {

    /**
     * Persists a container daily state snapshot.
     *
     * @param entity container daily state to persist
     * @return persisted container daily state
     */
    ContainerDailyState save(ContainerDailyState entity);

    /**
     * Persists every container daily state in the given order. Adapters that can write several documents
     * in one request should override this default, which calls {@link #save(ContainerDailyState)} once
     * per entity.
     *
     * @param entities container daily states to persist (null entries are ignored)
     * @return the persisted container daily states, in the given order
     */
    default List<ContainerDailyState> saveAll(Collection<ContainerDailyState> entities) {
        List<ContainerDailyState> saved = new ArrayList<>();
        if (entities == null) {
            return saved;
        }
        for (ContainerDailyState entity : entities) {
            if (entity != null) {
                saved.add(this.save(entity));
            }
        }
        return saved;
    }

    /**
     * Finds a container daily state by identifier.
     *
     * @param id container daily state id
     * @return matching entity, or empty when not found
     */
    Optional<ContainerDailyState> findById(UUID id);

    /**
     * Finds all container daily state snapshots.
     *
     * @return all persisted container daily states
     */
    List<ContainerDailyState> findAll();

    /**
     * Finds container daily state snapshots linked to an infrastructure plan.
     *
     * @param infrastructurePlanId parent plan id
     * @return matching entities, empty if id is null
     */
    List<ContainerDailyState> findByInfrastructurePlanId(UUID infrastructurePlanId);

    /**
     * Deletes a container daily state snapshot.
     *
     * @param entity container daily state to delete
     */
    void delete(ContainerDailyState entity);
}
