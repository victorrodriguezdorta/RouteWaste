package es.ull.project.adapter.messaging.rabbitmq;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import es.ull.project.contract.ContractDocuments;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

/**
 * Checks {@link RabbitMqDemandTopology} against {@code contract/demand-asyncapi.yaml}, the contract
 * shared with the Python demand worker (which runs the same checks in {@code tests/test_contract.py}).
 */
class DemandMessagingContractTests {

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
    private static final String CHANNEL_REQUEST = "demandRequest";
    private static final String CHANNEL_RESULT = "demandResult";
    private static final String CHANNEL_REQUEST_DEAD_LETTER = "demandRequestDeadLetter";
    private static final String CHANNEL_RESULT_DEAD_LETTER = "demandResultDeadLetter";
    private static final String MESSAGE_REQUEST = "demandRequest";
    private static final String MESSAGE_COMPLETED = "demandCompleted";
    private static final String MESSAGE_FAILED = "demandFailed";
    private static final String REQUEST_HEADERS = "requestHeaders";
    private static final String RESULT_HEADERS = "resultHeaders";
    private static final String HEADER_CONTRACT_VERSION_PROPERTY = "routewaste-contract-version";
    private static final String VERSION_SEPARATOR = "\\.";
    private static final int MAJOR_VERSION_INDEX = 0;
    private static final int RESULT_EXTENSION_INDEX = 1;
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final JsonNode contract = ContractDocuments.demandAsyncApi();

    /**
     * Should use the exchanges, routing keys, queues and queue arguments of the contract.
     */
    @Test
    void topologyMatchesTheContract() {
        this.assertChannel(CHANNEL_REQUEST, RabbitMqDemandTopology.EXCHANGE, RabbitMqDemandTopology.REQUEST_ROUTING_KEY,
                RabbitMqDemandTopology.REQUEST_QUEUE, RabbitMqDemandTopology.requestQueueArguments());
        this.assertChannel(CHANNEL_RESULT, RabbitMqDemandTopology.EXCHANGE, RabbitMqDemandTopology.RESULT_ROUTING_KEY,
                RabbitMqDemandTopology.RESULT_QUEUE, RabbitMqDemandTopology.resultQueueArguments());
        this.assertChannel(CHANNEL_REQUEST_DEAD_LETTER, RabbitMqDemandTopology.DEAD_LETTER_EXCHANGE,
                RabbitMqDemandTopology.REQUEST_DEAD_LETTER_ROUTING_KEY, RabbitMqDemandTopology.REQUEST_DEAD_LETTER_QUEUE,
                RabbitMqDemandTopology.deadLetterQueueArguments());
        this.assertChannel(CHANNEL_RESULT_DEAD_LETTER, RabbitMqDemandTopology.DEAD_LETTER_EXCHANGE,
                RabbitMqDemandTopology.RESULT_DEAD_LETTER_ROUTING_KEY, RabbitMqDemandTopology.RESULT_DEAD_LETTER_QUEUE,
                RabbitMqDemandTopology.deadLetterQueueArguments());
    }

    /**
     * Should use the message types of the contract.
     */
    @Test
    void messageTypesMatchTheContract() {
        assertEquals(RabbitMqDemandTopology.TYPE_REQUEST, this.messageType(MESSAGE_REQUEST));
        assertEquals(RabbitMqDemandTopology.TYPE_COMPLETED, this.messageType(MESSAGE_COMPLETED));
        assertEquals(RabbitMqDemandTopology.TYPE_FAILED, this.messageType(MESSAGE_FAILED));
    }

    /**
     * Should send the major version of the demand contract document.
     */
    @Test
    void contractVersionIsTheMajorVersionOfTheDocument() {
        String documentVersion = ContractDocuments.text(this.contract.path(INFO).path(VERSION));
        int major = Integer.parseInt(documentVersion.split(VERSION_SEPARATOR)[MAJOR_VERSION_INDEX]);

        assertEquals(major, RabbitMqDemandTopology.CONTRACT_VERSION);
        assertEquals(RabbitMqDemandTopology.CONTRACT_VERSION, this.requestHeaderProperties()
                .path(HEADER_CONTRACT_VERSION_PROPERTY).path(CONST).asInt());
        assertEquals(HEADER_CONTRACT_VERSION_PROPERTY, RabbitMqDemandTopology.HEADER_CONTRACT_VERSION);
    }

    /**
     * Should only use headers declared in the contract.
     */
    @Test
    void headersAreDeclaredInTheContract() {
        JsonNode requestHeaders = this.requestHeaderProperties();
        JsonNode resultHeaders = this.contract.path(COMPONENTS).path(SCHEMAS).path(RESULT_HEADERS)
                .path(ALL_OF).path(RESULT_EXTENSION_INDEX).path(PROPERTIES);
        List<String> sentByTheBackEnd = List.of(
                RabbitMqDemandTopology.HEADER_CONTRACT_VERSION,
                RabbitMqAlgorithmTopology.HEADER_PLAN_ID,
                RabbitMqAlgorithmTopology.HEADER_DEMAND_REQUESTED_AT);
        List<String> addedByTheWorker = List.of(
                RabbitMqDemandTopology.HEADER_DEMAND_WORKER,
                RabbitMqDemandTopology.HEADER_DEMAND_STARTED_AT,
                RabbitMqDemandTopology.HEADER_DEMAND_FINISHED_AT);

        sentByTheBackEnd.forEach(header -> assertTrue(requestHeaders.has(header), header));
        addedByTheWorker.forEach(header -> assertTrue(resultHeaders.has(header), header));
    }

    private JsonNode requestHeaderProperties() {
        return this.contract.path(COMPONENTS).path(SCHEMAS).path(REQUEST_HEADERS).path(PROPERTIES);
    }

    private String messageType(String message) {
        return ContractDocuments.text(this.contract.path(COMPONENTS).path(MESSAGES).path(message)
                .path(BINDINGS).path(AMQP).path(MESSAGE_TYPE));
    }

    private void assertChannel(String channelName, String exchange, String routingKey, String queue,
            Map<String, Object> arguments) {
        JsonNode channel = this.contract.path(CHANNELS).path(channelName);
        JsonNode exchangeNode = channel.path(BINDINGS).path(AMQP).path(EXCHANGE);

        assertEquals(routingKey, ContractDocuments.text(channel.path(ADDRESS)), channelName);
        assertEquals(exchange, ContractDocuments.text(exchangeNode.path(NAME)), channelName);
        assertEquals(DIRECT, ContractDocuments.text(exchangeNode.path(TYPE)), channelName);
        assertEquals(queue, ContractDocuments.text(channel.path(QUEUE).path(NAME)), channelName);
        assertEquals(arguments, MAPPER.convertValue(channel.path(QUEUE).path(ARGUMENTS), MAP_TYPE), channelName);
    }
}
