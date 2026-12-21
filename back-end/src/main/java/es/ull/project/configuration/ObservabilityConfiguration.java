package es.ull.project.configuration;

import es.ull.project.adapter.observability.OpenTelemetryAlgorithmExecutionTelemetry;
import es.ull.project.application.repository.algorithm.AlgorithmRunner;
import es.ull.project.application.repository.observability.AlgorithmExecutionTelemetry;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.OpenTelemetry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires observability (traces, metrics, logs).
 *
 * <p>Telemetry is produced by the OpenTelemetry Java agent, attached in Docker through
 * {@code JAVA_TOOL_OPTIONS} (see docker-compose.yml). The agent instruments HTTP, MongoDB,
 * {@code @Async} and logs automatically and installs itself as {@link GlobalOpenTelemetry}, which this
 * configuration reuses for the custom algorithm execution telemetry. Without the agent the global
 * instance is a no-op, so the back-end behaves exactly as before.
 */
@Configuration
public class ObservabilityConfiguration {

    /**
     * Exposes the OpenTelemetry instance installed by the Java agent (no-op without it).
     *
     * @return global OpenTelemetry instance
     */
    @Bean
    public OpenTelemetry openTelemetry() {
        return GlobalOpenTelemetry.get();
    }

    /**
     * Creates the algorithm execution telemetry adapter.
     *
     * @param openTelemetry   OpenTelemetry instance
     * @param algorithmRunner runner in use, whose name labels every measurement
     * @return telemetry adapter
     */
    @Bean
    public AlgorithmExecutionTelemetry algorithmExecutionTelemetry(
            OpenTelemetry openTelemetry, AlgorithmRunner algorithmRunner) {
        return new OpenTelemetryAlgorithmExecutionTelemetry(openTelemetry, algorithmRunner.getRunnerName());
    }
}
