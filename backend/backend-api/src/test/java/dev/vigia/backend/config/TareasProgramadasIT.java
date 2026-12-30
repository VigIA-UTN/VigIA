package dev.vigia.backend.config;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import dev.vigia.backend.IntegracionBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.config.ScheduledTaskHolder;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Tareas programadas de la API — IT")
class TareasProgramadasIT extends IntegracionBase {

    @Autowired
    private ScheduledTaskHolder tareas;

    @Autowired
    @Qualifier("taskScheduler")
    private ThreadPoolTaskScheduler scheduler;

    @Autowired
    private GenericApplicationContext spring;

    @Value("${spring.task.scheduling.pool.size}")
    private int hilosConfigurados;

    @Test
    @DisplayName("La sincronización con Google está programada")
    void sincronizacionProgramada() {
        assertThat(tareas.getScheduledTasks()).extracting(Object::toString)
                .contains("dev.vigia.backend.service.GoogleSincronizacionService.sincronizar");
    }

    @Test
    @DisplayName("Los @Scheduled corren en el scheduler propio, con los hilos configurados, y no en el del WebSocket")
    void schedulerPropio() throws Exception {
        spring.registerBean("sonda", Sonda.class);
        try {
            assertThat(spring.getBean(Sonda.class).hilo.get(10, TimeUnit.SECONDS)).startsWith(scheduler.getThreadNamePrefix())
                    .doesNotStartWith("MessageBroker");
        } finally {
            spring.removeBeanDefinition("sonda");
        }
        assertThat(hilosConfigurados).isGreaterThan(1);
        assertThat(scheduler.getScheduledThreadPoolExecutor().getCorePoolSize()).isEqualTo(hilosConfigurados);
    }

    /** Spring la programa igual que a cualquier bean con un @Scheduled. */
    static class Sonda {

        private final CompletableFuture<String> hilo = new CompletableFuture<>();

        @Scheduled(fixedDelay = 1, timeUnit = TimeUnit.DAYS)
        void correr() {
            hilo.complete(Thread.currentThread().getName());
        }
    }
}
