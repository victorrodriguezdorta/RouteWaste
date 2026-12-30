package es.ull.project.adapter.rest;

import es.ull.project.application.exception.AlgorithmDispatchException;
import java.io.IOException;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;

class GlobalExceptionHandlerTests {

    private static final String ERROR_KEY = "error";
    private static final String DISPATCH_ERROR = "The algorithm runner could not accept the execution";
    private static final String BROKER_DOWN = "Connection refused";
    private static final String BROKEN_PIPE = "Broken pipe";

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    /**
     * Should answer 503 when the algorithm runner cannot accept an execution.
     */
    @Test
    void dispatchErrorIsServiceUnavailable() {
        ResponseEntity<Map<String, String>> response = this.handler.handleAlgorithmDispatchError(
                new AlgorithmDispatchException(DISPATCH_ERROR, new IllegalStateException(BROKER_DOWN)));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        assertEquals(DISPATCH_ERROR, response.getBody().get(ERROR_KEY));
    }

    /**
     * Should ignore a response the client already closed (an SSE stream of a closed tab).
     */
    @Test
    void closedClientIsIgnored() {
        assertDoesNotThrow(() -> this.handler.handleAsyncRequestNotUsable(
                new AsyncRequestNotUsableException(BROKEN_PIPE, new IOException(BROKEN_PIPE))));
    }
}
