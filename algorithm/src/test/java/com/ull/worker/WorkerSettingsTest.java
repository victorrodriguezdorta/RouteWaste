package com.ull.worker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WorkerSettingsTest {

  private static final String HOST = "rabbitmq";
  private static final String PORT = "5673";
  private static final int PORT_NUMBER = 5673;
  private static final String USERNAME = "routewaste";
  private static final String PASSWORD = "secret";
  private static final String VIRTUAL_HOST = "/routewaste";
  private static final String PREFETCH = "2";
  private static final int PREFETCH_NUMBER = 2;
  private static final String WORKER_NAME = "c0ffee";
  private static final String NOT_A_NUMBER = "abc";
  private static final String INVALID_PORT = "70000";
  private static final String INVALID_PREFETCH = "0";
  private static final String HEALTH_PORT = "9000";
  private static final int HEALTH_PORT_NUMBER = 9000;
  private static final String HEALTH_DISABLED = "0";
  private static final String INVALID_HEALTH_PORT = "-1";
  private static final String SOLVE_TIMEOUT = "120";
  private static final long SOLVE_TIMEOUT_SECONDS = 120L;
  private static final String INVALID_SOLVE_TIMEOUT = "0";

  @Test
  void usesDefaultsWhenTheEnvironmentIsEmpty() {
    WorkerSettings settings = WorkerSettings.fromEnvironment(Map.of());

    assertEquals(WorkerSettings.DEFAULT_HOST, settings.getHost());
    assertEquals(WorkerSettings.DEFAULT_PORT, settings.getPort());
    assertEquals(WorkerSettings.DEFAULT_USERNAME, settings.getUsername());
    assertEquals(WorkerSettings.DEFAULT_PASSWORD, settings.getPassword());
    assertEquals(WorkerSettings.DEFAULT_VIRTUAL_HOST, settings.getVirtualHost());
    assertEquals(WorkerSettings.DEFAULT_PREFETCH, settings.getPrefetch());
    assertEquals(WorkerSettings.DEFAULT_WORKER_NAME, settings.getWorkerName());
    assertEquals(WorkerSettings.DEFAULT_HEALTH_PORT, settings.getHealthPort());
    assertTrue(settings.isHealthEnabled());
    assertEquals(Duration.ofSeconds(WorkerSettings.DEFAULT_SOLVE_TIMEOUT_SECONDS), settings.getSolveTimeout());
  }

  @Test
  void readsEveryVariable() {
    WorkerSettings settings = WorkerSettings.fromEnvironment(Map.of(
        WorkerSettings.ENV_HOST, HOST,
        WorkerSettings.ENV_PORT, PORT,
        WorkerSettings.ENV_USERNAME, USERNAME,
        WorkerSettings.ENV_PASSWORD, PASSWORD,
        WorkerSettings.ENV_VIRTUAL_HOST, VIRTUAL_HOST,
        WorkerSettings.ENV_PREFETCH, PREFETCH,
        WorkerSettings.ENV_WORKER_NAME, WORKER_NAME,
        WorkerSettings.ENV_HEALTH_PORT, HEALTH_PORT,
        WorkerSettings.ENV_SOLVE_TIMEOUT_SECONDS, SOLVE_TIMEOUT));

    assertEquals(HOST, settings.getHost());
    assertEquals(PORT_NUMBER, settings.getPort());
    assertEquals(USERNAME, settings.getUsername());
    assertEquals(PASSWORD, settings.getPassword());
    assertEquals(VIRTUAL_HOST, settings.getVirtualHost());
    assertEquals(PREFETCH_NUMBER, settings.getPrefetch());
    assertEquals(WORKER_NAME, settings.getWorkerName());
    assertEquals(HEALTH_PORT_NUMBER, settings.getHealthPort());
    assertEquals(Duration.ofSeconds(SOLVE_TIMEOUT_SECONDS), settings.getSolveTimeout());
  }

  @Test
  void aZeroHealthPortDisablesTheHealthEndpoints() {
    WorkerSettings settings = WorkerSettings.fromEnvironment(Map.of(WorkerSettings.ENV_HEALTH_PORT, HEALTH_DISABLED));

    assertFalse(settings.isHealthEnabled());
  }

  @Test
  void rejectsInvalidValues() {
    assertThrows(IllegalArgumentException.class,
        () -> WorkerSettings.fromEnvironment(Map.of(WorkerSettings.ENV_PORT, NOT_A_NUMBER)));
    assertThrows(IllegalArgumentException.class,
        () -> WorkerSettings.fromEnvironment(Map.of(WorkerSettings.ENV_PORT, INVALID_PORT)));
    assertThrows(IllegalArgumentException.class,
        () -> WorkerSettings.fromEnvironment(Map.of(WorkerSettings.ENV_PREFETCH, INVALID_PREFETCH)));
    assertThrows(IllegalArgumentException.class,
        () -> WorkerSettings.fromEnvironment(Map.of(WorkerSettings.ENV_HEALTH_PORT, INVALID_HEALTH_PORT)));
    assertThrows(IllegalArgumentException.class,
        () -> WorkerSettings.fromEnvironment(Map.of(WorkerSettings.ENV_SOLVE_TIMEOUT_SECONDS, INVALID_SOLVE_TIMEOUT)));
    assertThrows(IllegalArgumentException.class, () -> WorkerSettings.fromEnvironment(null));
  }

  @Test
  void toStringDoesNotExposeThePassword() {
    WorkerSettings settings = WorkerSettings.fromEnvironment(Map.of(WorkerSettings.ENV_PASSWORD, PASSWORD));

    assertFalse(settings.toString().contains(PASSWORD));
  }

  @Test
  void equalSettingsAreEqual() {
    WorkerSettings first = WorkerSettings.fromEnvironment(Map.of(WorkerSettings.ENV_HOST, HOST));
    WorkerSettings second = WorkerSettings.fromEnvironment(Map.of(WorkerSettings.ENV_HOST, HOST));

    assertEquals(first, second);
    assertEquals(first.hashCode(), second.hashCode());
    assertTrue(first.equals(first));
  }
}
