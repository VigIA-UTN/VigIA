package dev.vigia.backend.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.vigia.backend.dto.AnimalRequest;
import dev.vigia.backend.dto.AuthRequest;
import dev.vigia.backend.model.Animal;
import dev.vigia.backend.model.Empleado;
import dev.vigia.backend.model.Establecimiento;
import dev.vigia.backend.model.EstadoAnimal;
import dev.vigia.backend.model.IndividuoGenealogia;
import dev.vigia.backend.model.RodeoLote;
import dev.vigia.backend.model.Rol;
import dev.vigia.backend.model.Sexo;
import dev.vigia.backend.model.Usuario;
import dev.vigia.backend.repository.AnimalRepository;
import dev.vigia.backend.repository.EstablecimientoRepository;
import dev.vigia.backend.repository.IndividuoGenealogiaRepository;
import dev.vigia.backend.repository.RodeoLoteRepository;
import dev.vigia.backend.repository.UsuarioRepository;
import dev.vigia.backend.service.AuthService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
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
    private IndividuoGenealogiaRepository individuoRepository;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private EntityManagerFactory entityManagerFactory;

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

    // ── Registros externos ───────────────────────────────────────────────────

    private ResultActions crearExterno(String token, Long estId, Map<String, Object> cuerpo) throws Exception {
        return mockMvc.perform(post("/api/v1/establecimientos/" + estId + "/externos")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(cuerpo)));
    }

    private static Map<String, Object> externo(String nombre, String sexo) {
        Map<String, Object> cuerpo = new HashMap<>();
        cuerpo.put("nombre", nombre);
        cuerpo.put("sexo", sexo);
        return cuerpo;
    }

    private Long idDe(ResultActions r) throws Exception {
        return objectMapper.readTree(r.andReturn().getResponse().getContentAsString()).get("id").asLong();
    }

    @Test
    @DisplayName("Externos: productor y veterinario crean, listan y editan; el campero solo lista; otro establecimiento 403")
    void externos_permisos() throws Exception {
        Map<String, Object> toroIa = externo("Toro IA Uno", "MACHO");
        toroIa.put("codigoNaab", "7HO12345");
        toroIa.put("disponibleServicio", true);
        Long id = idDe(crearExterno(productorToken, est.getId(), toroIa)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.nombre").value("Toro IA Uno"))
                .andExpect(jsonPath("$.codigoNaab").value("7HO12345"))
                .andExpect(jsonPath("$.disponibleServicio").value(true)));

        crearExterno(veterinarioToken, est.getId(), externo("Abuela HBA", "HEMBRA")).andExpect(status().isCreated());
        crearExterno(camperoToken, est.getId(), externo("No", "HEMBRA")).andExpect(status().isForbidden());
        crearExterno(productorToken, otroEst.getId(), externo("No", "HEMBRA")).andExpect(status().isForbidden());

        toroIa.put("nombre", "Toro IA Uno (sexado)");
        toroIa.put("disponibleServicio", false);
        mockMvc.perform(put("/api/v1/externos/" + id)
                        .header("Authorization", "Bearer " + veterinarioToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(toroIa)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombre").value("Toro IA Uno (sexado)"))
                .andExpect(jsonPath("$.disponibleServicio").value(false));

        mockMvc.perform(get("/api/v1/establecimientos/" + est.getId() + "/externos")
                        .header("Authorization", "Bearer " + camperoToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].nombre", containsInAnyOrder("Toro IA Uno (sexado)", "Abuela HBA")));
        mockMvc.perform(get("/api/v1/establecimientos/" + otroEst.getId() + "/externos")
                        .header("Authorization", "Bearer " + camperoToken))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Externos: tienen progenitores y son progenitores, del campo o externos, con las mismas reglas")
    void externos_comoProgenitores() throws Exception {
        Long abuelo = idDe(crearExterno(productorToken, est.getId(), externo("Abuelo IA", "MACHO"))
                .andExpect(status().isCreated()));
        Map<String, Object> toro = externo("Toro IA Hijo", "MACHO");
        toro.put("padreId", abuelo);
        toro.put("madreId", vaca("M-EXT").getIndividuo().getId());
        Long toroIa = idDe(crearExterno(productorToken, est.getId(), toro)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.padre.nombre").value("Abuelo IA"))
                .andExpect(jsonPath("$.madre.nombre").value("M-EXT")));

        // Un ternero del campo hijo del toro de IA.
        Animal cria = ternero("CRIA-EXT");
        mockMvc.perform(put("/api/v1/animales/" + cria.getId() + "/genealogia")
                        .header("Authorization", "Bearer " + productorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"padreId\":" + toroIa + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.padre.nombre").value("Toro IA Hijo"))
                .andExpect(jsonPath("$.padre.animalId").doesNotExist());

        // Las reglas valen igual: un macho externo no es madre, y un externo no es su propio ancestro.
        Map<String, Object> mal = externo("Mal", "HEMBRA");
        mal.put("madreId", abuelo);
        crearExterno(productorToken, est.getId(), mal)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("La madre tiene que ser hembra."));
        Map<String, Object> ciclo = externo("Abuelo IA", "MACHO");
        ciclo.put("padreId", toroIa);
        mockMvc.perform(put("/api/v1/externos/" + abuelo)
                        .header("Authorization", "Bearer " + productorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(ciclo)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("El padre no puede ser descendiente del animal."));

        // Ya es padre: no cambia de sexo.
        mockMvc.perform(put("/api/v1/externos/" + abuelo)
                        .header("Authorization", "Bearer " + productorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(externo("Abuelo IA", "HEMBRA"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("No se puede cambiar el sexo de un animal que ya es madre o padre."));
    }

    @Test
    @DisplayName("Externos: el código NAAB es único por establecimiento, sin importar espacios, mayúsculas ni ceros")
    void externos_naabUnico() throws Exception {
        Map<String, Object> toro = externo("Toro A", "MACHO");
        toro.put("codigoNaab", "7HO12345");
        crearExterno(productorToken, est.getId(), toro).andExpect(status().isCreated());

        for (String repetido : new String[] { "007HO12345", " 7ho 12345 " }) {
            Map<String, Object> otro = externo("Toro B", "MACHO");
            otro.put("codigoNaab", repetido);
            crearExterno(productorToken, est.getId(), otro)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Ya hay un individuo con el código NAAB 7HO12345."));
        }

        // En otro establecimiento sí se puede.
        crearExterno(token("gen-otro@vigia.dev"), otroEst.getId(), toro).andExpect(status().isCreated());
    }

    @Test
    @DisplayName("Externos: no aparecen en GET /animales, sí en el selector; un animal del campo no se edita como externo")
    void externos_noSonStock() throws Exception {
        Animal vaca = vaca("V-STOCK");
        crearExterno(productorToken, est.getId(), externo("Vaca HBA", "HEMBRA")).andExpect(status().isCreated());

        mockMvc.perform(get("/api/v1/animales").param("establecimientoId", est.getId().toString())
                        .header("Authorization", "Bearer " + productorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(vaca.getId()));

        mockMvc.perform(get("/api/v1/establecimientos/" + est.getId() + "/genealogia/individuos")
                        .param("sexo", "HEMBRA")
                        .header("Authorization", "Bearer " + productorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].nombre", containsInAnyOrder("V-STOCK", "Vaca HBA")))
                .andExpect(jsonPath("$[?(@.nombre == 'Vaca HBA')].animalId").value(org.hamcrest.Matchers.contains(
                        (Object) null)));

        mockMvc.perform(put("/api/v1/externos/" + vaca.getIndividuo().getId())
                        .header("Authorization", "Bearer " + productorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(externo("V-STOCK", "HEMBRA"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("No es un registro externo: es un animal del establecimiento."));
    }

    // ── Árbol ────────────────────────────────────────────────────────────────

    /**
     * CRIA (2024) = M1 x Toro IA (externo, sin padres). M1 = M2 x desconocido, y así una línea de madres hasta M7.
     * M1 tiene además una hija dada de baja, HERMANA.
     */
    private Animal pedigriFijo() {
        Animal madreAnterior = null;
        for (int g = 7; g >= 1; g--) {
            Animal m = animal(est, "M" + g, Sexo.HEMBRA, LocalDate.of(2023 - 3 * g, 1, 1));
            if (madreAnterior != null) {
                m.getIndividuo().setMadre(madreAnterior.getIndividuo());
            }
            madreAnterior = m;
        }
        IndividuoGenealogia toroIa = new IndividuoGenealogia(est);
        toroIa.setNombre("Toro IA");
        toroIa.setCodigoNaab("7HO1");
        toroIa.setSexo(Sexo.MACHO);
        individuoRepository.save(toroIa);

        Animal cria = animal(est, "CRIA", Sexo.HEMBRA, LocalDate.of(2024, 1, 1));
        cria.getIndividuo().setMadre(madreAnterior.getIndividuo());
        cria.getIndividuo().setPadre(toroIa);
        Animal hermana = animal(est, "HERMANA", Sexo.HEMBRA, LocalDate.of(2022, 1, 1));
        hermana.setEstadoActual(EstadoAnimal.INACTIVO);
        hermana.getIndividuo().setMadre(madreAnterior.getIndividuo());
        entityManager.flush();
        entityManager.clear();
        return cria;
    }

    private ResultActions arbol(String token, Animal animal, Integer generaciones) throws Exception {
        var pedido = get("/api/v1/animales/" + animal.getId() + "/genealogia").header("Authorization", "Bearer " + token);
        if (generaciones != null) {
            pedido.param("generaciones", generaciones.toString());
        }
        return mockMvc.perform(pedido);
    }

    @Test
    @DisplayName("Árbol: ancestros hasta la profundidad pedida, los desconocidos como huecos y la completitud por generación")
    void arbol_profundidades() throws Exception {
        Animal cria = pedigriFijo();

        arbol(camperoToken, cria, 1)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.generaciones").value(1))
                .andExpect(jsonPath("$.raiz.individuo.nombre").value("CRIA"))
                .andExpect(jsonPath("$.raiz.madre.individuo.nombre").value("M1"))
                .andExpect(jsonPath("$.raiz.madre.individuo.animalId").isNumber())
                .andExpect(jsonPath("$.raiz.madre.madre").doesNotExist())
                .andExpect(jsonPath("$.raiz.padre.individuo.nombre").value("Toro IA (7HO1)"))
                .andExpect(jsonPath("$.raiz.padre.individuo.animalId").doesNotExist())
                .andExpect(jsonPath("$.completitud", hasSize(1)))
                .andExpect(jsonPath("$.completitud[0].generacion").value(1))
                .andExpect(jsonPath("$.completitud[0].conocidos").value(2))
                .andExpect(jsonPath("$.completitud[0].posibles").value(2));

        // Por defecto, 4 generaciones: llega a M4; el padre de M1 y los padres del toro son huecos.
        arbol(productorToken, cria, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.generaciones").value(4))
                .andExpect(jsonPath("$.raiz.madre.madre.madre.madre.individuo.nombre").value("M4"))
                .andExpect(jsonPath("$.raiz.madre.madre.madre.madre.madre").doesNotExist())
                .andExpect(jsonPath("$.raiz.madre.padre").doesNotExist())
                .andExpect(jsonPath("$.raiz.padre.madre").doesNotExist())
                .andExpect(jsonPath("$.completitud[*].conocidos", org.hamcrest.Matchers.contains(2, 1, 1, 1)))
                .andExpect(jsonPath("$.completitud[*].posibles", org.hamcrest.Matchers.contains(2, 4, 8, 16)));

        arbol(veterinarioToken, cria, 6)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.raiz.madre.madre.madre.madre.madre.madre.individuo.nombre").value("M6"))
                .andExpect(jsonPath("$.raiz.madre.madre.madre.madre.madre.madre.madre").doesNotExist())
                .andExpect(jsonPath("$.completitud", hasSize(6)))
                .andExpect(jsonPath("$.completitud[5].posibles").value(64));
    }

    @Test
    @DisplayName("Árbol: la descendencia directa incluye las bajas")
    void arbol_descendencia() throws Exception {
        pedigriFijo();
        Animal m1 = animalRepository.findAll().stream().filter(a -> "M1".equals(a.getIdCaravanaOficial()))
                .findFirst().orElseThrow();

        arbol(productorToken, m1, 2)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.descendencia[*].nombre", containsInAnyOrder("CRIA", "HERMANA")))
                .andExpect(jsonPath("$.descendencia[?(@.nombre == 'HERMANA')].activo")
                        .value(org.hamcrest.Matchers.contains(false)));
    }

    @Test
    @DisplayName("Árbol: otro establecimiento 403; generaciones fuera de 1..6 400")
    void arbol_errores() throws Exception {
        Animal ajeno = animal(otroEst, "AJENO", Sexo.HEMBRA, LocalDate.of(2020, 1, 1));
        arbol(productorToken, ajeno, null).andExpect(status().isForbidden());

        Animal cria = vaca("V-ARBOL");
        for (int fuera : new int[] { 0, 7 }) {
            arbol(productorToken, cria, fuera)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Las generaciones van de 1 a 6."));
        }
    }

    // ── Apareamientos ────────────────────────────────────────────────────────

    private IndividuoGenealogia externoMacho(String nombre, boolean disponible) {
        IndividuoGenealogia e = new IndividuoGenealogia(est);
        e.setNombre(nombre);
        e.setSexo(Sexo.MACHO);
        e.setDisponibleServicio(disponible);
        return individuoRepository.save(e);
    }

    private static void padres(Animal hijo, Animal madre, Animal padre) {
        hijo.getIndividuo().setMadre(madre != null ? madre.getIndividuo() : null);
        hijo.getIndividuo().setPadre(padre != null ? padre.getIndividuo() : null);
    }

    private ResultActions ranking(String token, Animal vaca) throws Exception {
        return mockMvc.perform(get("/api/v1/animales/" + vaca.getId() + "/apareamientos")
                .header("Authorization", "Bearer " + token));
    }

    /**
     * VACA = M x T1. Candidatos: T1 (su padre, 25 %), T2 = M x desconocido (medio hermano, 12,5 %) y el toro de IA
     * disponible (sin padres, 0 %). Afuera: un macho de 6 meses, uno dado de baja y un externo sin semen.
     */
    private Animal pedigriDeApareamientos() {
        Animal m = vaca("AP-M");
        Animal t1 = toro("AP-T1");
        Animal vaca = animal(est, "AP-VACA", Sexo.HEMBRA, LocalDate.of(2020, 1, 1));
        padres(vaca, m, t1);
        Animal t2 = animal(est, "AP-T2", Sexo.MACHO, LocalDate.of(2019, 1, 1));
        padres(t2, m, null);
        externoMacho("Toro IA", true);

        animal(est, "AP-JOVEN", Sexo.MACHO, LocalDate.now().minusMonths(6));
        Animal baja = animal(est, "AP-BAJA", Sexo.MACHO, LocalDate.of(2015, 1, 1));
        baja.setEstadoActual(EstadoAnimal.INACTIVO);
        externoMacho("Abuelo historico", false);
        entityManager.flush();
        entityManager.clear();
        return vaca;
    }

    @Test
    @DisplayName("Apareamientos: los toros candidatos de menor a mayor F, con veredicto, parentesco y completitud")
    void apareamientos_ranking() throws Exception {
        Animal vaca = pedigriDeApareamientos();

        ranking(camperoToken, vaca)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].toro.nombre").value(org.hamcrest.Matchers.contains("Toro IA", "AP-T2", "AP-T1")))
                .andExpect(jsonPath("$[*].coeficiente").value(org.hamcrest.Matchers.contains(0.0, 0.125, 0.25)))
                .andExpect(jsonPath("$[*].veredicto").value(org.hamcrest.Matchers.contains("APTO", "EVITAR", "EVITAR")))
                .andExpect(jsonPath("$[1].relacion").value("como medio hermanos"))
                .andExpect(jsonPath("$[0].pedigriIncompleto").value(true))
                .andExpect(jsonPath("$[1].pedigriIncompleto").value(false))
                .andExpect(jsonPath("$[1].completitudVaca.conocidos").value(2))
                .andExpect(jsonPath("$[1].completitudVaca.posibles").value(126))
                .andExpect(jsonPath("$[1].completitudToro.conocidos").value(1))
                .andExpect(jsonPath("$[0].ancestrosComunes").doesNotExist());
    }

    @Test
    @DisplayName("Apareamientos: el detalle de una pareja trae los ancestros comunes")
    void apareamientos_detalle() throws Exception {
        Animal vaca = pedigriDeApareamientos();
        Animal t2 = animalRepository.findAll().stream().filter(a -> "AP-T2".equals(a.getIdCaravanaOficial()))
                .findFirst().orElseThrow();
        Animal m = animalRepository.findAll().stream().filter(a -> "AP-M".equals(a.getIdCaravanaOficial()))
                .findFirst().orElseThrow();

        mockMvc.perform(get("/api/v1/animales/" + vaca.getId() + "/apareamientos/" + t2.getIndividuo().getId())
                        .header("Authorization", "Bearer " + veterinarioToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.toro.nombre").value("AP-T2"))
                .andExpect(jsonPath("$.coeficiente").value(0.125))
                .andExpect(jsonPath("$.ancestrosComunes", hasSize(1)))
                .andExpect(jsonPath("$.ancestrosComunes[0].individuo.animalId").value(m.getId()))
                .andExpect(jsonPath("$.ancestrosComunes[0].generacionesVaca").value(1))
                .andExpect(jsonPath("$.ancestrosComunes[0].generacionesToro").value(1));

        // Con una hembra del otro lado no es un apareamiento.
        mockMvc.perform(get("/api/v1/animales/" + vaca.getId() + "/apareamientos/" + m.getIndividuo().getId())
                        .header("Authorization", "Bearer " + productorToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("El toro tiene que ser macho."));
    }

    @Test
    @DisplayName("Apareamientos: desde un macho o un externo 400; otro establecimiento 403")
    void apareamientos_errores() throws Exception {
        Animal toro = toro("AP-TORO");
        ranking(productorToken, toro)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Los apareamientos se evalúan desde una hembra."));

        // Un externo no es un animal: su individuoId no sirve como {id}.
        Long externo = externoMacho("Toro IA X", true).getId();
        assertThat(animalRepository.existsById(externo)).isFalse();
        mockMvc.perform(get("/api/v1/animales/" + externo + "/apareamientos")
                        .header("Authorization", "Bearer " + productorToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Animal no encontrado."));

        Animal ajena = animal(otroEst, "AP-AJENA", Sexo.HEMBRA, LocalDate.of(2020, 1, 1));
        ranking(productorToken, ajena).andExpect(status().isForbidden());
    }

    private long sentencias(Animal vaca) throws Exception {
        entityManager.flush();
        entityManager.clear();
        Statistics estadisticas = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        estadisticas.setStatisticsEnabled(true);
        estadisticas.clear();
        try {
            ranking(productorToken, vaca).andExpect(status().isOk());
            return estadisticas.getPrepareStatementCount();
        } finally {
            estadisticas.setStatisticsEnabled(false);
        }
    }

    @Test
    @DisplayName("Apareamientos: las mismas consultas con 3 toros que con 9")
    void apareamientos_consultasFijas() throws Exception {
        Animal vaca = pedigriDeApareamientos();
        long conTres = sentencias(vaca);
        for (int i = 0; i < 3; i++) {
            toro("AP-MAS-" + i);
            externoMacho("IA MAS " + i, true);
        }
        long conNueve = sentencias(vaca);

        assertThat(conTres).isPositive();
        assertThat(conNueve).isEqualTo(conTres);
    }
}
