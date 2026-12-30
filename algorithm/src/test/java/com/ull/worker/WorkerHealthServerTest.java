package com.ull.worker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WorkerHealthServerTest {

  private static final String WORKER_NAME = "worker-1";
  private static final String BASE_URL = "http://localhost:";
  private static final int ANY_FREE_PORT = 0;
  private static final int HTTP_OK = 200;
  private static final int HTTP_SERVICE_UNAVAILABLE = 503;
  private static final int HTTP_METHOD_NOT_ALLOWED = 405;
  private static final WorkerHealth READY = new WorkerHealth(true, true, true, false);
  private static final WorkerHealth DISCONNECTED = new WorkerHealth(false, false, true, false);
  private static final WorkerHealth STUCK = new WorkerHealth(true, true, false, true);

  private final AtomicReference<WorkerHealth> health = new AtomicReference<>(READY);
  private final HttpClient client = HttpClient.newHttpClient();
  private WorkerHealthServer server;

  @BeforeEach
  void startServer() throws IOException {
    this.server = new WorkerHealthServer(ANY_FREE_PORT, this.health::get, WORKER_NAME);
    this.server.start();
  }

  @AfterEach
  void stopServer() {
    this.server.close();
  }

  private HttpResponse<String> get(String path) throws IOException, InterruptedException {
    HttpRequest request = HttpRequest.newBuilder(URI.create(BASE_URL + this.server.getPort() + path)).GET().build();
    return this.client.send(request, HttpResponse.BodyHandlers.ofString());
  }

  @Test
  void readinessIsUpWhenTheWorkerCanTakeRequests() throws IOException, InterruptedException {
    HttpResponse<String> response = this.get(WorkerHealthServer.READINESS_PATH);

    assertEquals(HTTP_OK, response.statusCode());
    JSONObject body = new JSONObject(response.body());
    assertEquals(WorkerHealthServer.STATUS_UP, body.getString(WorkerHealthServer.FIELD_STATUS));
    assertEquals(WORKER_NAME, body.getString(WorkerHealthServer.FIELD_WORKER));
    assertFalse(body.getBoolean(WorkerHealthServer.FIELD_BUSY));
  }

  @Test
  void readinessIsDownWithoutRabbitMq() throws IOException, InterruptedException {
    this.health.set(DISCONNECTED);

    HttpResponse<String> response = this.get(WorkerHealthServer.READINESS_PATH);

    assertEquals(HTTP_SERVICE_UNAVAILABLE, response.statusCode());
    JSONObject checks = new JSONObject(response.body()).getJSONObject(WorkerHealthServer.FIELD_CHECKS);
    assertEquals(WorkerHealthServer.STATUS_DOWN, checks.getString(WorkerHealthServer.CHECK_CONNECTION));
    assertEquals(WorkerHealthServer.STATUS_DOWN, checks.getString(WorkerHealthServer.CHECK_CONSUMER));
    assertEquals(WorkerHealthServer.STATUS_UP, checks.getString(WorkerHealthServer.CHECK_SOLVER));
  }

  @Test
  void readinessIsDownWhenTheSolverMustBeRestarted() throws IOException, InterruptedException {
    this.health.set(STUCK);

    HttpResponse<String> response = this.get(WorkerHealthServer.READINESS_PATH);

    assertEquals(HTTP_SERVICE_UNAVAILABLE, response.statusCode());
    assertTrue(new JSONObject(response.body()).getBoolean(WorkerHealthServer.FIELD_BUSY));
  }

  @Test
  void livenessIsUpWhileTheProcessAnswers() throws IOException, InterruptedException {
    this.health.set(DISCONNECTED);

    HttpResponse<String> response = this.get(WorkerHealthServer.LIVENESS_PATH);

    assertEquals(HTTP_OK, response.statusCode());
    assertEquals(WorkerHealthServer.STATUS_UP,
        new JSONObject(response.body()).getString(WorkerHealthServer.FIELD_STATUS));
  }

  @Test
  void onlyAnswersGetRequests() throws IOException, InterruptedException {
    HttpRequest request = HttpRequest.newBuilder(
            URI.create(BASE_URL + this.server.getPort() + WorkerHealthServer.READINESS_PATH))
        .POST(HttpRequest.BodyPublishers.noBody())
        .build();

    HttpResponse<String> response = this.client.send(request, HttpResponse.BodyHandlers.ofString());

    assertEquals(HTTP_METHOD_NOT_ALLOWED, response.statusCode());
  }

  @Test
  void rejectsMissingCollaborators() {
    assertThrows(IllegalArgumentException.class, () -> new WorkerHealthServer(ANY_FREE_PORT, null, WORKER_NAME));
    assertThrows(IllegalArgumentException.class, () -> new WorkerHealthServer(ANY_FREE_PORT, this.health::get, " "));
  }

  @Test
  void readinessRequiresEveryCheck() {
    assertTrue(READY.isReady());
    assertFalse(DISCONNECTED.isReady());
    assertFalse(STUCK.isReady());
    assertEquals(READY, new WorkerHealth(true, true, true, false));
    assertEquals(READY.hashCode(), new WorkerHealth(true, true, true, false).hashCode());
  }
}
