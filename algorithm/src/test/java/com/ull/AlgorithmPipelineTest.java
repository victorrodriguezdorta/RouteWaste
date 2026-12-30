package com.ull;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

class AlgorithmPipelineTest {

  private static final Path SAMPLE_PAYLOAD = Path.of("payload-two-facilities.json");
  private static final String BYTE_ORDER_MARK = "\uFEFF";
  private static final String FIELD_DAILY_PLANS = "dailyPlans";
  private static final String INVALID_JSON = "{not json";

  @Test
  void solvesTheSamplePayloadAndReportsItsTimings() throws IOException {
    String payload = Files.readString(SAMPLE_PAYLOAD, StandardCharsets.UTF_8);

    JSONObject output = AlgorithmPipeline.solve(payload);

    JSONObject metrics = output.getJSONObject(AlgorithmPipeline.FIELD_EXECUTION_METRICS);
    assertTrue(metrics.has(AlgorithmPipeline.FIELD_PARSE_MILLIS));
    assertTrue(metrics.has(AlgorithmPipeline.FIELD_SOLVE_MILLIS));
    assertTrue(metrics.has(AlgorithmPipeline.FIELD_SERIALIZE_MILLIS));
    assertTrue(output.has(FIELD_DAILY_PLANS));
  }

  @Test
  void ignoresALeadingByteOrderMark() throws IOException {
    String payload = Files.readString(SAMPLE_PAYLOAD, StandardCharsets.UTF_8);
    String withBom = payload.startsWith(BYTE_ORDER_MARK) ? payload : BYTE_ORDER_MARK + payload;

    JSONObject output = AlgorithmPipeline.solve(withBom);

    assertTrue(output.has(AlgorithmPipeline.FIELD_EXECUTION_METRICS));
  }

  @Test
  void rejectsAnEmptyProblem() {
    assertThrows(IllegalArgumentException.class, () -> AlgorithmPipeline.solve(" "));
    assertThrows(IllegalArgumentException.class, () -> AlgorithmPipeline.solve(null));
  }

  @Test
  void failsOnInvalidJson() {
    assertThrows(JSONException.class, () -> AlgorithmPipeline.solve(INVALID_JSON));
  }
}
