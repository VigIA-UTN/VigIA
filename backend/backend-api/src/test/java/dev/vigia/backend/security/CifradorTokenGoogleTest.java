package dev.vigia.backend.security;

import java.util.Base64;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import dev.vigia.backend.config.GoogleCalendarProperties;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("CifradorTokenGoogle — clave y cifrado del token de Google")
class CifradorTokenGoogleTest {

    private static final String CLAVE = Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes());
    private static final String OTRA = Base64.getEncoder().encodeToString("fedcba9876543210fedcba9876543210".getBytes());

    @EnableConfigurationProperties(GoogleCalendarProperties.class)
    static class Configuracion {
    }

    private static ApplicationContextRunner arrancarCon(String clave) {
        return new ApplicationContextRunner()
                .withUserConfiguration(Configuracion.class, CifradorTokenGoogle.class)
                .withPropertyValues("app.google-calendar.token-key=" + clave);
    }

    // En base64: 31 bytes, 33 bytes y 32 caracteres hexadecimales, que son 24 bytes. El último no es base64.
    @ParameterizedTest
    @ValueSource(strings = { "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZQ==",
            "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWYw", "0123456789abcdef0123456789abcdef", "no-es-base64!" })
    @DisplayName("Una clave que no son 32 bytes en base64 frena el arranque, con un mensaje claro y sin mostrarla")
    void claveInvalida(String clave) {
        arrancarCon(clave).run(contexto -> assertThat(contexto.getStartupFailure())
                .hasStackTraceContaining("GOOGLE_TOKEN_KEY tiene que ser una clave de 32 bytes en base64")
                .satisfies(falla -> assertThat(trazaCompleta(falla)).doesNotContain(clave)));
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "   " })
    @DisplayName("Sin clave arranca igual")
    void sinClave(String clave) {
        arrancarCon(clave).run(contexto -> assertThat(contexto).hasNotFailed());
    }

    @Test
    @DisplayName("Lo cifrado no muestra el token, cambia en cada vez y se lee solo entero y con la misma clave")
    void cifrado() {
        arrancarCon(CLAVE).run(contexto -> {
            CifradorTokenGoogle cifrador = contexto.getBean(CifradorTokenGoogle.class);
            String cifrado = cifrador.cifrar("1//token-ñ");

            assertThat(new String(Base64.getDecoder().decode(cifrado))).doesNotContain("token");
            assertThat(cifrador.cifrar("1//token-ñ")).isNotEqualTo(cifrado);
            assertThat(cifrador.descifrar(cifrado)).contains("1//token-ñ");

            byte[] alterado = Base64.getDecoder().decode(cifrado);
            alterado[alterado.length - 1] ^= 1;
            assertThat(cifrador.descifrar(Base64.getEncoder().encodeToString(alterado))).isEmpty();
            arrancarCon(OTRA).run(otro -> assertThat(otro.getBean(CifradorTokenGoogle.class).descifrar(cifrado))
                    .isEmpty());
        });
    }

    private static String trazaCompleta(Throwable falla) {
        java.io.StringWriter traza = new java.io.StringWriter();
        falla.printStackTrace(new java.io.PrintWriter(traza));
        return traza.toString();
    }
}
