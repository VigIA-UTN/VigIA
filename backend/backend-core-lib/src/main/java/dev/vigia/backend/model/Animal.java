package dev.vigia.backend.model;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "animales")
@Getter
@Setter
@NoArgsConstructor
public class Animal {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "establecimiento_id")
    @Setter(AccessLevel.NONE)
    private Establecimiento establecimiento;

    /**
     * Su nodo en el grafo de pedigrí. Lo crea el alta ({@link #crearIndividuo()}) por cualquier camino: API, Excel,
     * DataInitializer o tests. La FK está de este lado para que sea lazy de verdad: del lado inverso, Hibernate haría
     * una consulta extra por cada animal de cada listado.
     */
    @OneToOne(fetch = FetchType.LAZY, cascade = CascadeType.ALL, optional = false)
    @JoinColumn(name = "individuo_id", nullable = false, unique = true)
    private IndividuoGenealogia individuo;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "caravana_id")
    private Caravana caravana;

    @OneToOne(mappedBy = "animal", fetch = FetchType.LAZY, cascade = CascadeType.ALL, orphanRemoval = true)
    private PerfilReferencia perfilReferencia;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "rodeo_lote_id")
    private RodeoLote rodeoLote;

    @Column(name = "id_caravana_oficial")
    private String idCaravanaOficial;

    private String alias;

    @Column(name = "fecha_nacimiento")
    private LocalDate fechaNacimiento;

    private String raza;

    // Default en Java además del de la migración: los tests H2 arman el esquema desde la entidad, sin Flyway.
    @Column(nullable = false, length = 10)
    @Enumerated(EnumType.STRING)
    private Sexo sexo = Sexo.HEMBRA;

    @Column(name = "estado_actual")
    @Enumerated(EnumType.STRING)
    private EstadoAnimal estadoActual;

    @Column(name = "fecha_alta")
    private LocalDate fechaAlta;

    @OneToMany(mappedBy = "animal", fetch = FetchType.LAZY)
    @OrderBy("fechaRegistro DESC, id DESC")
    private List<EstadoReproductivo> estadosReproductivos = new ArrayList<>();

    @OneToMany(mappedBy = "animal", fetch = FetchType.LAZY)
    @OrderBy("fechaRegistro DESC, id DESC")
    private List<EstadoSalud> estadosSalud = new ArrayList<>();

    @OneToMany(mappedBy = "animal", fetch = FetchType.LAZY, cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("fecha DESC")
    private List<RegistroPeso> registrosPeso = new ArrayList<>();

    @OneToMany(mappedBy = "animal", fetch = FetchType.LAZY, cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("fecha DESC")
    private List<Diagnostico> diagnosticos = new ArrayList<>();

    @OneToMany(mappedBy = "animal", fetch = FetchType.LAZY, cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("fecha DESC")
    private List<RegistroCohesion> registrosCohesion = new ArrayList<>();

    /** El individuo es del mismo establecimiento que el animal: el grafo se lee por establecimiento. */
    public void setEstablecimiento(Establecimiento establecimiento) {
        this.establecimiento = establecimiento;
        if (individuo != null) {
            individuo.setEstablecimiento(establecimiento);
        }
    }

    @PrePersist
    void crearIndividuo() {
        if (individuo == null) {
            individuo = new IndividuoGenealogia(establecimiento);
        }
    }

    public Animal(Establecimiento establecimiento, RodeoLote rodeoLote) {
        this.establecimiento = establecimiento;
        this.rodeoLote = rodeoLote;
        this.fechaAlta = LocalDate.now();
    }
}
