package es.ull.project.application.service.infrastructureplan;

import es.ull.project.application.repository.ContainerDailyStateRepository;
import es.ull.project.application.repository.DailyPlanRepository;
import es.ull.project.application.repository.InfrastructurePlanRepository;
import es.ull.project.application.repository.ServiceAssignmentRepository;
import es.ull.project.application.repository.algorithm.PendingAlgorithmExecutionRepository;
import es.ull.project.application.repository.demand.DemandPredictionRepository;
import es.ull.project.application.usecase.infrastructureplan.DeleteInfrastructurePlanUseCase;
import es.ull.project.domain.entity.ContainerDailyState;
import es.ull.project.domain.entity.DailyPlan;
import es.ull.project.domain.entity.InfrastructurePlan;
import es.ull.project.domain.entity.ServiceAssignment;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * Service responsible for deleting infrastructure plans from the system.
 * This service implements the {@link DeleteInfrastructurePlanUseCase} interface and provides
 * the business logic for infrastructure plan deletion operations.

 */
public class DeleteInfrastructurePlanService implements DeleteInfrastructurePlanUseCase {

    private final InfrastructurePlanRepository repository;
    private final DailyPlanRepository dailyPlanRepository;
    private final ServiceAssignmentRepository serviceAssignmentRepository;
    private final ContainerDailyStateRepository containerDailyStateRepository;
    private final DemandPredictionRepository demandPredictionRepository;
    private final PendingAlgorithmExecutionRepository pendingAlgorithmExecutionRepository;

    /**
     * Constructs a new DeleteInfrastructurePlanService with the specified repositories.
     *
     * @param repository                    the infrastructure plan repository
     * @param dailyPlanRepository           the daily plan repository for cascading deletes
     * @param serviceAssignmentRepository   the service assignment repository for cascading deletes
     * @param containerDailyStateRepository the container daily state repository for cascading deletes
     * @param demandPredictionRepository    the demand prediction repository for cascading deletes
     * @param pendingAlgorithmExecutionRepository the algorithm inputs waiting for a demand prediction
     */
    public DeleteInfrastructurePlanService(
            InfrastructurePlanRepository repository,
            DailyPlanRepository dailyPlanRepository,
            ServiceAssignmentRepository serviceAssignmentRepository,
            ContainerDailyStateRepository containerDailyStateRepository,
            DemandPredictionRepository demandPredictionRepository,
            PendingAlgorithmExecutionRepository pendingAlgorithmExecutionRepository) {
        this.repository = repository;
        this.dailyPlanRepository = dailyPlanRepository;
        this.serviceAssignmentRepository = serviceAssignmentRepository;
        this.containerDailyStateRepository = containerDailyStateRepository;
        this.demandPredictionRepository = demandPredictionRepository;
        this.pendingAlgorithmExecutionRepository = pendingAlgorithmExecutionRepository;
    }

    /**
     * Deletes an infrastructure plan by its unique identifier.
     *
     * @param id the unique identifier of the infrastructure plan to delete
     * @return the deleted infrastructure plan
     * @throws NoSuchElementException if no infrastructure plan is found with the given identifier
     */
    @Override
    public InfrastructurePlan delete(UUID id) {
        InfrastructurePlan existing = this.repository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("InfrastructurePlan not found"));
        List<DailyPlan> dailyPlans = dailyPlanRepository.findByInfrastructurePlanId(id);
        if (dailyPlans != null) {
            for (DailyPlan dp : dailyPlans) {
                dailyPlanRepository.delete(dp);
            }
        }
        List<ServiceAssignment> assignments = serviceAssignmentRepository.findByInfrastructurePlanId(id);
        if (assignments != null) {
            for (ServiceAssignment sa : assignments) {
                serviceAssignmentRepository.delete(sa);
            }
        }
        List<ContainerDailyState> containerDailyStates = containerDailyStateRepository.findByInfrastructurePlanId(id);
        if (containerDailyStates != null) {
            for (ContainerDailyState cds : containerDailyStates) {
                containerDailyStateRepository.delete(cds);
            }
        }
        for (ContainerDailyState cds : existing.getContainerDailyStates()) {
            if (cds.getInfrastructurePlanId().isEmpty()) {
                containerDailyStateRepository.delete(cds);
            }
        }
        this.demandPredictionRepository.deleteByInfrastructurePlanId(id);
        this.pendingAlgorithmExecutionRepository.deleteByInfrastructurePlanId(id);
        this.repository.delete(existing);
        return existing;
    }
}
