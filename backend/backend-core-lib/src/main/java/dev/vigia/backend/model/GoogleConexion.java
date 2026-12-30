package dev.vigia.backend.model;

import java.time.LocalDateTime;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.DynamicUpdate;

/**
 * La cuenta de Google que un usuario conectó para el calendario. No tiene que ver con el login con Google.
 * <p>
 * DynamicUpdate: el usuario cambia sus preferencias mientras la sincronización anota sus reintentos, y un UPDATE con
 * todas las columnas pisaría lo del otro.
 */
@Entity
@Table(name = "google_conexiones")
@DynamicUpdate
@Getter
@Setter
@NoArgsConstructor
public class GoogleConexion {

    @Id
    @Column(name = "usuario_id")
    private Long usuarioId;

    @Column(name = "google_email", nullable = false, length = 320)
    private String googleEmail;

    /** Null solo en RECONECTAR. */
    @Column(name = "refresh_token_cifrado", length = 2048)
    private String refreshTokenCifrado;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private EstadoGoogleConexion estado;

    // Las tres son BOOLEAN de verdad, no el SMALLINT del converter que se aplica solo.
    @Convert(disableConversion = true)
    @Column(name = "envio_activo", nullable = false)
    private boolean envioActivo;

    /** Lo que el usuario autorizó en Google. */
    @Convert(disableConversion = true)
    @Column(name = "lectura_permitida", nullable = false)
    private boolean lecturaPermitida;

    /** Lo que el usuario eligió ver en VigIA; nunca es true sin el permiso. */
    @Convert(disableConversion = true)
    @Column(name = "lectura_activa", nullable = false)
    private boolean lecturaActiva;

    /** Fallos seguidos de la sincronización. */
    @Column(nullable = false)
    private int intentos;

    /** Hasta cuándo espera después de una falla, o hasta cuándo tiene el turno quien está sincronizando. */
    @Column(name = "proximo_intento")
    private LocalDateTime proximoIntento;
}
