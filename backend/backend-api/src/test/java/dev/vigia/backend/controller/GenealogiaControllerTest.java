package dev.vigia.backend.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.vigia.backend.dto.AnimalRequest;
import dev.vigia.backend.dto.AuthRequest;
import dev.vigia.backend.model.Animal;
import dev.vigia.backend.model.Empleado;
import dev.vigia.backend.model.Establecimiento;
import dev.vigia.backend.model.EstadoAnimal;
import dev.vigia.backend.model.RodeoLote;
import dev.vigia.backend.model.Rol;
import dev.vigia.backend.model.Sexo;
import dev.vigia.backend.model.Usuario;
import dev.vigia.backend.repository.AnimalRepository;
import dev.vigia.backend.repository.EstablecimientoRepository;
import dev.vigia.backend.repository.RodeoLoteRepository;
import dev.vigia.backend.repository.UsuarioRepository;
import dev.vigia.backend.service.AuthService;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@DisplayName("GenealogiaController — progenitores y opciones del selector")
class GenealogiaControllerTest {

    @MockBean
    private ConnectionFactory connectionFactory;

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private AuthService authService;
    @Autowired
    private UsuarioRepository usuarioRepository;
    @Autowired
    private EstablecimientoRepository establecimientoRepository;
    @Autowired
    private RodeoLoteRepository rodeoLoteRepository;
    @Autowired
    private AnimalRepository animalRepository;
    @Autowired
    private EntityManager entityManager;

    private Establecimiento est;
    private RodeoLote rodeo;
    private Establecimiento otroEst;
    private String productorToken;
    private String veterinarioToken;
    private String camperoToken;

    @BeforeEach
    void setUp() throws Exception {
        authService.clearCacheForTests();
        Usuario productor = usuario("gen-productor@vigia.dev", Rol.PRODUCTOR);
        Usuario veterinario = usuario("gen-vet@vigia.dev", Rol.VETERINARIO);
        Usuario campero = usuario("gen-campero@vigia.dev", Rol.CAMPERO);
        est = establecimiento("Genealogía Test", productor, veterinario, campero);
        otroEst = establecimiento("Genealogía Otro", usuario("gen-otro@vigia.dev", Rol.PRODUCTOR));
        rodeo = rodeoLoteRepository.save(rodeoDe(est));

        productorToken = token("gen-productor@vigia.dev");
        veterinarioToken = token("gen-vet@vigia.dev");
        camperoToken = token("gen-campero@vigia.dev");
    }

    // ── Armado ───────────────────────────────────────────────────────────────

    private Usuario usuario(String email, Rol rol) {
        Usuario u = new Usuario();
        u.setEmail(email);
        u.setPasswordHash(passwordEncoder.encode("clave123"));
        u.setNombre(email);
        u.setRol(rol);
        u.setActivo(true);
        return usuarioRepository.save(u);
    }

    private Establecimiento establecimiento(String nombre, Usuario... empleados) {
        Establecimiento e = new Establecimiento();
        e.setNombre(nombre);
        e.setLatitud(-34.0);
        e.setLongitud(-58.0);
        e.setActivo(true);
        e.setFechaAlta(LocalDate.now());
        e.setEmpleados(new ArrayList<>());
        for (Usuario u : empleados) {
            e.getEmpleados().add(new Empleado(e, u));
        }
        return establecimientoRepository.save(e);
    }

    private static RodeoLote rodeoDe(Establecimiento e) {
        RodeoLote r = new RodeoLote(e);
        r.setNombre("Rodeo " + e.getNombre());
        return r;
    }

