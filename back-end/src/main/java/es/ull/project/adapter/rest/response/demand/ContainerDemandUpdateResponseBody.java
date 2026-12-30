package es.ull.project.adapter.rest.response.demand;

/**
 * Daily demand of one container in an execution with demand prediction: the demand of the request
 * (the one of the container, which is never changed) and the predicted one.
 */
public class ContainerDemandUpdateResponseBody {

    /**
     * Container identifier.
     */
    public String containerId;

    /**
     * Daily demand of the container when the execution was requested, in litres per day.
     */
    public double previousDailyDemandLitersPerDay;

    /**
     * Predicted daily demand, in litres per day.
     */
    public double predictedDailyDemandLitersPerDay;

    /**
     * True when the container lies outside the population grid (the execution kept its demand).
     */
    public boolean outOfCoverage;

    /**
     * True when the algorithm received the predicted demand of the container (it is covered by
     * the population grid).
     */
    public boolean applied;
}
