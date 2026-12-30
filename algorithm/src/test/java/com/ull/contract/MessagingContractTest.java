package com.ull.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ull.AlgorithmPipeline;
import com.ull.worker.AlgorithmQueueTopology;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

/**
 * Contract tests of the worker: its RabbitMQ constants against {@code contract/asyncapi.yaml}
 * (the back-end checks its copy too), the request example produced by the back-end against the
 * request schema, and the solution the algorithm computes for it against the solution schema.
 */
class MessagingContractTest {

  private static final String CHANNELS = "channels";
  private static final String MESSAGES = "messages";
  private static final String COMPONENTS = "components";
  private static final String SCHEMAS = "schemas";
  private static final String PROPERTIES = "properties";
  private static final String ALL_OF = "allOf";
  private static final String INFO = "info";
  private static final String VERSION = "version";
  private static final String CONST = "const";
  private static final String ADDRESS = "address";
  private static final String BINDINGS = "bindings";
  private static final String AMQP = "amqp";
  private static final String EXCHANGE = "exchange";
  private static final String NAME = "name";
  private static final String TYPE = "type";
  private static final String MESSAGE_TYPE = "messageType";
  private static final String QUEUE = "x-routewaste-queue";
  private static final String ARGUMENTS = "arguments";
  private static final String DIRECT = "direct";
  private static final String CHANNEL_REQUEST = "algorithmRequest";
  private static final String CHANNEL_RESULT = "algorithmResult";
  private static final String CHANNEL_REQUEST_DEAD_LETTER = "algorithmRequestDeadLetter";
  private static final String CHANNEL_RESULT_DEAD_LETTER = "algorithmResultDeadLetter";
  private static final String MESSAGE_REQUEST = "algorithmRequest";
  private static final String MESSAGE_STARTED = "algorithmStarted";
  private static final String MESSAGE_COMPLETED = "algorithmCompleted";
  private static final String MESSAGE_FAILED = "algorithmFailed";
  private static final String REQUEST_HEADERS = "requestHeaders";
  private static final String RESULT_HEADERS = "resultHeaders";
  private static final String HEADER_CONTRACT_VERSION_PROPERTY = "routewaste-contract-version";
  private static final String VERSION_SEPARATOR = "\\.";
  private static final int MAJOR_VERSION_INDEX = 0;
  private static final int RESULT_EXTENSION_INDEX = 1;
  private static final List<Path> SAMPLE_PAYLOADS =
      List.of(Path.of("payload-test.json"), Path.of("payload-two-facilities.json"));
  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
  };

  private final JsonNode contract = ContractDocuments.asyncApi();

  @Test
  void topologyMatchesTheContract() {
    this.assertChannel(CHANNEL_REQUEST, AlgorithmQueueTopology.EXCHANGE, AlgorithmQueueTopology.REQUEST_ROUTING_KEY,
        AlgorithmQueueTopology.REQUEST_QUEUE, AlgorithmQueueTopology.requestQueueArguments());
    this.assertChannel(CHANNEL_RESULT, AlgorithmQueueTopology.EXCHANGE, AlgorithmQueueTopology.RESULT_ROUTING_KEY,
        AlgorithmQueueTopology.RESULT_QUEUE, AlgorithmQueueTopology.resultQueueArguments());
    this.assertChannel(CHANNEL_REQUEST_DEAD_LETTER, AlgorithmQueueTopology.DEAD_LETTER_EXCHANGE,
        AlgorithmQueueTopology.REQUEST_DEAD_LETTER_ROUTING_KEY, AlgorithmQueueTopology.REQUEST_DEAD_LETTER_QUEUE,
        AlgorithmQueueTopology.deadLetterQueueArguments());
    this.assertChannel(CHANNEL_RESULT_DEAD_LETTER, AlgorithmQueueTopology.DEAD_LETTER_EXCHANGE,
        AlgorithmQueueTopology.RESULT_DEAD_LETTER_ROUTING_KEY, AlgorithmQueueTopology.RESULT_DEAD_LETTER_QUEUE,
        AlgorithmQueueTopology.deadLetterQueueArguments());
  }

  @Test
  void messageTypesMatchTheContract() {
    assertEquals(AlgorithmQueueTopology.TYPE_REQUEST, this.messageType(MESSAGE_REQUEST));
    assertEquals(AlgorithmQueueTopology.TYPE_STARTED, this.messageType(MESSAGE_STARTED));
    assertEquals(AlgorithmQueueTopology.TYPE_COMPLETED, this.messageType(MESSAGE_COMPLETED));
    assertEquals(AlgorithmQueueTopology.TYPE_FAILED, this.messageType(MESSAGE_FAILED));
  }

  @Test
  void contractVersionIsTheMajorVersionOfTheDocument() {
    String documentVersion = ContractDocuments.text(this.contract.path(INFO).path(VERSION));
    int major = Integer.parseInt(documentVersion.split(VERSION_SEPARATOR)[MAJOR_VERSION_INDEX]);

    assertEquals(major, AlgorithmQueueTopology.CONTRACT_VERSION);
    assertEquals(AlgorithmQueueTopology.CONTRACT_VERSION, this.requestHeaderProperties()
        .path(HEADER_CONTRACT_VERSION_PROPERTY).path(CONST).asInt());
    assertEquals(HEADER_CONTRACT_VERSION_PROPERTY, AlgorithmQueueTopology.HEADER_CONTRACT_VERSION);
  }

  @Test
  void headersAddedByTheWorkerAreDeclaredInTheContract() {
    JsonNode resultHeaders = this.contract.path(COMPONENTS).path(SCHEMAS).path(RESULT_HEADERS)
        .path(ALL_OF).path(RESULT_EXTENSION_INDEX).path(PROPERTIES);

    assertTrue(this.requestHeaderProperties().has(AlgorithmQueueTopology.HEADER_CONTRACT_VERSION));
    List.of(AlgorithmQueueTopology.HEADER_WORKER, AlgorithmQueueTopology.HEADER_ALGORITHM_STARTED_AT,
            AlgorithmQueueTopology.HEADER_ALGORITHM_FINISHED_AT)
        .forEach(header -> assertTrue(resultHeaders.has(header), header));
  }

  @Test
  void requestExampleAndSamplePayloadsFollowTheRequestSchema() {
    assertValid(ContractDocuments.REQUEST_SCHEMA, ContractDocuments.readJson(ContractDocuments.REQUEST_EXAMPLE));
    for (Path payload : SAMPLE_PAYLOADS) {
      assertValid(ContractDocuments.REQUEST_SCHEMA, ContractDocuments.parse(ContractDocuments.readText(payload)));
    }
  }

  @Test
  void solutionOfTheRequestExampleFollowsTheSolutionSchema() {
    String request = ContractDocuments.readText(ContractDocuments.resolve(ContractDocuments.REQUEST_EXAMPLE));

    JSONObject solution = AlgorithmPipeline.solve(request);

    assertValid(ContractDocuments.SOLUTION_SCHEMA, ContractDocuments.parse(solution.toString()));
    if (ContractDocuments.regenerate()) {
      ContractDocuments.write(ContractDocuments.SOLUTION_EXAMPLE, solution.toString());
    }
  }

  @Test
  void solutionExampleFollowsTheSolutionSchema() {
    assertValid(ContractDocuments.SOLUTION_SCHEMA, ContractDocuments.readJson(ContractDocuments.SOLUTION_EXAMPLE));
  }

  private static void assertValid(String schema, JsonNode document) {
    Set<String> errors = ContractDocuments.validate(schema, document);
    assertTrue(errors.isEmpty(), errors.toString());
  }

  private JsonNode requestHeaderProperties() {
    return this.contract.path(COMPONENTS).path(SCHEMAS).path(REQUEST_HEADERS).path(PROPERTIES);
  }

  private String messageType(String message) {
    return ContractDocuments.text(this.contract.path(COMPONENTS).path(MESSAGES).path(message)
        .path(BINDINGS).path(AMQP).path(MESSAGE_TYPE));
  }

  private void assertChannel(
      String channelName, String exchange, String routingKey, String queue, Map<String, Object> arguments) {
    JsonNode channel = this.contract.path(CHANNELS).path(channelName);
    JsonNode exchangeNode = channel.path(BINDINGS).path(AMQP).path(EXCHANGE);

    assertEquals(routingKey, ContractDocuments.text(channel.path(ADDRESS)), channelName);
    assertEquals(exchange, ContractDocuments.text(exchangeNode.path(NAME)), channelName);
    assertEquals(DIRECT, ContractDocuments.text(exchangeNode.path(TYPE)), channelName);
    assertEquals(queue, ContractDocuments.text(channel.path(QUEUE).path(NAME)), channelName);
    assertEquals(arguments, MAPPER.convertValue(channel.path(QUEUE).path(ARGUMENTS), MAP_TYPE), channelName);
  }
}
