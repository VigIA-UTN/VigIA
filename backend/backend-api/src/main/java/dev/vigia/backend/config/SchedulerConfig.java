package dev.vigia.backend.config;

import org.springframework.boot.task.ThreadPoolTaskSchedulerBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * El scheduler de los {@code @Scheduled}, con lo que diga {@code spring.task.scheduling}. Sin este bean no se tiene en
 * cuenta: Spring Boot no crea el suyo porque {@link WebSocketConfig} ya trae uno, con un hilo por CPU, y en un
 * contenedor de una CPU una llamada lenta a Google frenaría los heartbeats de SSE. {@code @Scheduled} lo elige por el
 * nombre.
 */
@Configuration
public class SchedulerConfig {

    @Bean
    ThreadPoolTaskScheduler taskScheduler(ThreadPoolTaskSchedulerBuilder builder) {
        return builder.build();
    }
}
