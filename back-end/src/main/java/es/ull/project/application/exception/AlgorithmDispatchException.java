package es.ull.project.application.exception;

/**
 * AlgorithmDispatchException
 *
 * Thrown when an accepted algorithm execution cannot be handed to the runner (message broker
 * unreachable, runner saturated...). The plan created for it is marked as failed.
 */
public class AlgorithmDispatchException extends RuntimeException {

    /**
     * Creates a new exception with a message and the cause.
     *
     * @param message error message
     * @param cause   original cause
     */
    public AlgorithmDispatchException(String message, Throwable cause) {
        super(message, cause);
    }
}
