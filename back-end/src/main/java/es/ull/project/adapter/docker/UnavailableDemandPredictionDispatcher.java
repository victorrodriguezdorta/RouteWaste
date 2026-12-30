package es.ull.project.adapter.docker;

import es.ull.project.application.repository.demand.DemandPredictionDispatcher;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTicket;
import es.ull.project.application.usecase.demand.DemandPredictionRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Demand prediction dispatcher of the Docker runner, which has no message broker: the demand
 * workers only listen on RabbitMQ, so an execution that asks for a demand prediction is rejected
 * (its plan fails and the request is answered with 503).
 */
@Component
@ConditionalOnProperty(prefix = "algorithm", name = "runner", havingValue = "docker")
public class UnavailableDemandPredictionDispatcher implements DemandPredictionDispatcher {

    /** Reason of the rejection. */
    public static final String ERR_UNAVAILABLE =
            "Daily demand prediction needs the RabbitMQ runner (algorithm.runner=rabbitmq)";

    /**
     * Rejects the prediction.
     *
     * @param ticket  execution identity and timeline
     * @param request containers and prediction parameters
     * @throws IllegalStateException always
     */
    @Override
    public void dispatch(AlgorithmExecutionTicket ticket, DemandPredictionRequest request) {
        throw new IllegalStateException(ERR_UNAVAILABLE);
    }
}
