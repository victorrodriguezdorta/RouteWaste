package com.ull.worker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.metrics.SdkMeterProvider;
import io.opentelemetry.sdk.metrics.data.LongPointData;
import io.opentelemetry.sdk.metrics.data.MetricData;
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricReader;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import java.util.Collection;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WorkerTelemetryTest {

  private static final String PLAN_ID = "1c4f0c51-3b1e-4a35-9d2b-6c1f2f0a9e10";
  private static final String WORKER_NAME = "worker-1";
  private static final String FAILURE = "boom";
  private static final int SINGLE = 1;
  private static final long ONE_EXECUTION = 1L;
  private static final String EXCEPTION_EVENT = "exception";

  private InMemorySpanExporter spans;
  private InMemoryMetricReader metrics;
  private WorkerTelemetry telemetry;

  @BeforeEach
  void setUp() {
    this.spans = InMemorySpanExporter.create();
    this.metrics = InMemoryMetricReader.create();
    OpenTelemetry openTelemetry = OpenTelemetrySdk.builder()
        .setTracerProvider(SdkTracerProvider.builder()
            .addSpanProcessor(SimpleSpanProcessor.create(this.spans))
            .build())
        .setMeterProvider(SdkMeterProvider.builder().registerMetricReader(this.metrics).build())
        .build();
    this.telemetry = new WorkerTelemetry(openTelemetry, WORKER_NAME);
  }

  private MetricData metric(Collection<MetricData> all, String name) {
    return all.stream().filter(metric -> metric.getName().equals(name)).findFirst().orElseThrow();
  }

  @Test
  void recordsASpanAndTheMetricsOfASolvedRequest() {
    this.telemetry.start(PLAN_ID).finish(WorkerTelemetry.OUTCOME_COMPLETED, null);

    List<SpanData> finished = this.spans.getFinishedSpanItems();
    assertEquals(SINGLE, finished.size());
    SpanData span = finished.get(0);
    assertEquals(WorkerTelemetry.SOLVE_SPAN_NAME, span.getName());
    assertEquals(PLAN_ID, span.getAttributes().get(WorkerTelemetry.PLAN_ID));
    assertEquals(WORKER_NAME, span.getAttributes().get(WorkerTelemetry.WORKER));
    assertEquals(WorkerTelemetry.OUTCOME_COMPLETED, span.getAttributes().get(WorkerTelemetry.OUTCOME));
    Collection<MetricData> collected = this.metrics.collectAllMetrics();
    LongPointData executions = this.metric(collected, WorkerTelemetry.EXECUTIONS_METRIC)
        .getLongSumData().getPoints().iterator().next();
    assertEquals(ONE_EXECUTION, executions.getValue());
    assertEquals(WorkerTelemetry.OUTCOME_COMPLETED, executions.getAttributes().get(WorkerTelemetry.OUTCOME));
    assertEquals(ONE_EXECUTION, this.metric(collected, WorkerTelemetry.SOLVE_DURATION_METRIC)
        .getHistogramData().getPoints().iterator().next().getCount());
  }

  @Test
  void marksTheSpanOfAFailedRequestAsAnError() {
    this.telemetry.start(PLAN_ID).finish(WorkerTelemetry.OUTCOME_FAILED, new IllegalStateException(FAILURE));

    SpanData span = this.spans.getFinishedSpanItems().get(0);
    assertEquals(StatusCode.ERROR, span.getStatus().getStatusCode());
    assertTrue(span.getEvents().stream().anyMatch(event -> event.getName().equals(EXCEPTION_EVENT)));
  }

  @Test
  void countsRejectedRequestsWithoutASpan() {
    this.telemetry.recordRejected();

    assertTrue(this.spans.getFinishedSpanItems().isEmpty());
    LongPointData rejected = this.metric(this.metrics.collectAllMetrics(), WorkerTelemetry.EXECUTIONS_METRIC)
        .getLongSumData().getPoints().iterator().next();
    assertEquals(WorkerTelemetry.OUTCOME_REJECTED, rejected.getAttributes().get(WorkerTelemetry.OUTCOME));
  }

  @Test
  void rejectsMissingCollaborators() {
    assertThrows(IllegalArgumentException.class, () -> new WorkerTelemetry(null, WORKER_NAME));
    assertThrows(IllegalArgumentException.class, () -> new WorkerTelemetry(OpenTelemetry.noop(), " "));
  }
}
