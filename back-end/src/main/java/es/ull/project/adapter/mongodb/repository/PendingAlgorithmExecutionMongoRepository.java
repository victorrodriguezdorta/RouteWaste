package es.ull.project.adapter.mongodb.repository;

import es.ull.project.adapter.mongodb.MongoFields;
import es.ull.project.application.repository.algorithm.PendingAlgorithmExecutionRepository;
import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import java.time.Clock;
import java.time.Duration;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;

/**
 * MongoDB repository of the algorithm inputs waiting for a demand prediction (collection
 * {@value #COLLECTION_NAME}), one document per plan. A TTL index removes the inputs whose
 * prediction never arrived after {@link #EXPIRATION} (the plan was already failed by the watchdog).
 */
@Repository
@Profile("!memory")
public class PendingAlgorithmExecutionMongoRepository implements PendingAlgorithmExecutionRepository {

    /** Collection of the pending inputs. */
    public static final String COLLECTION_NAME = "pendingalgorithmexecutions";
    /** Time after which a pending input is removed by MongoDB. */
    public static final Duration EXPIRATION = Duration.ofDays(1);

    static final String FIELD_PAYLOAD = "payload";
    static final String FIELD_CREATED_AT = "createdAt";

    private static final Logger logger = LoggerFactory.getLogger(PendingAlgorithmExecutionMongoRepository.class);

    private final MongoTemplate mongoTemplate;
    private final Clock clock;
    private volatile boolean expirationIndexEnsured;

    /**
     * Creates the repository.
     *
     * @param mongoTemplate MongoDB access
     */
    public PendingAlgorithmExecutionMongoRepository(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
        this.clock = Clock.systemUTC();
    }

    /**
     * Stores the algorithm input of a plan, replacing the previous one.
     *
     * @param infrastructurePlanId plan identifier
     * @param payload              algorithm input JSON
     */
    @Override
    public void save(UUID infrastructurePlanId, AlgorithmJsonPayload payload) {
        this.ensureExpirationIndex();
        Document document = new Document(MongoFields.ID, infrastructurePlanId.toString())
                .append(FIELD_PAYLOAD, payload.getJson())
                .append(FIELD_CREATED_AT, Date.from(this.clock.instant()));
        this.mongoTemplate.save(document, COLLECTION_NAME);
    }

    /**
     * Returns the algorithm input stored for a plan.
     *
     * @param infrastructurePlanId plan identifier
     * @return algorithm input, or empty
     */
    @Override
    public Optional<AlgorithmJsonPayload> findByInfrastructurePlanId(UUID infrastructurePlanId) {
        Document document = this.mongoTemplate.findOne(this.byPlan(infrastructurePlanId), Document.class, COLLECTION_NAME);
        return document == null ? Optional.empty() : Optional.of(new AlgorithmJsonPayload(document.getString(FIELD_PAYLOAD)));
    }

    /**
     * Deletes the algorithm input stored for a plan, if any.
     *
     * @param infrastructurePlanId plan identifier
     */
    @Override
    public void deleteByInfrastructurePlanId(UUID infrastructurePlanId) {
        this.mongoTemplate.remove(this.byPlan(infrastructurePlanId), COLLECTION_NAME);
    }

    /**
     * Creates the TTL index the first time an input is stored. A failure is only logged: the index
     * just cleans up orphan inputs.
     */
    private void ensureExpirationIndex() {
        if (this.expirationIndexEnsured) {
            return;
        }
        try {
            this.mongoTemplate.indexOps(COLLECTION_NAME)
                    .ensureIndex(new Index().on(FIELD_CREATED_AT, Sort.Direction.ASC).expire(EXPIRATION));
            this.expirationIndexEnsured = true;
        } catch (RuntimeException exception) {
            logger.warn("Could not create the expiration index of {}: {}", COLLECTION_NAME, exception.getMessage());
        }
    }

    private Query byPlan(UUID infrastructurePlanId) {
        return new Query(Criteria.where(MongoFields.ID).is(infrastructurePlanId.toString()));
    }
}