    private String token(String email) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AuthRequest(email, "clave123"))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(r.getResponse().getContentAsString()).get("token").asText();
    }

    private Animal animal(Establecimiento e, String id, Sexo sexo, LocalDate nacimiento) {
        Animal a = new Animal(e, e == est ? rodeo : rodeoLoteRepository.save(rodeoDe(e)));
        a.setIdCaravanaOficial(id);
        a.setSexo(sexo);
        a.setFechaNacimiento(nacimiento);
        a.setEstadoActual(EstadoAnimal.ACTIVO);
        return animalRepository.save(a);
    }

    private Animal vaca(String id) {
        return animal(est, id, Sexo.HEMBRA, LocalDate.of(2018, 1, 1));
    }

    private Animal toro(String id) {
        return animal(est, id, Sexo.MACHO, LocalDate.of(2017, 1, 1));
    }

    private Animal ternero(String id) {
        return animal(est, id, Sexo.HEMBRA, LocalDate.of(2023, 1, 1));
    }

    private ResultActions editarProgenitores(String token, Animal hijo, Animal madre, Animal padre) throws Exception {
        Map<String, Object> cuerpo = new HashMap<>();
        cuerpo.put("madreId", madre != null ? madre.getIndividuo().getId() : null);
        cuerpo.put("padreId", padre != null ? padre.getIndividuo().getId() : null);
        return mockMvc.perform(put("/api/v1/animales/" + hijo.getId() + "/genealogia")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(cuerpo)));
    }

    private void rechaza(Animal hijo, Animal madre, Animal padre, String mensaje) throws Exception {
        editarProgenitores(productorToken, hijo, madre, padre)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(mensaje));
    }

    private Animal recargar(Animal a) {
        entityManager.flush();
        entityManager.clear();
        return animalRepository.findById(a.getId()).orElseThrow();
    }

    // ── Alta con progenitores y edición ──────────────────────────────────────

    @Test
    @DisplayName("POST /animales con madreId y padreId los guarda y los devuelve resumidos")
    void alta_conProgenitores() throws Exception {
        Animal madre = vaca("M-1");
        Animal padre = toro("P-1");
        AnimalRequest req = new AnimalRequest();
        req.setIdCaravanaOficial("CRIA-1");
        req.setEstablecimientoId(est.getId());
        req.setRodeoLoteId(rodeo.getId());
        req.setFechaNacimiento(LocalDate.of(2024, 3, 1));
        req.setMadreId(madre.getIndividuo().getId());
        req.setPadreId(padre.getIndividuo().getId());

        MvcResult r = mockMvc.perform(post("/api/v1/animales")
                        .header("Authorization", "Bearer " + productorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.madre.individuoId").value(madre.getIndividuo().getId()))
                .andExpect(jsonPath("$.madre.animalId").value(madre.getId()))
                .andExpect(jsonPath("$.madre.nombre").value("M-1"))
                .andExpect(jsonPath("$.padre.animalId").value(padre.getId()))
                .andReturn();

        Long id = objectMapper.readTree(r.getResponse().getContentAsString()).get("id").asLong();
        Animal cria = recargar(animalRepository.findById(id).orElseThrow());
        assertThat(cria.getIndividuo().getMadre().getId()).isEqualTo(madre.getIndividuo().getId());
        assertThat(cria.getIndividuo().getPadre().getId()).isEqualTo(padre.getIndividuo().getId());
    }

    @Test
    @DisplayName("POST /animales con una madre inválida retorna 400 y no da de alta el animal")
    void alta_conMadreInvalida_noGuarda() throws Exception {
        Animal toro = toro("P-2");
        AnimalRequest req = new AnimalRequest();
        req.setIdCaravanaOficial("CRIA-2");
        req.setEstablecimientoId(est.getId());
        req.setRodeoLoteId(rodeo.getId());
        req.setFechaNacimiento(LocalDate.of(2024, 3, 1));
        req.setMadreId(toro.getIndividuo().getId());

        mockMvc.perform(post("/api/v1/animales")
                        .header("Authorization", "Bearer " + productorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest())
                .andExpect(content().string("La madre tiene que ser hembra."));
        assertThat(animalRepository.findByIdCaravanaOficialAndEstablecimientoId("CRIA-2", est.getId())).isEmpty();
    }

    @Test
    @DisplayName("PUT /animales/{id}/genealogia: el veterinario los asigna, null los borra, y PUT /animales no los toca")
    void editarProgenitores_veterinario_yPutAnimalNoLosToca() throws Exception {
        Animal madre = vaca("M-3");
        Animal padre = toro("P-3");
        Animal cria = ternero("CRIA-3");

        editarProgenitores(veterinarioToken, cria, madre, padre)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.madre.animalId").value(madre.getId()))
                .andExpect(jsonPath("$.padre.animalId").value(padre.getId()));

        // PUT /animales (datos generales) no recibe progenitores y no los cambia.
        AnimalRequest edicion = new AnimalRequest();
        edicion.setIdCaravanaOficial("CRIA-3");
        edicion.setAlias("Renombrada");
        edicion.setEstablecimientoId(est.getId());
        edicion.setRodeoLoteId(rodeo.getId());
        edicion.setFechaNacimiento(LocalDate.of(2023, 1, 1));
        mockMvc.perform(put("/api/v1/animales/" + cria.getId())
                        .header("Authorization", "Bearer " + productorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(edicion)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.madre.animalId").value(madre.getId()));
        assertThat(recargar(cria).getIndividuo().getPadre()).isNotNull();

        editarProgenitores(veterinarioToken, recargar(cria), null, padre)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.madre").doesNotExist());
        assertThat(recargar(cria).getIndividuo().getMadre()).isNull();

        mockMvc.perform(get("/api/v1/animales/" + cria.getId())
                        .header("Authorization", "Bearer " + camperoToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.padre.nombre").value("P-3"));
    }

    @Test
    @DisplayName("PUT /animales/{id}/genealogia: el campero recibe 403")
    void editarProgenitores_campero_forbidden() throws Exception {
        editarProgenitores(camperoToken, ternero("CRIA-4"), vaca("M-4"), null)
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("PUT /animales/{id}/genealogia de un animal de otro establecimiento retorna 403")
    void editarProgenitores_otroEstablecimiento_forbidden() throws Exception {
        Animal ajeno = animal(otroEst, "AJENO-1", Sexo.HEMBRA, LocalDate.of(2023, 1, 1));
        editarProgenitores(productorToken, ajeno, null, null).andExpect(status().isForbidden());
    }

    // ── Reglas ───────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Regla: la madre es hembra y el padre es macho")
    void regla_sexo() throws Exception {
        Animal cria = ternero("CRIA-5");
        rechaza(cria, toro("P-5"), null, "La madre tiene que ser hembra.");
        rechaza(cria, null, vaca("M-5"), "El padre tiene que ser macho.");
    }

    @Test
    @DisplayName("Regla: los progenitores son del mismo establecimiento")
    void regla_mismoEstablecimiento() throws Exception {
        Animal ajena = animal(otroEst, "AJENA-6", Sexo.HEMBRA, LocalDate.of(2018, 1, 1));
        rechaza(ternero("CRIA-6"), ajena, null, "La madre es de otro establecimiento.");
    }

    @Test
    @DisplayName("Regla: un animal no es su propio progenitor")
    void regla_propioProgenitor() throws Exception {
        Animal vaca = vaca("M-7");
        rechaza(vaca, vaca, null, "Un animal no puede ser su propia madre.");
    }

    @Test
    @DisplayName("Regla: un animal no es ancestro de sí mismo")
    void regla_ciclo() throws Exception {
        Animal abuela = vaca("ABUELA-8");
        Animal madre = animal(est, "M-8", Sexo.HEMBRA, null);
        Animal nieta = animal(est, "NIETA-8", Sexo.HEMBRA, null);
        editarProgenitores(productorToken, madre, abuela, null).andExpect(status().isOk());
        editarProgenitores(productorToken, nieta, madre, null).andExpect(status().isOk());

        // La abuela no puede ser hija de su nieta.
        rechaza(recargar(abuela), recargar(nieta), null, "La madre no puede ser descendiente del animal.");
    }

    @Test
    @DisplayName("Regla: si se conocen las dos fechas, el progenitor nació antes")
    void regla_nacioAntes() throws Exception {
        Animal cria = animal(est, "CRIA-9", Sexo.HEMBRA, LocalDate.of(2020, 1, 1));
        Animal menor = animal(est, "M-9", Sexo.HEMBRA, LocalDate.of(2021, 1, 1));
        rechaza(cria, menor, null, "La madre tiene que haber nacido antes que el animal.");

        // Sin fecha en uno de los dos, no se puede comparar: se acepta.
        Animal sinFecha = animal(est, "M-9B", Sexo.HEMBRA, null);
        editarProgenitores(productorToken, cria, sinFecha, null).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Regla: un animal que ya es progenitor no cambia de sexo")
    void regla_progenitorNoCambiaDeSexo() throws Exception {
        Animal madre = vaca("M-10");
        editarProgenitores(productorToken, ternero("CRIA-10"), madre, null).andExpect(status().isOk());

        AnimalRequest edicion = new AnimalRequest();
        edicion.setIdCaravanaOficial("M-10");
        edicion.setEstablecimientoId(est.getId());
        edicion.setRodeoLoteId(rodeo.getId());
        edicion.setFechaNacimiento(LocalDate.of(2018, 1, 1));
        edicion.setSexo(Sexo.MACHO);
        mockMvc.perform(put("/api/v1/animales/" + madre.getId())
                        .header("Authorization", "Bearer " + productorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(edicion)))
                .andExpect(status().isBadRequest())
                .andExpect(content().string("No se puede cambiar el sexo de un animal que ya es madre o padre."));
    }

    // ── Opciones del selector ────────────────────────────────────────────────

    @Test
    @DisplayName("GET /establecimientos/{id}/genealogia/individuos?sexo= trae solo ese sexo, con las bajas incluidas")
    void individuos_porSexo_incluyeInactivos() throws Exception {
        vaca("V-ACTIVA");
        Animal baja = vaca("V-BAJA");
        baja.setEstadoActual(EstadoAnimal.INACTIVO);
        animalRepository.save(baja);
        toro("T-1");

        mockMvc.perform(get("/api/v1/establecimientos/" + est.getId() + "/genealogia/individuos")
                        .param("sexo", "HEMBRA")
                        .header("Authorization", "Bearer " + camperoToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].nombre", containsInAnyOrder("V-ACTIVA", "V-BAJA")))
                .andExpect(jsonPath("$[?(@.nombre == 'V-BAJA')].activo").value(false));
    }

    @Test
    @DisplayName("GET /establecimientos/{id}/genealogia/individuos de otro establecimiento retorna 403")
    void individuos_otroEstablecimiento_forbidden() throws Exception {
        mockMvc.perform(get("/api/v1/establecimientos/" + otroEst.getId() + "/genealogia/individuos")
                        .header("Authorization", "Bearer " + productorToken))
                .andExpect(status().isForbidden());
    }
}
