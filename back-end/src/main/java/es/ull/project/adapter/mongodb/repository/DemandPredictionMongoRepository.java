package es.ull.project.adapter.mongodb.repository;

import es.ull.project.adapter.mongodb.MongoFields;
import es.ull.project.application.repository.demand.DemandPredictionRepository;
import es.ull.project.domain.entity.DemandPrediction;
import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import es.ull.project.domain.valueobject.demand.ContainerDemandUpdate;
import es.ull.project.domain.valueobject.demand.DailyWasteDemandLitersPerDay;
import es.ull.project.domain.valueobject.time.ExecutedAt;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.bson.Document;
import org.springframework.context.annotation.Profile;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;

/**
 * MongoDB repository of demand predictions (collection {@value #COLLECTION_NAME}), one document per
 * infrastructure plan identified by the plan id. The prediction document of the demand worker is
 * stored as a JSON string: it is only read back whole, to draw it.
 */
@Repository
@Profile("!memory")
public class DemandPredictionMongoRepository implements DemandPredictionRepository {

    /** Collection of the predictions. */
    public static final String COLLECTION_NAME = "demandpredictions";

    static final String FIELD_PREDICTED_AT = "predictedAt";
    static final String FIELD_RESULT = "result";
    static final String FIELD_CONTAINER_UPDATES = "containerUpdates";
    static final String FIELD_CONTAINER_ID = "containerId";
    static final String FIELD_PREVIOUS = "previousLitersPerDay";
    static final String FIELD_PREDICTED = "predictedLitersPerDay";
    static final String FIELD_OUT_OF_COVERAGE = "outOfCoverage";

    private final MongoTemplate mongoTemplate;

    /**
     * Creates the repository.
     *
     * @param mongoTemplate MongoDB access
     */
    public DemandPredictionMongoRepository(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    /**
     * Stores a prediction, replacing the one of the same plan.
     *
     * @param prediction prediction to store
     * @return stored prediction
     */
    @Override
    public DemandPrediction save(DemandPrediction prediction) {
        List<Document> updates = new ArrayList<>();
        for (ContainerDemandUpdate update : prediction.getContainerUpdates()) {
            updates.add(new Document(FIELD_CONTAINER_ID, update.getContainerId().toString())
                    .append(FIELD_PREVIOUS, update.getPreviousDemand().getLitersPerDay())
                    .append(FIELD_PREDICTED, update.getPredictedDemand().getLitersPerDay())
                    .append(FIELD_OUT_OF_COVERAGE, update.isOutOfCoverage()));
        }
        Document document = new Document(MongoFields.ID, prediction.getInfrastructurePlanId().toString())
                .append(FIELD_PREDICTED_AT, prediction.getPredictedAt().getTimestamp())
                .append(FIELD_RESULT, prediction.getResult().getJson())
                .append(FIELD_CONTAINER_UPDATES, updates);
        this.mongoTemplate.save(document, COLLECTION_NAME);
        return prediction;
    }

    /**
     * Returns the prediction of a plan.
     *
     * @param infrastructurePlanId plan identifier
     * @return prediction, or empty
     */
    @Override
    public Optional<DemandPrediction> findByInfrastructurePlanId(UUID infrastructurePlanId) {
        Document document = this.mongoTemplate.findOne(this.byPlan(infrastructurePlanId), Document.class, COLLECTION_NAME);
        if (document == null) {
            return Optional.empty();
        }
        List<ContainerDemandUpdate> updates = new ArrayList<>();
        for (Document update : document.getList(FIELD_CONTAINER_UPDATES, Document.class, List.of())) {
            updates.add(new ContainerDemandUpdate(
                    UUID.fromString(update.getString(FIELD_CONTAINER_ID)),
                    new DailyWasteDemandLitersPerDay(update.get(FIELD_PREVIOUS, Number.class).doubleValue()),
                    new DailyWasteDemandLitersPerDay(update.get(FIELD_PREDICTED, Number.class).doubleValue()),
                    Boolean.TRUE.equals(update.getBoolean(FIELD_OUT_OF_COVERAGE))));
        }
        return Optional.of(new DemandPrediction(
                infrastructurePlanId,
                new ExecutedAt(document.getString(FIELD_PREDICTED_AT)),
                new AlgorithmJsonPayload(document.getString(FIELD_RESULT)),
                updates));
    }

    /**
     * Deletes the prediction of a plan, if any.
     *
     * @param infrastructurePlanId plan identifier
     */
    @Override
    public void deleteByInfrastructurePlanId(UUID infrastructurePlanId) {
        this.mongoTemplate.remove(this.byPlan(infrastructurePlanId), COLLECTION_NAME);
    }

    private Query byPlan(UUID infrastructurePlanId) {
        return new Query(Criteria.where(MongoFields.ID).is(infrastructurePlanId.toString()));
    }
}
