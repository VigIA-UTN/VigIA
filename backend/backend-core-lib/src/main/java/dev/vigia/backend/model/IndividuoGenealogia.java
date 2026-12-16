package dev.vigia.backend.model;

import java.time.LocalDate;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/**
 * Un nodo del grafo de pedigrí del establecimiento: cada animal del campo tiene uno (lo crea {@link Animal} al darse
 * de alta) y apunta a su madre y su padre, que pueden ser otros animales o registros externos (toros de IA,
 * ancestros que nunca estuvieron en el campo). Null en madre o padre es "desconocido".
 */
@Entity
@Table(name = "individuos_genealogia")
@Getter
@Setter
@NoArgsConstructor
public class IndividuoGenealogia {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "establecimiento_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Establecimiento establecimiento;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "madre_id")
    private IndividuoGenealogia madre;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "padre_id")
    private IndividuoGenealogia padre;

    // ── Solo de los registros externos: un animal del campo los lee de animales ──

    private String nombre;

    @Column(name = "codigo_naab")
    @Setter(AccessLevel.NONE)
    private String codigoNaab;

    @Column(name = "codigo_naab_normalizado")
    @Setter(AccessLevel.NONE)
    private String codigoNaabNormalizado;

    private String registro;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private Sexo sexo;

    private String raza;

    @Column(name = "fecha_nacimiento")
    private LocalDate fechaNacimiento;

    // Columna BOOLEAN de verdad (como perimetro.zona_estricta), no el SMALLINT del converter que se aplica solo.
    @Convert(disableConversion = true)
    @Column(name = "disponible_servicio", nullable = false)
    private boolean disponibleServicio;

    /** Guarda el código como se escribió y su forma normalizada, que es la que se compara. */
    public void setCodigoNaab(String codigoNaab) {
        this.codigoNaab = codigoNaab == null || codigoNaab.isBlank() ? null : codigoNaab.trim();
        this.codigoNaabNormalizado = normalizarNaab(codigoNaab);
    }

    /**
     * Sin espacios, en mayúsculas y sin los ceros a la izquierda del número del centro de IA: 007HO12345 y 7ho 12345
     * son el mismo toro. Null si viene vacío.
     */
    public static String normalizarNaab(String codigo) {
        if (codigo == null || codigo.isBlank()) {
            return null;
        }
        return codigo.replaceAll("\\s+", "").toUpperCase().replaceFirst("^0+(?=\\d)", "");
    }

    public IndividuoGenealogia(Establecimiento establecimiento) {
        this.establecimiento = establecimiento;
    }
}
