package es.ull.project.adapter.rest.json;

import com.fasterxml.jackson.databind.ObjectMapper;
import es.ull.project.adapter.rest.exception.FieldError;
import es.ull.project.adapter.rest.exception.ValidationException;
import es.ull.project.adapter.rest.request.algorithm.AlgorithmExecutionRequestBody;
import es.ull.project.configuration.RestConfiguration;
import es.ull.project.domain.valueobject.demand.DemandPredictionParameters;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

/**
 * Tests of the {@code demandPrediction} field of the algorithm execution request
 * ({@code AlgorithmExecutionRequestBodyDeserializer}).
 */
class AlgorithmExecutionRequestBodyDemandTests {

    private static final double RADIUS = 300.0;
    private static final int SUBDIVISIONS = 3;
    private static final double RATE = 6.5;
    private static final String FULL = "{\"demandPrediction\":{\"enabled\":true,\"radiusMeters\":300,"
            + "\"cellSubdivisions\":3,\"litersPerInhabitantPerDay\":6.5}}";
    private static final String RADIUS_ONLY = "{\"demandPrediction\":{\"radiusMeters\":300}}";
    private static final String DISABLED = "{\"demandPrediction\":{\"enabled\":false,\"radiusMeters\":300}}";
    private static final String ABSENT = "{}";
    private static final String NOT_AN_OBJECT = "{\"demandPrediction\":true}";
    private static final String NO_RADIUS = "{\"demandPrediction\":{\"cellSubdivisions\":2}}";
    private static final String TEXT_RADIUS = "{\"demandPrediction\":{\"radiusMeters\":\"far\"}}";
    private static final String DECIMAL_SUBDIVISIONS = "{\"demandPrediction\":{\"radiusMeters\":300,\"cellSubdivisions\":1.5}}";
    private static final String RATES_BY_WASTE_TYPE =
            "{\"demandPrediction\":{\"radiusMeters\":300,\"litersPerInhabitantPerDay\":{\"ORGANIC\":1}}}";
    private static final String RATE_OUT_OF_RANGE =
            "{\"demandPrediction\":{\"radiusMeters\":300,\"litersPerInhabitantPerDay\":-1}}";
    private static final String RADIUS_OUT_OF_RANGE = "{\"demandPrediction\":{\"radiusMeters\":20000}}";
    private static final String FIELD_DEMAND_PREDICTION = "demandPrediction";
    private static final String FIELD_RADIUS = "demandPrediction.radiusMeters";
    private static final String FIELD_SUBDIVISIONS = "demandPrediction.cellSubdivisions";
    private static final String FIELD_RATE = "demandPrediction.litersPerInhabitantPerDay";

    private final ObjectMapper objectMapper = new RestConfiguration().objectMapper(Jackson2ObjectMapperBuilder.json());

    /**
     * Should read every parameter of the prediction.
     */
    @Test
    void readsThePrediction() throws Exception {
        AlgorithmExecutionRequestBody body = this.read(FULL);
        assertEquals(new DemandPredictionParameters(RADIUS, SUBDIVISIONS, RATE), body.demandPrediction);
    }

    /**
     * Should only require the radius.
     */
    @Test
    void radiusIsEnough() throws Exception {
        assertEquals(new DemandPredictionParameters(RADIUS), this.read(RADIUS_ONLY).demandPrediction);
    }

    /**
     * Should not predict when the object is absent or disabled.
     */
    @Test
    void absentOrDisabledMeansNoPrediction() throws Exception {
        assertNull(this.read(ABSENT).demandPrediction);
        assertNull(this.read(DISABLED).demandPrediction);
    }

    /**
     * Should report the invalid field.
     */
    @Test
    void rejectsInvalidPredictions() {
        assertEquals(FIELD_DEMAND_PREDICTION, this.firstInvalidField(NOT_AN_OBJECT));
        assertEquals(FIELD_RADIUS, this.firstInvalidField(NO_RADIUS));
        assertEquals(FIELD_RADIUS, this.firstInvalidField(TEXT_RADIUS));
        assertEquals(FIELD_SUBDIVISIONS, this.firstInvalidField(DECIMAL_SUBDIVISIONS));
        assertEquals(FIELD_RATE, this.firstInvalidField(RATES_BY_WASTE_TYPE));
        assertEquals(FIELD_DEMAND_PREDICTION, this.firstInvalidField(RATE_OUT_OF_RANGE));
        assertEquals(FIELD_DEMAND_PREDICTION, this.firstInvalidField(RADIUS_OUT_OF_RANGE));
    }

    /**
     * Should keep the prediction in the request snapshot stored with the plan, so that it can be
     * read again (re-execution from the plan).
     */
    @Test
    void snapshotKeepsThePrediction() throws Exception {
        AlgorithmExecutionRequestBody body = this.read(FULL);

        String snapshot = this.objectMapper.writeValueAsString(body);

        assertEquals(body.demandPrediction, this.read(snapshot).demandPrediction);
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
