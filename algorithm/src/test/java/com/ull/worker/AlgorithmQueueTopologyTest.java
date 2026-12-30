package com.ull.worker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The back-end declares the same queues with the same arguments ({@code RabbitMqAlgorithmTopology});
 * these values are part of the contract between both sides.
 */
class AlgorithmQueueTopologyTest {

  private static final String ARG_QUEUE_TYPE = "x-queue-type";
  private static final String ARG_DELIVERY_LIMIT = "x-delivery-limit";
  private static final String ARG_DEAD_LETTER_EXCHANGE = "x-dead-letter-exchange";
  private static final String ARG_DEAD_LETTER_ROUTING_KEY = "x-dead-letter-routing-key";
  private static final String QUORUM = "quorum";
  private static final int EXPECTED_REQUEST_LIMIT = 3;
  private static final int EXPECTED_RESULT_LIMIT = 5;
  private static final String TEXT_VERSION = " 1 ";
  private static final long LONG_VERSION = 1L;
  private static final int OTHER_VERSION = 2;

  @Test
  void requestQueueIsAQuorumQueueWithDeadLettering() {
    Map<String, Object> arguments = AlgorithmQueueTopology.requestQueueArguments();

    assertEquals(QUORUM, arguments.get(ARG_QUEUE_TYPE));
    assertEquals(EXPECTED_REQUEST_LIMIT, arguments.get(ARG_DELIVERY_LIMIT));
    assertEquals(AlgorithmQueueTopology.DEAD_LETTER_EXCHANGE, arguments.get(ARG_DEAD_LETTER_EXCHANGE));
    assertEquals(AlgorithmQueueTopology.REQUEST_DEAD_LETTER_ROUTING_KEY, arguments.get(ARG_DEAD_LETTER_ROUTING_KEY));
  }

  @Test
  void resultQueueIsAQuorumQueueWithDeadLettering() {
    Map<String, Object> arguments = AlgorithmQueueTopology.resultQueueArguments();

    assertEquals(QUORUM, arguments.get(ARG_QUEUE_TYPE));
    assertEquals(EXPECTED_RESULT_LIMIT, arguments.get(ARG_DELIVERY_LIMIT));
    assertEquals(AlgorithmQueueTopology.DEAD_LETTER_EXCHANGE, arguments.get(ARG_DEAD_LETTER_EXCHANGE));
    assertEquals(AlgorithmQueueTopology.RESULT_DEAD_LETTER_ROUTING_KEY, arguments.get(ARG_DEAD_LETTER_ROUTING_KEY));
  }

  @Test
  void deadLetterQueuesAreQuorumQueues() {
    assertEquals(Map.of(ARG_QUEUE_TYPE, QUORUM), AlgorithmQueueTopology.deadLetterQueueArguments());
  }

  @Test
  void acceptsOnlyTheSupportedContractVersion() {
    assertTrue(AlgorithmQueueTopology.isSupportedContractVersion(AlgorithmQueueTopology.CONTRACT_VERSION));
    assertTrue(AlgorithmQueueTopology.isSupportedContractVersion(LONG_VERSION));
    assertTrue(AlgorithmQueueTopology.isSupportedContractVersion(TEXT_VERSION));
    assertFalse(AlgorithmQueueTopology.isSupportedContractVersion(OTHER_VERSION));
    assertFalse(AlgorithmQueueTopology.isSupportedContractVersion(null));
  }
}
