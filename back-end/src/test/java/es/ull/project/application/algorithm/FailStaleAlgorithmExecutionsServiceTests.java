package es.ull.project.application.algorithm;

import es.ull.project.adapter.memory.InMemoryInfrastructurePlanRepository;
import es.ull.project.application.repository.infrastructureplan.InfrastructurePlanExecutionNotifier;
import es.ull.project.application.service.algorithm.CreatePendingInfrastructurePlanService;
import es.ull.project.application.service.algorithm.FailStaleAlgorithmExecutionsService;
import es.ull.project.application.usecase.algorithm.PersistAlgorithmExecutionResultUseCase;
import es.ull.project.domain.entity.InfrastructurePlan;
import es.ull.project.domain.enumerate.InfrastructurePlanExecutionState;
import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import es.ull.project.domain.valueobject.algorithm.AveragePickupTimeMinutes;
import es.ull.project.domain.valueobject.algorithm.AverageTransferTimeMinutes;
import es.ull.project.domain.valueobject.algorithm.CollectionStartTime;
import es.ull.project.domain.valueobject.algorithm.GreedyWeights;
import es.ull.project.domain.valueobject.algorithm.NumberOfDays;
import es.ull.project.domain.valueobject.cost.MaximumBudget;
import es.ull.project.domain.valueobject.infrastructureplan.InfrastructurePlanFailureReason;
import es.ull.project.domain.valueobject.time.ExecutedAt;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import org.mockito.Mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class FailStaleAlgorithmExecutionsServiceTests {

    private static final String REASON = "The algorithm execution did not finish within 15 minutes";
    private static final String MONGO_DOWN = "MongoDB is down";
    private static final long NOW_EPOCH_SECONDS = 1_800_000_000L;
    private static final long OLD_SECONDS = 3_600L;
    private static final long RECENT_SECONDS = 60L;
    private static final long THRESHOLD_SECONDS = 900L;
    private static final int EXPECTED_FAILED = 2;
    private static final int NONE = 0;
    private static final int DAYS = 3;
    private static final int PICKUP_MINUTES = 10;
    private static final int TRANSFER_MINUTES = 5;
    private static final int START_HOUR = 8;
    private static final double BUDGET = 1000.0;
    private static final String REQUEST_JSON = "{}";

    @Mock
    private PersistAlgorithmExecutionResultUseCase persistAlgorithmExecutionResultUseCase;

    @Mock
    private InfrastructurePlanExecutionNotifier executionNotifier;

    private InMemoryInfrastructurePlanRepository infrastructurePlanRepository;

    private FailStaleAlgorithmExecutionsService service;

    /**
     * Should build the service over an in-memory plan store.
     */
    @BeforeEach
    void setUp() {
        this.infrastructurePlanRepository = new InMemoryInfrastructurePlanRepository();
        this.service = new FailStaleAlgorithmExecutionsService(
                this.infrastructurePlanRepository, this.persistAlgorithmExecutionResultUseCase, this.executionNotifier);
    }

    /**
     * Should fail only the plans still in progress that were accepted before the threshold.
     */
    @Test
    void failsOnlyOldPlansInProgress() {
        InfrastructurePlan oldQueued = this.plan(OLD_SECONDS, InfrastructurePlanExecutionState.QUEUED);
        InfrastructurePlan oldRunning = this.plan(OLD_SECONDS, InfrastructurePlanExecutionState.RUNNING);
        InfrastructurePlan recentQueued = this.plan(RECENT_SECONDS, InfrastructurePlanExecutionState.QUEUED);
        InfrastructurePlan oldCompleted = this.plan(OLD_SECONDS, InfrastructurePlanExecutionState.COMPLETED);
        InfrastructurePlanFailureReason reason = new InfrastructurePlanFailureReason(REASON);
        when(this.persistAlgorithmExecutionResultUseCase.markExecutionFailed(any(), eq(reason)))
                .thenAnswer(invocation -> this.fail(invocation.getArgument(0), reason));

        int failed = this.service.failExecutionsAcceptedBefore(this.threshold(), reason);

        assertEquals(EXPECTED_FAILED, failed);
        verify(this.persistAlgorithmExecutionResultUseCase).markExecutionFailed(oldQueued.getId(), reason);
        verify(this.persistAlgorithmExecutionResultUseCase).markExecutionFailed(oldRunning.getId(), reason);
        verify(this.persistAlgorithmExecutionResultUseCase, never()).markExecutionFailed(eq(recentQueued.getId()), any());
        verify(this.persistAlgorithmExecutionResultUseCase, never()).markExecutionFailed(eq(oldCompleted.getId()), any());
        verify(this.executionNotifier).notifyPlanUpdated(oldQueued.getId(), InfrastructurePlanExecutionState.FAILED, reason);
    }

    /**
     * Should skip a plan that cannot be failed and keep going.
     */
    @Test
    void skipsPlansThatCannotBeFailed() {
        this.plan(OLD_SECONDS, InfrastructurePlanExecutionState.QUEUED);
        when(this.persistAlgorithmExecutionResultUseCase.markExecutionFailed(any(), any()))
                .thenThrow(new IllegalStateException(MONGO_DOWN));

        int failed = this.service.failExecutionsAcceptedBefore(this.threshold(), new InfrastructurePlanFailureReason(REASON));

        assertEquals(NONE, failed);
        verify(this.executionNotifier, never()).notifyPlanUpdated(any(), any(), any());
    }

    /**
     * Should find plans by execution state in the in-memory repository.
     */
    @Test
    void inMemoryRepositoryFindsPlansByExecutionState() {
        InfrastructurePlan queued = this.plan(OLD_SECONDS, InfrastructurePlanExecutionState.QUEUED);
        this.plan(OLD_SECONDS, InfrastructurePlanExecutionState.COMPLETED);

        assertEquals(List.of(queued),
                this.infrastructurePlanRepository.findByExecutionStates(EnumSet.of(InfrastructurePlanExecutionState.QUEUED)));
        assertEquals(List.of(), this.infrastructurePlanRepository.findByExecutionStates(List.of()));
    }

    /**
     * Should reject missing arguments.
     */
    @Test
    void rejectsMissingArguments() {
        InfrastructurePlanFailureReason reason = new InfrastructurePlanFailureReason(REASON);
        assertThrows(IllegalArgumentException.class, () -> this.service.failExecutionsAcceptedBefore(null, reason));
        assertThrows(IllegalArgumentException.class, () -> this.service.failExecutionsAcceptedBefore(this.threshold(), null));
    }

    private Instant now() {
        return Instant.ofEpochSecond(NOW_EPOCH_SECONDS);
    }

    private Instant threshold() {
        return this.now().minusSeconds(THRESHOLD_SECONDS);
    }

    private InfrastructurePlan plan(long secondsAgo, InfrastructurePlanExecutionState state) {
        InfrastructurePlan plan = new CreatePendingInfrastructurePlanService(this.infrastructurePlanRepository).createPending(
                new NumberOfDays(DAYS), new AveragePickupTimeMinutes(PICKUP_MINUTES),
                new CollectionStartTime(LocalTime.of(START_HOUR, 0)), new AverageTransferTimeMinutes(TRANSFER_MINUTES),
                GreedyWeights.defaultWeights(), new MaximumBudget(BUDGET), new AlgorithmJsonPayload(REQUEST_JSON), null);
        plan.assignExecutedAt(new ExecutedAt(this.now().minusSeconds(secondsAgo).atZone(ZoneOffset.UTC).toString()));
        if (state == InfrastructurePlanExecutionState.RUNNING) {
            plan.markExecutionRunning();
        } else if (state == InfrastructurePlanExecutionState.COMPLETED) {
            plan.markExecutionCompleted();
        }
        return this.infrastructurePlanRepository.save(plan);
    }

    private InfrastructurePlan fail(UUID planId, InfrastructurePlanFailureReason reason) {
        InfrastructurePlan plan = this.infrastructurePlanRepository.findById(planId).orElseThrow();
        plan.markExecutionFailed(reason.getValue());
        return this.infrastructurePlanRepository.save(plan);
    }
}
