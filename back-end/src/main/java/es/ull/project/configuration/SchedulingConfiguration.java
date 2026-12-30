package es.ull.project.configuration;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Enables scheduled tasks: the SSE heartbeat and the watchdog that fails algorithm executions
 * stuck in progress.
 */
@Configuration
@EnableScheduling
public class SchedulingConfiguration {
}
