package es.ull.project.application.repository;

import es.ull.project.domain.entity.Container;
import es.ull.project.domain.enumerate.WasteType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.lang.NonNull;

/**
 * Repository interface for the Container aggregate.
 *
 * The repository defines an abstraction for storing and retrieving 
 * Container entities. Use this interface from application services
 * (use cases) to decouple business logic from persistence details.
 */
public interface ContainerRepository {

    /**
     * Delete a container from the repository.
     *
     * @param entity Container to remove
     */
    public abstract void delete(Container entity);

    /**
     * Fetch all containers using the application's preferred naming.
     *
     * @return list of all containers
     */
    public abstract List<Container> fetchAll();

    /**
     * Find all containers (alias commonly used by services).
     *
     * @return list of all containers
     */
    public abstract List<Container> findAll();

    /**
     * Find containers using pagination.
     *
     * @param pageable pagination configuration
     * @return page of containers
     */
    public abstract Page<Container> findAll(@NonNull Pageable pageable);

    /**
     * Find containers using pagination and an optional waste type filter.
     *
     * @param pageable pagination and sort configuration
     * @param wasteType optional waste type to filter by (null means no filter)
     * @return page of matching containers
     */
    public abstract Page<Container> findAll(@NonNull Pageable pageable, WasteType wasteType);

    /**
     * Save or update a container.
     *
     * @param entity Container to persist
     * @return persisted Container instance
     */
    public abstract Container save(Container entity);

    /**
     * Find a container by its identifier.
     *
     * @param id container UUID
     * @return optional containing the container when found
     */
    public abstract Optional<Container> findById(UUID id);

    /**
     * Finds every container whose identifier is in the given collection. Identifiers that
     * do not exist are absent from the result. Adapters that can read several documents
     * in one request should override this default, which calls {@link #findById(UUID)}
     * once per distinct identifier.
     *
     * @param ids container identifiers (null identifiers are ignored)
     * @return the containers found, in no particular order
     */
    public default List<Container> findAllById(Collection<UUID> ids) {
        List<Container> found = new ArrayList<>();
        if (ids == null) {
            return found;
        }
        for (UUID id : new LinkedHashSet<>(ids)) {
            if (id != null) {
                this.findById(id).ifPresent(found::add);
            }
        }
        return found;
    }

    /**
     * Find containers with advanced search criteria and pagination.
     * Supports filtering by multiple attributes dynamically.
     *
     * @param pageable pagination and sort information
     * @param criteria search criteria with optional filters
     * @return page of matching containers
     */
    public abstract Page<Container> findAll(@NonNull Pageable pageable, @NonNull es.ull.project.application.repository.query.ContainerSearchCriteria criteria);

    /**
     * Counts all containers in the repository.
     *
     * @return total container count
     */
    public abstract long count();

    /**
     * Counts containers grouped by {@link WasteType}.
     *
     * @return map with every waste type and its count (zero when none)
     */
    public abstract Map<WasteType, Long> countByWasteType();
}
