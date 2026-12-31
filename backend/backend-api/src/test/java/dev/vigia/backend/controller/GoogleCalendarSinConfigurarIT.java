package dev.vigia.backend.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import static org.assertj.core.api.Assertions.assertThat;

/** El contexto de los IT no define las variables de Google Calendar: que levante ya es parte de lo que se prueba. */
@DisplayName("Google Calendar sin configurar — IT")
class GoogleCalendarSinConfigurarIT extends SeguridadItBase {

    @Test
    @DisplayName("El estado es NO_DISPONIBLE")
    void estadoNoDisponible() throws Exception {
        MvcResult resultado = pedir("GET", "", null);

        assertThat(resultado.getResponse().getStatus()).isEqualTo(200);
        assertThat(leer(resultado)).isEqualTo(objectMapper.readTree(
                "{\"estado\":\"NO_DISPONIBLE\",\"email\":null,\"envioActivo\":false,\"lecturaActiva\":false}"));
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource(delimiter = '|', value = {
            "POST   | /autorizacion | {}",
            "POST   | /conexion     | {\"code\":\"x\",\"state\":\"x\"}",
            "PATCH  | ''            | {\"envioActivo\":true}",
            "DELETE | ''            |",
            "GET    | /eventos?desde=2026-05-01&hasta=2026-05-31 |"
    })
    @DisplayName("Los demás endpoints dan 503 con mensaje")
    void demasEndpoints(String metodo, String ruta, String cuerpo) throws Exception {
        MvcResult resultado = pedir(metodo, ruta, cuerpo);

        assertThat(resultado.getResponse().getStatus()).isEqualTo(503);
        assertThat(leer(resultado).path("message").asText()).contains("no está disponible");
    }

    private MvcResult pedir(String metodo, String ruta, String cuerpo) throws Exception {
        var request = MockMvcRequestBuilders.request(HttpMethod.valueOf(metodo), "/api/v1/google-calendar" + ruta)
                .header("Authorization", bearer("camperoA"));
        return mockMvc.perform(cuerpo == null ? request
                : request.contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andReturn();
    }
}
