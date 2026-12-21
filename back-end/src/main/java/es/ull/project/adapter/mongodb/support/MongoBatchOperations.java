package es.ull.project.adapter.mongodb.support;

import es.ull.project.adapter.mongodb.MongoFields;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.BulkOperations.BulkMode;
import org.springframework.data.mongodb.core.FindAndReplaceOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;

/**
 * Batched MongoDB reads and writes used to avoid one round trip per document.
 *
 * <p>Reads use a single {@code $in} query on {@code _id}. Writes use one ordered
 * {@code bulkWrite} of {@code replaceOne} operations with {@code upsert}, which is
 * exactly what {@link MongoTemplate#save(Object, String)} sends for each entity
 * (same filter, same document produced by the registered writing converters, same
 * insert-or-replace semantics and same stop-at-first-error order), but in one command.
 */
public final class MongoBatchOperations {

    private static final String UTILITY_CLASS_MESSAGE = "This is a utility class and cannot be instantiated.";

    /**
     * Prevents instantiation of this utility class.
     */
    private MongoBatchOperations() {
        throw new UnsupportedOperationException(UTILITY_CLASS_MESSAGE);
    }

    /**
     * Finds every document whose identifier is in the given collection with a single query.
     * Null identifiers are ignored and duplicates are queried once; identifiers that do not
     * exist are simply absent from the result.
     *
     * @param <T>            entity type
     * @param mongoTemplate  Mongo template
     * @param entityClass    entity class used to read the documents
     * @param collectionName collection name
     * @param ids            identifiers to look up (may be null or empty)
     * @return the entities found, in no particular order
     */
    public static <T> List<T> findAllById(
            MongoTemplate mongoTemplate,
            Class<T> entityClass,
            String collectionName,
            Collection<UUID> ids) {
        Set<UUID> distinctIds = distinctNonNull(ids);
        if (distinctIds.isEmpty()) {
            return List.of();
        }
        Query query = new Query(Criteria.where(MongoFields.ID).in(distinctIds));
        return mongoTemplate.find(query, entityClass, collectionName);
    }

    /**
     * Inserts or replaces every entity by identifier with a single ordered bulk write.
     * Null entities are ignored.
     *
     * @param <T>            entity type
     * @param mongoTemplate  Mongo template
     * @param entityClass    entity class used to map the documents
     * @param collectionName collection name
     * @param entities       entities to persist (may be null or empty)
     * @param idExtractor    function returning the identifier of an entity
     * @return the persisted entities, in the given order
     */
    public static <T> List<T> upsertAll(
            MongoTemplate mongoTemplate,
            Class<T> entityClass,
            String collectionName,
            Collection<T> entities,
            Function<T, UUID> idExtractor) {
        if (entities == null) {
            return List.of();
        }
        List<T> toSave = entities.stream().filter(Objects::nonNull).toList();
        if (toSave.isEmpty()) {
            return toSave;
        }
        BulkOperations bulkOperations = mongoTemplate.bulkOps(BulkMode.ORDERED, entityClass, collectionName);
        FindAndReplaceOptions upsert = FindAndReplaceOptions.options().upsert();
        for (T entity : toSave) {
            Query byId = new Query(Criteria.where(MongoFields.ID).is(idExtractor.apply(entity)));
            bulkOperations.replaceOne(byId, entity, upsert);
        }
        bulkOperations.execute();
        return toSave;
    }

    /**
     * Removes nulls and duplicates from a collection of identifiers.
     *
     * @param ids identifiers (may be null)
     * @return distinct, non-null identifiers
     */
    private static Set<UUID> distinctNonNull(Collection<UUID> ids) {
        Set<UUID> distinctIds = new LinkedHashSet<>();
        if (ids != null) {
            ids.stream().filter(Objects::nonNull).forEach(distinctIds::add);
        }
        return distinctIds;
    }
}
