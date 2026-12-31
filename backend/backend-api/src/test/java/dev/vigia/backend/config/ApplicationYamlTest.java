package dev.vigia.backend.config;

import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySourcesPropertyResolver;
import org.springframework.core.io.FileSystemResource;

import static org.assertj.core.api.Assertions.assertThat;

/** El application.yaml de main, que en los demás tests queda tapado por el de test. Sin variables de entorno. */
@DisplayName("application.yaml de producción")
class ApplicationYamlTest {

    @ParameterizedTest
    @ValueSource(strings = { "client-id", "client-secret", "redirect-uri", "token-key" })
    @DisplayName("Las variables de Google Calendar son opcionales")
    void googleCalendarOpcional(String propiedad) throws Exception {
        assertThat(propiedades().getProperty("app.google-calendar." + propiedad)).isEmpty();
    }

    @Test
    @DisplayName("Los @Scheduled tienen un hilo cada uno: los dos heartbeats de SSE y la sincronización con Google")
    void hilosDelScheduler() throws Exception {
        assertThat(propiedades().getProperty("spring.task.scheduling.pool.size", Integer.class))
                .isGreaterThanOrEqualTo(3);
    }

    private static PropertySourcesPropertyResolver propiedades() throws Exception {
        MutablePropertySources fuentes = new MutablePropertySources();
        new YamlPropertySourceLoader()
                .load("main", new FileSystemResource(Path.of("src/main/resources/application.yaml")))
                .forEach(fuentes::addLast);
        return new PropertySourcesPropertyResolver(fuentes);
    }
}
