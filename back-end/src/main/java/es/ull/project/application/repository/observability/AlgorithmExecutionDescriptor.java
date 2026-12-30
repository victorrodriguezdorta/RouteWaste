package es.ull.project.application.repository.observability;

import java.util.UUID;

/**
 * Size of the problem solved by an algorithm execution and the runner that solves it, attached to
 * its telemetry so that execution times can be compared between problems of similar size and
 * between runners.
 *
 * @param planId         infrastructure plan being computed
 * @param runnerName     algorithm runner in use ({@code rabbitmq}, {@code docker-image}...)
 * @param facilityCount  number of selected facilities
 * @param vehicleCount   number of selected vehicles
 * @param containerCount number of selected containers
 * @param numberOfDays   number of simulated days
 */
public record AlgorithmExecutionDescriptor(
        UUID planId,
        String runnerName,
        int facilityCount,
        int vehicleCount,
        int containerCount,
        int numberOfDays) {
}
