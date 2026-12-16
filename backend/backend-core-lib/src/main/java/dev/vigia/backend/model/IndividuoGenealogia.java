package dev.vigia.backend.model;

import jakarta.persistence.*;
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

    public IndividuoGenealogia(Establecimiento establecimiento) {
        this.establecimiento = establecimiento;
    }
}
