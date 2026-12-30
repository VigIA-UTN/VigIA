package dev.vigia.backend.security;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;

import javax.crypto.spec.SecretKeySpec;

import org.springframework.security.crypto.encrypt.AesBytesEncryptor;
import org.springframework.security.crypto.encrypt.AesBytesEncryptor.CipherAlgorithm;
import org.springframework.security.crypto.keygen.KeyGenerators;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import dev.vigia.backend.config.GoogleCalendarProperties;

/** Cifra el refresh token de Google que se guarda en la base: AES-GCM con un IV al azar por valor, que va adelante. */
@Component
public class CifradorTokenGoogle {

    private static final int BYTES_CLAVE = 32;
    private static final int BYTES_IV = 12;

    /** Null si no hay clave: la conexión con Google Calendar no está disponible. */
    private final AesBytesEncryptor aes;

    public CifradorTokenGoogle(GoogleCalendarProperties propiedades) {
        this.aes = StringUtils.hasText(propiedades.tokenKey())
                ? new AesBytesEncryptor(new SecretKeySpec(clave(propiedades.tokenKey()), "AES"),
                        KeyGenerators.secureRandom(BYTES_IV), CipherAlgorithm.GCM)
                : null;
    }

    // Una clave mal copiada frena el arranque, en vez de fallar cuando alguien se conecte.
    private static byte[] clave(String base64) {
        byte[] clave;
        try {
            clave = Base64.getDecoder().decode(base64.trim());
        } catch (IllegalArgumentException e) {
            clave = new byte[0];
        }
        if (clave.length != BYTES_CLAVE) {
            throw new IllegalStateException(
                    "GOOGLE_TOKEN_KEY tiene que ser una clave de 32 bytes en base64 (openssl rand -base64 32)");
        }
        return clave;
    }

    public String cifrar(String token) {
        return Base64.getEncoder().encodeToString(aes.encrypt(token.getBytes(StandardCharsets.UTF_8)));
    }

    /** Vacío si no hay token o si se cifró con otra clave. */
    public Optional<String> descifrar(String cifrado) {
        if (cifrado == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(new String(aes.decrypt(Base64.getDecoder().decode(cifrado)), StandardCharsets.UTF_8));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }
}
