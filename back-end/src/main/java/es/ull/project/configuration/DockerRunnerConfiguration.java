package es.ull.project.configuration;

import es.ull.project.adapter.docker.DockerAlgorithmExecutionDispatcher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Wires the Docker algorithm runner, only active with {@code algorithm.runner=docker}.
 *
 * <p>Its pool replaces the default {@code @Async} executor used before: the same 8 threads by
 * default (so the measurements stay comparable with the previous ones), but with a bounded queue,
 * so a burst of requests is rejected instead of piling up in memory.
 */
@Configuration
@ConditionalOnProperty(prefix = "algorithm", name = "runner", havingValue = "docker")
public class DockerRunnerConfiguration {

    private static final String THREAD_NAME_PREFIX = "algorithm-docker-";

    /**
     * Creates the pool that runs the algorithm containers.
     *
     * @param maxConcurrency containers run at the same time
     * @param queueCapacity  executions waiting for a thread before new ones are rejected
     * @return thread pool
     */
    @Bean(name = DockerAlgorithmExecutionDispatcher.EXECUTOR_BEAN_NAME)
    public ThreadPoolTaskExecutor dockerAlgorithmExecutor(
            @Value("${algorithm.docker.max-concurrency:8}") int maxConcurrency,
            @Value("${algorithm.docker.queue-capacity:100}") int queueCapacity) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(maxConcurrency);
        executor.setMaxPoolSize(maxConcurrency);
        executor.setQueueCapacity(queueCapacity);
        executor.setThreadNamePrefix(THREAD_NAME_PREFIX);
        executor.initialize();
        return executor;
    }
}
