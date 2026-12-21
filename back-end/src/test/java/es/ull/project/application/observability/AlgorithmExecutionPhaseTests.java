package es.ull.project.application.observability;

import es.ull.project.application.repository.observability.AlgorithmExecutionPhase;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class AlgorithmExecutionPhaseTests {

    private static final String RUN_ALGORITHM_NAME = "run-algorithm";
    private static final String SOLVE_REPORTED_KEY = "solveMillis";
    private static final String INVALID_PHASE = "not-a-phase";

    /**
     * Should resolve a phase from its enum name or its phase name.
     */
    @Test
    void fromStringAcceptsEnumAndPhaseNames() {
        assertEquals(AlgorithmExecutionPhase.RUN_ALGORITHM, AlgorithmExecutionPhase.fromString("RUN_ALGORITHM"));
        assertEquals(AlgorithmExecutionPhase.RUN_ALGORITHM, AlgorithmExecutionPhase.fromString(RUN_ALGORITHM_NAME));
        assertThrows(IllegalArgumentException.class, () -> AlgorithmExecutionPhase.fromString(null));
        assertThrows(IllegalArgumentException.class, () -> AlgorithmExecutionPhase.fromString(INVALID_PHASE));
    }

    /**
     * Should validate phase names.
     */
    @Test
    void isValidChecksNames() {
        assertTrue(AlgorithmExecutionPhase.isValid(RUN_ALGORITHM_NAME));
        assertFalse(AlgorithmExecutionPhase.isValid(INVALID_PHASE));
        assertFalse(AlgorithmExecutionPhase.isValid(null));
    }

    /**
     * Should return the enum index.
     */
    @Test
    void indexOfReturnsOrdinal() {
        assertEquals(AlgorithmExecutionPhase.RUN_ALGORITHM.ordinal(), AlgorithmExecutionPhase.indexOf(RUN_ALGORITHM_NAME));
    }

    /**
     * Should only expose a reported key for phases measured by the algorithm process.
     */
    @Test
    void reportedKeysBelongToAlgorithmPhases() {
        assertEquals(SOLVE_REPORTED_KEY, AlgorithmExecutionPhase.ALGORITHM_SOLVE.getReportedKey());
        assertTrue(AlgorithmExecutionPhase.ALGORITHM_SOLVE.isReportedByAlgorithm());
        assertNull(AlgorithmExecutionPhase.RUN_ALGORITHM.getReportedKey());
        assertFalse(AlgorithmExecutionPhase.RUN_ALGORITHM.isReportedByAlgorithm());
        assertNotNull(AlgorithmExecutionPhase.random());
    }
}
