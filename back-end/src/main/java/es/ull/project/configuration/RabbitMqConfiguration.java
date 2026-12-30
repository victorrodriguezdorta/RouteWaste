package es.ull.project.configuration;

import es.ull.project.adapter.messaging.rabbitmq.RabbitMqAlgorithmTopology;
import es.ull.project.adapter.messaging.rabbitmq.RabbitMqDemandTopology;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the RabbitMQ algorithm runner (default, {@code algorithm.runner=rabbitmq}).
 *
 * <p>Declares the exchanges, queues and bindings of {@link RabbitMqAlgorithmTopology}; Spring's
 * {@code RabbitAdmin} applies them every time the connection is (re)established. The algorithm
 * worker declares the same topology with the same arguments, so either side can start first.
 * Connection settings come from {@code spring.rabbitmq.*} (application.yml / environment).
 */
@Configuration
@ConditionalOnProperty(prefix = "algorithm", name = "runner", havingValue = "rabbitmq", matchIfMissing = true)
public class RabbitMqConfiguration {

    private static final boolean DURABLE = true;
    private static final boolean NOT_EXCLUSIVE = false;
    private static final boolean NOT_AUTO_DELETE = false;

    /**
     * Declares the algorithm exchanges, queues and bindings.
     *
     * @return declarables applied by RabbitAdmin on connection
     */
    @Bean
    public Declarables algorithmQueueTopology() {
        DirectExchange exchange = new DirectExchange(RabbitMqAlgorithmTopology.EXCHANGE, DURABLE, NOT_AUTO_DELETE);
        DirectExchange deadLetterExchange =
                new DirectExchange(RabbitMqAlgorithmTopology.DEAD_LETTER_EXCHANGE, DURABLE, NOT_AUTO_DELETE);
        Queue requests = new Queue(RabbitMqAlgorithmTopology.REQUEST_QUEUE, DURABLE, NOT_EXCLUSIVE, NOT_AUTO_DELETE,
                RabbitMqAlgorithmTopology.requestQueueArguments());
        Queue results = new Queue(RabbitMqAlgorithmTopology.RESULT_QUEUE, DURABLE, NOT_EXCLUSIVE, NOT_AUTO_DELETE,
                RabbitMqAlgorithmTopology.resultQueueArguments());
        Queue deadRequests = new Queue(RabbitMqAlgorithmTopology.REQUEST_DEAD_LETTER_QUEUE, DURABLE, NOT_EXCLUSIVE,
                NOT_AUTO_DELETE, RabbitMqAlgorithmTopology.deadLetterQueueArguments());
        Queue deadResults = new Queue(RabbitMqAlgorithmTopology.RESULT_DEAD_LETTER_QUEUE, DURABLE, NOT_EXCLUSIVE,
                NOT_AUTO_DELETE, RabbitMqAlgorithmTopology.deadLetterQueueArguments());
        Binding requestBinding = BindingBuilder.bind(requests).to(exchange)
                .with(RabbitMqAlgorithmTopology.REQUEST_ROUTING_KEY);
        Binding resultBinding = BindingBuilder.bind(results).to(exchange)
                .with(RabbitMqAlgorithmTopology.RESULT_ROUTING_KEY);
        Binding deadRequestBinding = BindingBuilder.bind(deadRequests).to(deadLetterExchange)
                .with(RabbitMqAlgorithmTopology.REQUEST_DEAD_LETTER_ROUTING_KEY);
        Binding deadResultBinding = BindingBuilder.bind(deadResults).to(deadLetterExchange)
                .with(RabbitMqAlgorithmTopology.RESULT_DEAD_LETTER_ROUTING_KEY);
        return new Declarables(exchange, deadLetterExchange, requests, results, deadRequests, deadResults,
                requestBinding, resultBinding, deadRequestBinding, deadResultBinding);
    }

    /**
     * Declares the demand prediction exchanges, queues and bindings (shared with the Python demand
     * workers, see {@link RabbitMqDemandTopology}).
     *
     * @return declarables applied by RabbitAdmin on connection
     */
    @Bean
    public Declarables demandQueueTopology() {
        DirectExchange exchange = new DirectExchange(RabbitMqDemandTopology.EXCHANGE, DURABLE, NOT_AUTO_DELETE);
        DirectExchange deadLetterExchange =
                new DirectExchange(RabbitMqDemandTopology.DEAD_LETTER_EXCHANGE, DURABLE, NOT_AUTO_DELETE);
        Queue requests = new Queue(RabbitMqDemandTopology.REQUEST_QUEUE, DURABLE, NOT_EXCLUSIVE, NOT_AUTO_DELETE,
                RabbitMqDemandTopology.requestQueueArguments());
        Queue results = new Queue(RabbitMqDemandTopology.RESULT_QUEUE, DURABLE, NOT_EXCLUSIVE, NOT_AUTO_DELETE,
                RabbitMqDemandTopology.resultQueueArguments());
        Queue deadRequests = new Queue(RabbitMqDemandTopology.REQUEST_DEAD_LETTER_QUEUE, DURABLE, NOT_EXCLUSIVE,
                NOT_AUTO_DELETE, RabbitMqDemandTopology.deadLetterQueueArguments());
        Queue deadResults = new Queue(RabbitMqDemandTopology.RESULT_DEAD_LETTER_QUEUE, DURABLE, NOT_EXCLUSIVE,
                NOT_AUTO_DELETE, RabbitMqDemandTopology.deadLetterQueueArguments());
        Binding requestBinding = BindingBuilder.bind(requests).to(exchange)
                .with(RabbitMqDemandTopology.REQUEST_ROUTING_KEY);
        Binding resultBinding = BindingBuilder.bind(results).to(exchange)
                .with(RabbitMqDemandTopology.RESULT_ROUTING_KEY);
        Binding deadRequestBinding = BindingBuilder.bind(deadRequests).to(deadLetterExchange)
                .with(RabbitMqDemandTopology.REQUEST_DEAD_LETTER_ROUTING_KEY);
        Binding deadResultBinding = BindingBuilder.bind(deadResults).to(deadLetterExchange)
                .with(RabbitMqDemandTopology.RESULT_DEAD_LETTER_ROUTING_KEY);
        return new Declarables(exchange, deadLetterExchange, requests, results, deadRequests, deadResults,
                requestBinding, resultBinding, deadRequestBinding, deadResultBinding);
    }
}
