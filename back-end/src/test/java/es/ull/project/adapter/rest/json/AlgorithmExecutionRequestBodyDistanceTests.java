package es.ull.project.adapter.rest.json;

import com.fasterxml.jackson.databind.ObjectMapper;
import es.ull.project.adapter.rest.exception.FieldError;
import es.ull.project.adapter.rest.exception.ValidationException;
import es.ull.project.adapter.rest.request.algorithm.AlgorithmExecutionRequestBody;
import es.ull.project.configuration.RestConfiguration;
import es.ull.project.domain.valueobject.algorithm.MaxDailyDistanceKilometers;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

/**
 * Tests of the {@code maxDailyDistanceKilometers} field of the algorithm execution request
 * ({@code AlgorithmExecutionRequestBodyDeserializer}).
 */
class AlgorithmExecutionRequestBodyDistanceTests {

    private static final double KILOMETERS = 19.5;
    private static final String WITH_LIMIT = "{\"maxDailyDistanceKilometers\":19.5}";
    private static final String WITH_INTEGER_LIMIT = "{\"maxDailyDistanceKilometers\":30}";
    private static final double INTEGER_KILOMETERS = 30.0;
    private static final String ABSENT = "{}";
    private static final String EXPLICIT_NULL = "{\"maxDailyDistanceKilometers\":null}";
    private static final String TEXT = "{\"maxDailyDistanceKilometers\":\"far\"}";
    private static final String ZERO = "{\"maxDailyDistanceKilometers\":0}";
    private static final String TOO_LARGE = "{\"maxDailyDistanceKilometers\":1500}";
    private static final String FIELD = "maxDailyDistanceKilometers";

    private final ObjectMapper objectMapper = new RestConfiguration().objectMapper(Jackson2ObjectMapperBuilder.json());

    /**
     * Should read the limit in kilometres, as a decimal or an integer number.
     */
    @Test
    void readsTheLimit() throws Exception {
        assertEquals(new MaxDailyDistanceKilometers(KILOMETERS), this.read(WITH_LIMIT).maxDailyDistanceKilometers);
        assertEquals(new MaxDailyDistanceKilometers(INTEGER_KILOMETERS),
                this.read(WITH_INTEGER_LIMIT).maxDailyDistanceKilometers);
    }

    /**
     * Should leave the limit empty when it is absent or null, so that the controller applies its default.
     */
    @Test
    void absentOrNullLeavesTheLimitEmpty() throws Exception {
        assertNull(this.read(ABSENT).maxDailyDistanceKilometers);
        assertNull(this.read(EXPLICIT_NULL).maxDailyDistanceKilometers);
    }

    /**
     * Should report the field when the limit is not a number or is out of range.
     */
    @Test
    void rejectsInvalidLimits() {
        assertEquals(FIELD, this.firstInvalidField(TEXT));
        assertEquals(FIELD, this.firstInvalidField(ZERO));
        assertEquals(FIELD, this.firstInvalidField(TOO_LARGE));
    }

    private AlgorithmExecutionRequestBody read(String json) throws Exception {
        return this.objectMapper.readValue(json, AlgorithmExecutionRequestBody.class);
    }

    private String firstInvalidField(String json) {
        try {
            this.read(json);
        } catch (Exception exception) {
            Throwable cause = exception;
            while (cause != null && !(cause instanceof ValidationException)) {
                cause = cause.getCause();
            }
            assertTrue(cause instanceof ValidationException, exception.toString());
            List<FieldError> errors = ((ValidationException) cause).getErrors();
            return errors.get(0).getField();
        }
        return fail(json);
    }
}
