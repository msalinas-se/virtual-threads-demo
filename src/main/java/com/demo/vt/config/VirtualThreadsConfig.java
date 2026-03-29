package com.demo.vt.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.core.task.support.TaskExecutorAdapter;
import org.springframework.scheduling.annotation.EnableAsync;

import java.util.concurrent.Executors;

/**
 * Enables virtual threads for all Spring MVC request handling.
 *
 * <p>With {@code spring.threads.virtual.enabled=true} in application.yml,
 * Spring Boot 3.2+ automatically configures Tomcat to use virtual threads
 * for request processing. Each HTTP request gets its own virtual thread —
 * no thread pool starvation under high concurrency.
 *
 * <p>This config additionally provides a virtual-thread executor for
 * Spring's async task infrastructure.
 */
@Configuration
@EnableAsync
public class VirtualThreadsConfig {

    @Bean
    public AsyncTaskExecutor applicationTaskExecutor() {
        return new TaskExecutorAdapter(Executors.newVirtualThreadPerTaskExecutor());
    }
}
