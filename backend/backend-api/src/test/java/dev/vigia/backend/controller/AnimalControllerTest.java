package dev.vigia.backend.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.vigia.backend.dto.AnimalRequest;
import dev.vigia.backend.dto.AuthRequest;
import dev.vigia.backend.dto.EstadoReproductivoRequest;
import dev.vigia.backend.dto.VincularCaravanaRequest;
import dev.vigia.backend.model.Animal;
import dev.vigia.backend.model.Caravana;
import dev.vigia.backend.model.Empleado;
import dev.vigia.backend.model.Establecimiento;
import dev.vigia.backend.model.EstadoSensor;
import dev.vigia.backend.model.EstadoAnimal;
import dev.vigia.backend.model.EstadoReproductivo;
import dev.vigia.backend.model.EstadoSalud;
import dev.vigia.backend.model.Intervencion;
import dev.vigia.backend.model.PerfilReferencia;
import dev.vigia.backend.model.RodeoLote;
import dev.vigia.backend.model.Sexo;
import dev.vigia.backend.model.Rol;
import dev.vigia.backend.model.Telemetria;
import dev.vigia.backend.model.TipoEstadoSalud;
import dev.vigia.backend.model.TipoIntervencion;
import dev.vigia.backend.model.TipoReproductivo;
import dev.vigia.backend.model.Usuario;
import dev.vigia.backend.repository.AnimalRepository;
import dev.vigia.backend.repository.CaravanaRepository;
import dev.vigia.backend.repository.EstablecimientoRepository;
import dev.vigia.backend.repository.EstadoReproductivoRepository;
import dev.vigia.backend.repository.EstadoSaludRepository;
import dev.vigia.backend.repository.IntervencionRepository;
import dev.vigia.backend.repository.InvitacionRepository;
import dev.vigia.backend.repository.PerfilReferenciaRepository;
import dev.vigia.backend.repository.RegistroCohesionRepository;
import dev.vigia.backend.repository.RodeoLoteRepository;
import dev.vigia.backend.repository.TelemetriaRepository;
import dev.vigia.backend.repository.UsuarioRepository;
import dev.vigia.backend.repository.AlertaRepository;
import dev.vigia.backend.repository.AlertaAnimalAisladoRepository;
import dev.vigia.backend.model.AlertaAnimalAislado;
import com.jayway.jsonpath.JsonPath;
import dev.vigia.backend.model.Alerta;
import dev.vigia.backend.model.DisparadorAlerta;
import dev.vigia.backend.model.EstadoAlerta;
import dev.vigia.backend.model.SeveridadAlerta;
import dev.vigia.backend.service.AuthService;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.mock.web.MockMultipartFile;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@DisplayName("AnimalController — Tests")

class AnimalControllerTest {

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
        private AnimalRepository animalRepository;
        @Autowired
        private RodeoLoteRepository rodeoLoteRepository;
        @Autowired
        private InvitacionRepository invitacionRepository;
        @Autowired
        private EstablecimientoRepository establecimientoRepository;
        @Autowired
        private UsuarioRepository usuarioRepository;
        @Autowired
        private EstadoReproductivoRepository estadoReproductivoRepository;
        @Autowired
        private IntervencionRepository intervencionRepository;
        @Autowired
        private CaravanaRepository caravanaRepository;
        // Espía: H2 no tiene LATERAL, ver ultimaPosicionSinLateral().
        @SpyBean
        private TelemetriaRepository telemetriaRepository;
        @Autowired
        private EntityManager entityManager;
        @Autowired
        private AlertaRepository alertaRepository;
        @Autowired
        private AlertaAnimalAisladoRepository alertaAnimalAisladoRepository;
        @Autowired
        private PerfilReferenciaRepository perfilReferenciaRepository;
        @Autowired
        private EstadoSaludRepository estadoSaludRepository;
        @Autowired
        private RegistroCohesionRepository registroCohesionRepository;

        private Long establecimientoId;
        private Long rodeoLoteId;

        private String productorToken;
        private String adminToken;
        private String veterinarioToken;
        private String camperoToken;

        /**
         * findUltimaPorCaravana usa CROSS JOIN LATERAL (una fila del índice por caravana, RNF02), que H2 no tiene. Acá se
         * resuelve con la consulta derivada de una caravana; la consulta real se prueba contra TimescaleDB en
         * TelemetriaPorCaravanaIT.
         */
        @BeforeEach
        void ultimaPosicionSinLateral() {
                doAnswer(inv -> {
                        Collection<Long> ids = inv.getArgument(0);
                        return ids.stream().map(caravanaRepository::getReferenceById)
                                        .map(telemetriaRepository::findFirstByCaravanaOrderByFechaHoraDesc)
                                        .flatMap(Optional::stream).toList();
                }).when(telemetriaRepository).findUltimaPorCaravana(anyCollection());
        }

        @BeforeEach
        @SuppressWarnings("null")
        void setUp() throws Exception {
                // Orden correcto de borrado (hijos primero)
                intervencionRepository.deleteAll();
                alertaRepository.deleteAll();
                telemetriaRepository.deleteAll();
                estadoReproductivoRepository.deleteAll();
                estadoSaludRepository.deleteAll();
                perfilReferenciaRepository.deleteAll();
                registroCohesionRepository.deleteAll();
                animalRepository.deleteAll();
                caravanaRepository.deleteAll();
                rodeoLoteRepository.deleteAll();
                invitacionRepository.deleteAll();
                establecimientoRepository.deleteAll();
                usuarioRepository.deleteAll();
                usuarioRepository.flush();
                authService.clearCacheForTests();

                // Admin
                Usuario admin = new Usuario();
                admin.setEmail("admin@vigia.dev");
                admin.setPasswordHash(passwordEncoder.encode("admin123"));
                admin.setNombre("Admin");
                admin.setRol(Rol.ADMINISTRADOR);
                admin.setActivo(true);
                usuarioRepository.save(admin);

                // Productor activo
                Usuario productor = new Usuario();
                productor.setEmail("productor@vigia.dev");
                productor.setPasswordHash(passwordEncoder.encode("prod123"));
                productor.setNombre("Productor");
                productor.setRol(Rol.PRODUCTOR);
                productor.setActivo(true);
                productor = usuarioRepository.save(productor);

                // Veterinario activo
                Usuario veterinario = new Usuario();
                veterinario.setEmail("veterinario@vigia.dev");
                veterinario.setPasswordHash(passwordEncoder.encode("vet123"));
                veterinario.setNombre("Veterinario");
                veterinario.setRol(Rol.VETERINARIO);
                veterinario.setActivo(true);
                veterinario = usuarioRepository.save(veterinario);

                // Campero activo
                Usuario campero = new Usuario();
                campero.setEmail("campero@vigia.dev");
                campero.setPasswordHash(passwordEncoder.encode("camp123"));
                campero.setNombre("Campero");
                campero.setRol(Rol.CAMPERO);
                campero.setActivo(true);
                campero = usuarioRepository.save(campero);

                // Establecimiento con todos los roles operativos como empleados activos
                Establecimiento est = new Establecimiento();
                est.setNombre("Estancia Test");
                est.setLatitud(-34.0);
                est.setLongitud(-58.0);
                est.setActivo(true);
                est.setFechaAlta(LocalDate.now());
                est.setEmpleados(new ArrayList<>());
                est.getEmpleados().add(new Empleado(est, productor));
                est.getEmpleados().add(new Empleado(est, veterinario));
                est.getEmpleados().add(new Empleado(est, campero));
                est = establecimientoRepository.save(est);
                establecimientoId = est.getId();

                // RodeoLote en el establecimiento
                RodeoLote rodeoLote = new RodeoLote(est);
                rodeoLote.setNombre("Rodeo Base");
                rodeoLote = rodeoLoteRepository.save(rodeoLote);
                rodeoLoteId = rodeoLote.getId();

                // Tokens
                productorToken = getTokenFor("productor@vigia.dev", "prod123");
                adminToken = getTokenFor("admin@vigia.dev", "admin123");
                veterinarioToken = getTokenFor("veterinario@vigia.dev", "vet123");
                camperoToken = getTokenFor("campero@vigia.dev", "camp123");
        }

        @SuppressWarnings("null")
        private String getTokenFor(String email, String password) throws Exception {
                AuthRequest body = new AuthRequest(email, password);
                MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(body)))
                                .andExpect(status().isOk())
                                .andReturn();
                return objectMapper.readTree(result.getResponse().getContentAsString()).get("token").asText();
        }

        @SuppressWarnings("null")
        private Long crearAnimal(String nombre, Long estId, Long rodeoId) throws Exception {
                return crearAnimalConToken(nombre, estId, rodeoId, productorToken);
        }

        @SuppressWarnings("null")
        private Long crearAnimalConToken(String nombre, Long estId, Long rodeoId, String token) throws Exception {
                AnimalRequest req = new AnimalRequest();
                req.setIdCaravanaOficial(UUID.randomUUID().toString());
                req.setAlias(nombre);
                req.setEstablecimientoId(estId);
                req.setRodeoLoteId(rodeoId);
                req.setEstadoActual(EstadoAnimal.ACTIVO);
                req.setFechaNacimiento(LocalDate.of(2022, 1, 1));
                req.setRaza("Angus");

                MvcResult result = mockMvc.perform(post("/api/v1/animales")
                                .header("Authorization", "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(req)))
                                .andExpect(status().isCreated())
                                .andReturn();
                return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asLong();
        }

        // =========================================================================
        // POST /api/v1/animales
        // =========================================================================

        @Test
        @DisplayName("POST /api/v1/animales/crear - Productor carga animal con rodeoLote exitosamente")
        @SuppressWarnings("null")
        void cargarAnimal_conRodeo_success() throws Exception {
                AnimalRequest req = new AnimalRequest();
                req.setIdCaravanaOficial("CARAVANA-123");
                req.setAlias("Toro 1");
                req.setEstablecimientoId(establecimientoId);
                req.setRodeoLoteId(rodeoLoteId);
                req.setEstadoActual(EstadoAnimal.ACTIVO);
                req.setFechaNacimiento(LocalDate.of(2021, 5, 10));
                req.setRaza("Hereford");

                mockMvc.perform(post("/api/v1/animales")
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(req)))
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.alias").value("Toro 1"))
                                .andExpect(jsonPath("$.raza").value("Hereford"))
                                .andExpect(jsonPath("$.estadoActual").value("ACTIVO"));

                assertThat(animalRepository.findAll()).hasSize(1);
        }

        private AnimalRequest requestValido(String id) {
                AnimalRequest req = new AnimalRequest();
                req.setIdCaravanaOficial(id);
                req.setEstablecimientoId(establecimientoId);
                req.setRodeoLoteId(rodeoLoteId);
                req.setFechaNacimiento(LocalDate.of(2021, 5, 10));
                return req;
        }

        @Test
        @DisplayName("POST /api/v1/animales - El alta crea su individuo de genealogía, del mismo establecimiento")
        void cargarAnimal_creaIndividuoDeGenealogia() throws Exception {
                MvcResult res = mockMvc.perform(post("/api/v1/animales")
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(requestValido("GEN-1"))))
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.individuoId").isNumber())
                                .andReturn();
                String json = res.getResponse().getContentAsString();
                Long id = ((Number) JsonPath.read(json, "$.id")).longValue();
                Long individuoId = ((Number) JsonPath.read(json, "$.individuoId")).longValue();

                Animal animal = animalRepository.findById(id).orElseThrow();
                assertThat(animal.getIndividuo().getId()).isEqualTo(individuoId);
                assertThat(animal.getIndividuo().getEstablecimiento().getId()).isEqualTo(establecimientoId);
                assertThat(animal.getIndividuo().getMadre()).isNull();
                assertThat(animal.getIndividuo().getPadre()).isNull();
        }

        @Test
        @DisplayName("POST /api/v1/animales - Sin sexo, el animal es HEMBRA")
        void cargarAnimal_sinSexo_esHembra() throws Exception {
                mockMvc.perform(post("/api/v1/animales")
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(requestValido("SX-1"))))
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.sexo").value("HEMBRA"));
        }

        @Test
        @DisplayName("POST y PUT /api/v1/animales - MACHO se guarda y se devuelve")
        void cargarYEditarAnimal_macho() throws Exception {
                AnimalRequest req = requestValido("SX-2");
                req.setSexo(Sexo.MACHO);
                MvcResult res = mockMvc.perform(post("/api/v1/animales")
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(req)))
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.sexo").value("MACHO"))
                                .andReturn();
                Long id = ((Number) JsonPath.read(res.getResponse().getContentAsString(), "$.id")).longValue();

                req.setSexo(Sexo.HEMBRA);
                mockMvc.perform(put("/api/v1/animales/" + id)
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(req)))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.sexo").value("HEMBRA"));

                req.setSexo(Sexo.MACHO);
                mockMvc.perform(put("/api/v1/animales/" + id)
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(req)))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.sexo").value("MACHO"));

                // Un PUT sin sexo (cliente viejo) no lo cambia.
                req.setSexo(null);
                mockMvc.perform(put("/api/v1/animales/" + id)
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(req)))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.sexo").value("MACHO"));
                assertThat(animalRepository.findById(id).orElseThrow().getSexo()).isEqualTo(Sexo.MACHO);
        }

        @Test
        @DisplayName("POST /api/v1/animales - Un sexo desconocido retorna 400")
        void cargarAnimal_sexoDesconocido_badRequest() throws Exception {
                String json = objectMapper.writeValueAsString(requestValido("SX-3"))
                                .replaceFirst("\\{", "{\"sexo\":\"CASTRADO\",");
                mockMvc.perform(post("/api/v1/animales")
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json))
                                .andExpect(status().isBadRequest());
                assertThat(animalRepository.findAll()).isEmpty();
        }

        @Test
        @DisplayName("POST /api/v1/animales/crear - Productor carga animal sin rodeoLote retorna 400 (rodeo es obligatorio)")
        @SuppressWarnings("null")
        void cargarAnimal_sinRodeo_badRequest() throws Exception {
                AnimalRequest req = new AnimalRequest();
                req.setIdCaravanaOficial("CARAVANA-456");
                req.setAlias("Vaca Sin Rodeo");
                req.setEstablecimientoId(establecimientoId);
                req.setRodeoLoteId(null); // It is now @NotNull
                req.setEstadoActual(EstadoAnimal.ACTIVO);
                req.setFechaNacimiento(LocalDate.of(2020, 3, 15));
                req.setRaza("Criolla");

                mockMvc.perform(post("/api/v1/animales")
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(req)))
                                .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("POST /api/v1/animales/crear - Identificador duplicado en el mismo establecimiento retorna 400")
        @SuppressWarnings("null")
        void cargarAnimal_identificadorDuplicado_badRequest() throws Exception {
                // First animal
                AnimalRequest req1 = new AnimalRequest();
                req1.setIdCaravanaOficial("DUP-123");
                req1.setAlias("Toro Original");
                req1.setEstablecimientoId(establecimientoId);
                req1.setRodeoLoteId(rodeoLoteId);
                req1.setEstadoActual(EstadoAnimal.ACTIVO);
                req1.setFechaNacimiento(LocalDate.of(2021, 5, 10));

                mockMvc.perform(post("/api/v1/animales")
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(req1)))
                                .andExpect(status().isCreated());

                // Second animal with same idCaravanaOficial
                AnimalRequest req2 = new AnimalRequest();
                req2.setIdCaravanaOficial("DUP-123");
                req2.setAlias("Toro Duplicado");
                req2.setEstablecimientoId(establecimientoId);
                req2.setRodeoLoteId(rodeoLoteId);
                req2.setEstadoActual(EstadoAnimal.ACTIVO);
                req2.setFechaNacimiento(LocalDate.of(2022, 1, 1));

                mockMvc.perform(post("/api/v1/animales")
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(req2)))
                                .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("POST /api/v1/animales/crear - Admin recibe 403 Forbidden")
        @SuppressWarnings("null")
        void cargarAnimal_asAdmin_forbidden() throws Exception {
                AnimalRequest req = new AnimalRequest();
                req.setIdCaravanaOficial(UUID.randomUUID().toString());
                req.setFechaNacimiento(LocalDate.of(2022, 1, 1));
                req.setRodeoLoteId(rodeoLoteId);
                req.setAlias("Toro Prohibido");
                req.setEstablecimientoId(establecimientoId);
                req.setEstadoActual(EstadoAnimal.ACTIVO);

                mockMvc.perform(post("/api/v1/animales")
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(req)))
                                .andExpect(status().isForbidden());

                assertThat(animalRepository.findAll()).isEmpty();
        }

        @Test
        @DisplayName("POST /api/v1/animales/crear - Sin autenticación recibe 401")
        @SuppressWarnings("null")
        void cargarAnimal_sinAuth_forbidden() throws Exception {
                AnimalRequest req = new AnimalRequest();
                req.setIdCaravanaOficial(UUID.randomUUID().toString());
                req.setFechaNacimiento(LocalDate.of(2022, 1, 1));
                req.setRodeoLoteId(rodeoLoteId);
                req.setAlias("Toro Anon");
                req.setEstablecimientoId(establecimientoId);
                req.setEstadoActual(EstadoAnimal.ACTIVO);

                mockMvc.perform(post("/api/v1/animales")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(req)))
                                .andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("POST /api/v1/animales/crear - Establecimiento inexistente retorna 400")
        @SuppressWarnings("null")
        void cargarAnimal_establecimientoInexistente_badRequest() throws Exception {
                AnimalRequest req = new AnimalRequest();
                req.setIdCaravanaOficial(UUID.randomUUID().toString());
                req.setFechaNacimiento(LocalDate.of(2022, 1, 1));
                req.setRodeoLoteId(rodeoLoteId);
                req.setAlias("Toro");
                req.setEstablecimientoId(9999L);
                req.setEstadoActual(EstadoAnimal.ACTIVO);

                mockMvc.perform(post("/api/v1/animales")
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(req)))
                                .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("POST /api/v1/animales/crear - Productor no pertenece al establecimiento retorna 403")
        @SuppressWarnings("null")
        void cargarAnimal_productorNoPertenece_forbidden() throws Exception {
                // Crear otro establecimiento sin el productor
                Establecimiento otroEst = new Establecimiento();
                otroEst.setNombre("Otro Campo");
                otroEst.setLatitud(-35.0);
                otroEst.setLongitud(-59.0);
                otroEst.setActivo(true);
                otroEst.setFechaAlta(LocalDate.now());
                otroEst.setEmpleados(new ArrayList<>());
                otroEst = establecimientoRepository.save(otroEst);

                AnimalRequest req = new AnimalRequest();
                req.setIdCaravanaOficial(UUID.randomUUID().toString());
                req.setFechaNacimiento(LocalDate.of(2022, 1, 1));
                req.setRodeoLoteId(rodeoLoteId);
                req.setAlias("Toro Ajeno");
                req.setEstablecimientoId(otroEst.getId());
                req.setEstadoActual(EstadoAnimal.ACTIVO);

                mockMvc.perform(post("/api/v1/animales")
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(req)))
                                .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("POST /api/v1/animales/crear - RodeoLote inexistente retorna 400")
        @SuppressWarnings("null")
        void cargarAnimal_rodeoInexistente_badRequest() throws Exception {
                AnimalRequest req = new AnimalRequest();
                req.setIdCaravanaOficial(UUID.randomUUID().toString());
                req.setFechaNacimiento(LocalDate.of(2022, 1, 1));
                req.setRodeoLoteId(9999L);
                req.setAlias("Toro");
                req.setEstablecimientoId(establecimientoId);
                req.setEstadoActual(EstadoAnimal.ACTIVO);

                mockMvc.perform(post("/api/v1/animales")
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(req)))
                                .andExpect(status().isBadRequest());
        }

        private AnimalRequest animalRequestValido(String alias) {
                AnimalRequest req = new AnimalRequest();
                req.setIdCaravanaOficial(UUID.randomUUID().toString());
                req.setAlias(alias);
                req.setFechaNacimiento(LocalDate.of(2022, 1, 1));
                req.setRodeoLoteId(rodeoLoteId);
                req.setEstablecimientoId(establecimientoId);
                req.setEstadoActual(EstadoAnimal.ACTIVO);
                return req;
        }

        @SuppressWarnings("null")
        private void esperarBadRequest(AnimalRequest req) throws Exception {
                mockMvc.perform(post("/api/v1/animales")
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(req)))
                                .andExpect(status().isBadRequest());
                assertThat(animalRepository.findAll()).noneMatch(a -> req.getIdCaravanaOficial() != null
                                && req.getIdCaravanaOficial().equals(a.getIdCaravanaOficial()));
        }

        @Test
        @DisplayName("POST /api/v1/animales - Sin identificador retorna 400 aunque tenga alias")
        void cargarAnimal_sinIdentificador_badRequest() throws Exception {
                AnimalRequest req = animalRequestValido("Solo Alias");
                req.setIdCaravanaOficial("  ");
                esperarBadRequest(req);
        }

        @Test
        @DisplayName("POST /api/v1/animales - Fecha de nacimiento futura retorna 400")
        void cargarAnimal_fechaFutura_badRequest() throws Exception {
                AnimalRequest req = animalRequestValido("Vaca Futura");
                req.setFechaNacimiento(LocalDate.now().plusDays(1));
                esperarBadRequest(req);
        }

        @Test
        @DisplayName("POST /api/v1/animales - Rodeo de otro establecimiento retorna 403")
        @SuppressWarnings("null")
        void cargarAnimal_rodeoDeOtroEstablecimiento_forbidden() throws Exception {
                Establecimiento otroEst = new Establecimiento();
                otroEst.setNombre("Otro Campo Rodeo");
                otroEst.setLatitud(-35.0);
                otroEst.setLongitud(-59.0);
                otroEst.setActivo(true);
                otroEst.setFechaAlta(LocalDate.now());
                otroEst.setEmpleados(new ArrayList<>());
                otroEst = establecimientoRepository.save(otroEst);
                RodeoLote rodeoAjeno = new RodeoLote(otroEst);
                rodeoAjeno.setNombre("Rodeo Ajeno");
                rodeoAjeno = rodeoLoteRepository.save(rodeoAjeno);

                AnimalRequest req = animalRequestValido("Vaca Rodeo Ajeno");
                req.setRodeoLoteId(rodeoAjeno.getId());
                mockMvc.perform(post("/api/v1/animales")
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(req)))
                                .andExpect(status().isForbidden());
                assertThat(animalRepository.findAll())
                                .noneMatch(a -> req.getIdCaravanaOficial().equals(a.getIdCaravanaOficial()));
        }

        @Test
        @DisplayName("POST /api/v1/animales - Rodeo inactivo retorna 400")
        @SuppressWarnings("null")
        void cargarAnimal_rodeoInactivo_badRequest() throws Exception {
                RodeoLote inactivo = new RodeoLote(establecimientoRepository.findById(establecimientoId).get());
                inactivo.setNombre("Rodeo Inactivo");
                inactivo.setActivo(false);
                inactivo = rodeoLoteRepository.save(inactivo);

                AnimalRequest req = animalRequestValido("Vaca Rodeo Inactivo");
                req.setRodeoLoteId(inactivo.getId());
                esperarBadRequest(req);
        }

        @Test
        @DisplayName("POST /api/v1/animales - Alias duplicado en el establecimiento retorna 400")
        void cargarAnimal_aliasDuplicado_badRequest() throws Exception {
                crearAnimal("Lola", establecimientoId, rodeoLoteId);
                esperarBadRequest(animalRequestValido("Lola"));
        }

        // =========================================================================
        // GET /api/v1/animales — listarAnimales
        // =========================================================================

        @Test
        @DisplayName("GET /api/v1/animales - Productor ve los animales de su establecimiento")
        @SuppressWarnings("null")
        void listarAnimales_asProductor_retornaAnimalesDelEstablecimiento() throws Exception {
                crearAnimal("Vaca 1", establecimientoId, rodeoLoteId);
                crearAnimal("Vaca 2", establecimientoId, rodeoLoteId);

                mockMvc.perform(get("/api/v1/animales")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.length()").value(2));
        }

        @Test
        @DisplayName("GET /api/v1/animales - Veterinario ve los animales de su establecimiento")
        @SuppressWarnings("null")
        void listarAnimales_asVeterinario_retornaAnimalesDelEstablecimiento() throws Exception {
                crearAnimal("Toro Vet", establecimientoId, rodeoLoteId);

                mockMvc.perform(get("/api/v1/animales")
                                .header("Authorization", "Bearer " + veterinarioToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.length()").value(1))
                                .andExpect(jsonPath("$[0].alias").value("Toro Vet"));
        }

        @Test
        @DisplayName("GET /api/v1/animales - Campero ve los animales de su establecimiento")
        @SuppressWarnings("null")
        void listarAnimales_asCampero_retornaAnimalesDelEstablecimiento() throws Exception {
                crearAnimal("Toro Camp", establecimientoId, rodeoLoteId);

                mockMvc.perform(get("/api/v1/animales")
                                .header("Authorization", "Bearer " + camperoToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.length()").value(1));
        }

        @Test
        @DisplayName("GET /api/v1/animales - Admin ve todos los animales del sistema")
        @SuppressWarnings("null")
        void listarAnimales_asAdmin_retornaTodosLosAnimales() throws Exception {
                // Segundo productor con su propio establecimiento
                Usuario otroProductor = new Usuario();
                otroProductor.setEmail("otro@vigia.dev");
                otroProductor.setPasswordHash(passwordEncoder.encode("otro123"));
                otroProductor.setNombre("Otro");
                otroProductor.setRol(Rol.PRODUCTOR);
                otroProductor.setActivo(true);
                otroProductor = usuarioRepository.save(otroProductor);

                Establecimiento otroEst = new Establecimiento();
                otroEst.setNombre("Otro Campo");
                otroEst.setLatitud(-35.0);
                otroEst.setLongitud(-59.0);
                otroEst.setActivo(true);
                otroEst.setFechaAlta(LocalDate.now());
                otroEst.setEmpleados(new ArrayList<>());
                otroEst.getEmpleados().add(new Empleado(otroEst, otroProductor));
                final Establecimiento savedOtroEst = establecimientoRepository.save(otroEst);

                RodeoLote otroRodeo = new RodeoLote(savedOtroEst);
                otroRodeo.setNombre("Otro Rodeo");
                otroRodeo = rodeoLoteRepository.save(otroRodeo);

                final String otroToken = getTokenFor("otro@vigia.dev", "otro123");

                crearAnimal("Animal Est1", establecimientoId, rodeoLoteId);
                crearAnimalConToken("Animal Est2", savedOtroEst.getId(), otroRodeo.getId(), otroToken);

                mockMvc.perform(get("/api/v1/animales")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.length()").value(2));
        }

        @Test
        @DisplayName("GET /api/v1/animales - No devuelve animales INACTIVOS")
        @SuppressWarnings("null")
        void listarAnimales_noRetornaAnimalesInactivos() throws Exception {
                Long animalInactivoId = crearAnimal("Animal Inactivo", establecimientoId, rodeoLoteId);
                crearAnimal("Animal Activo", establecimientoId, rodeoLoteId);

                mockMvc.perform(delete("/api/v1/animales/" + animalInactivoId)
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk());

                mockMvc.perform(get("/api/v1/animales")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.length()").value(1))
                                .andExpect(jsonPath("$[0].alias").value("Animal Activo"));
        }

        @Test
        @DisplayName("GET /api/v1/animales - Incluye animales con estado CON_ALERTA")
        @SuppressWarnings("null")
        void listarAnimales_incluyeAnimalesConAlerta() throws Exception {
                Animal conAlerta = new Animal(establecimientoRepository.findById(establecimientoId).get(), null);
                conAlerta.setAlias("Con Alerta");
                conAlerta.setEstadoActual(EstadoAnimal.CON_ALERTA);
                animalRepository.save(conAlerta);

                crearAnimal("Normal", establecimientoId, rodeoLoteId);

                mockMvc.perform(get("/api/v1/animales")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.length()").value(2));
        }

        @Test
        @DisplayName("GET /api/v1/animales - No devuelve animales de otros establecimientos")
        @SuppressWarnings("null")
        void listarAnimales_noRetornaAnimalesDeOtroEstablecimiento() throws Exception {
                crearAnimal("Mi Animal", establecimientoId, rodeoLoteId);

                Usuario otroProductor = new Usuario();
                otroProductor.setEmail("otro@vigia.dev");
                otroProductor.setPasswordHash(passwordEncoder.encode("otro123"));
                otroProductor.setNombre("Otro");
                otroProductor.setRol(Rol.PRODUCTOR);
                otroProductor.setActivo(true);
                otroProductor = usuarioRepository.save(otroProductor);

                Establecimiento otroEst = new Establecimiento();
                otroEst.setNombre("Otro Campo");
                otroEst.setLatitud(-35.0);
                otroEst.setLongitud(-59.0);
                otroEst.setActivo(true);
                otroEst.setFechaAlta(LocalDate.now());
                otroEst.setEmpleados(new ArrayList<>());
                otroEst.getEmpleados().add(new Empleado(otroEst, otroProductor));
                final Establecimiento savedOtroEst = establecimientoRepository.save(otroEst);

                RodeoLote otroRodeo = new RodeoLote(savedOtroEst);
                otroRodeo.setNombre("Otro Rodeo");
                otroRodeo = rodeoLoteRepository.save(otroRodeo);

                final String otroToken = getTokenFor("otro@vigia.dev", "otro123");

                crearAnimalConToken("Animal Ajeno", savedOtroEst.getId(), otroRodeo.getId(), otroToken);

                mockMvc.perform(get("/api/v1/animales")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.length()").value(1))
                                .andExpect(jsonPath("$[0].alias").value("Mi Animal"));
        }

        @Test
        @DisplayName("GET /api/v1/animales - Retorna los campos mínimos requeridos (incluye rodeoLoteNombre)")
        @SuppressWarnings("null")
        void listarAnimales_retornaCamposRequeridos() throws Exception {
                crearAnimal("Toro Campos", establecimientoId, rodeoLoteId);

                mockMvc.perform(get("/api/v1/animales")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$[0].id").exists())
                                .andExpect(jsonPath("$[0].alias").value("Toro Campos"))
                                .andExpect(jsonPath("$[0].raza").value("Angus"))
                                .andExpect(jsonPath("$[0].rodeoLoteId").value(rodeoLoteId))
                                .andExpect(jsonPath("$[0].rodeoLoteNombre").value("Rodeo Base"))
                                .andExpect(jsonPath("$[0].estadoActual").value("ACTIVO"));
        }

        @Test
        @DisplayName("GET /api/v1/animales - Retorna el último estado reproductivo del animal")
        @SuppressWarnings("null")
        void listarAnimales_conEstadoReproductivo_retornaCamposCelo() throws Exception {
                Long animalId = crearAnimal("Vaca Reproductiva", establecimientoId, rodeoLoteId);
                Animal animal = animalRepository.findById(animalId).get();

                // Estado reproductivo más antiguo (no debe aparecer)
                EstadoReproductivo estadoViejo = new EstadoReproductivo();
                estadoViejo.setAnimal(animal);
                estadoViejo.setEstado(TipoReproductivo.GESTANTE);
                estadoViejo.setFechaRegistro(java.time.LocalDateTime.now().minusDays(30));
                estadoReproductivoRepository.save(estadoViejo);

                // Estado reproductivo más reciente (debe aparecer en el response)
                EstadoReproductivo estadoActual = new EstadoReproductivo();
                estadoActual.setAnimal(animal);
                estadoActual.setEstado(TipoReproductivo.VACIA);
                estadoActual.setFechaUltParto(LocalDate.of(2025, 7, 1));
                estadoActual.setFechaUltInseminacion(LocalDate.of(2026, 7, 1));
                estadoActual.setFechaRegistro(java.time.LocalDateTime.now());
                estadoReproductivoRepository.save(estadoActual);

                // Flush y clear: vacia la caché L1 de Hibernate para que el @EntityGraph
                // recargue la colección estadosReproductivos desde la BD
                entityManager.flush();
                entityManager.clear();

                mockMvc.perform(get("/api/v1/animales")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$[0].estadoReproductivo").value("VACIA"))
                                .andExpect(jsonPath("$[0].fechaUltimoParto").value("2025-07-01"))
                                .andExpect(jsonPath("$[0].fechaUltimaInseminacion").value("2026-07-01"));
        }

        @Test
        @DisplayName("GET /api/v1/animales - Lista vacía cuando no hay animales activos")
        void listarAnimales_sinAnimales_retornaListaVacia() throws Exception {
                mockMvc.perform(get("/api/v1/animales")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.length()").value(0));
        }

        @Test
        @DisplayName("GET /api/v1/animales - Sin autenticación recibe 401")
        void listarAnimales_sinAuth_forbidden() throws Exception {
                mockMvc.perform(get("/api/v1/animales"))
                                .andExpect(status().isUnauthorized());
        }

        // =========================================================================
        // GET /api/v1/animales/{id}
        // =========================================================================

        @Test
        @DisplayName("GET /api/v1/animales/{id} - Productor obtiene su animal exitosamente")
        @SuppressWarnings("null")
        void getAnimalById_asProductor_success() throws Exception {
                Long animalId = crearAnimal("Toro Get", establecimientoId, rodeoLoteId);

                mockMvc.perform(get("/api/v1/animales/" + animalId)
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.id").value(animalId))
                                .andExpect(jsonPath("$.alias").value("Toro Get"));
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id} - Admin obtiene cualquier animal")
        @SuppressWarnings("null")
        void getAnimalById_asAdmin_success() throws Exception {
                Long animalId = crearAnimal("Toro Admin", establecimientoId, rodeoLoteId);

                mockMvc.perform(get("/api/v1/animales/" + animalId)
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.id").value(animalId));
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id} - Animal inexistente retorna 400")
        void getAnimalById_inexistente_badRequest() throws Exception {
                mockMvc.perform(get("/api/v1/animales/9999")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id} - Sin autenticación recibe 401")
        void getAnimalById_sinAuth_forbidden() throws Exception {
                mockMvc.perform(get("/api/v1/animales/1"))
                                .andExpect(status().isUnauthorized());
        }

        // =========================================================================
        // Badge de calibración: misma regla que SaludDetectorStrategyImpl (calibra
        // hasta tener perfil, con los primeros 7 días de datos de su caravana)
        // =========================================================================

        @SuppressWarnings("null")
        private Animal animalConCaravana(String nombre, LocalDate fechaAlta, LocalDate fechaAsignacion, String devEui)
                        throws Exception {
                Animal animal = animalRepository.findById(crearAnimal(nombre, establecimientoId, rodeoLoteId))
                                .orElseThrow();
                animal.setFechaAlta(fechaAlta);
                if (devEui != null) {
                        Caravana caravana = new Caravana();
                        caravana.setCodigo("C-" + devEui);
                        caravana.setActivo(true);
                        caravana.setDevEui(devEui);
                        caravana.setFechaAsignacion(fechaAsignacion);
                        animal.setCaravana(caravanaRepository.save(caravana));
                }
                return animalRepository.save(animal);
        }

        private void telemetriaEn(Animal animal, LocalDateTime fechaHora) {
                Telemetria t = new Telemetria();
                t.setCaravana(animal.getCaravana());
                t.setFechaHora(fechaHora);
                t.setLatitud(-34.1);
                t.setLongitud(-58.1);
                telemetriaRepository.save(t);
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id} - Alta de hace años y primer dato de hace 3 días: sigue en calibración")
        void getAnimalById_altaViejaConDatosRecientes_sigueEnCalibracion() throws Exception {
                Animal animal = animalConCaravana("Vaca Vieja", LocalDate.now().minusYears(3),
                                LocalDate.now().minusDays(10), "DEV-CAL-001");
                telemetriaEn(animal, LocalDateTime.now().minusDays(3));
                telemetriaEn(animal, LocalDateTime.now().minusHours(1));

                mockMvc.perform(get("/api/v1/animales/" + animal.getId())
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.enCalibracion").value(true))
                                .andExpect(jsonPath("$.diasRestantesCalibracion").value(4));
        }

        @Test
        @DisplayName("GET /api/v1/animales/mapa - Badge de calibración: con perfil, sin datos, con datos, sin caravana")
        void getPosicionesMapa_badgeDeCalibracion_mismaReglaQueSalud() throws Exception {
                Animal calibrado = animalConCaravana("Calibrada", LocalDate.now(), LocalDate.now(), "DEV-CAL-002");
                PerfilReferencia perfil = new PerfilReferencia();
                perfil.setAnimal(calibrado);
                perfil.setPerfilJson("{}");
                perfil.setFechaCalculo(LocalDateTime.now());
                perfilReferenciaRepository.save(perfil);

                Animal sinDatos = animalConCaravana("Sin Datos", null, LocalDate.now(), "DEV-CAL-003");
                Animal conDatos = animalConCaravana("Con Datos", LocalDate.now().minusYears(3), null, "DEV-CAL-004");
                telemetriaEn(conDatos, LocalDateTime.now().minusDays(3));
                Animal sinCaravana = animalConCaravana("Sin Caravana", LocalDate.now(), null, null);

                mockMvc.perform(get("/api/v1/animales/mapa")
                                .param("establecimientoId", establecimientoId.toString())
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$[?(@.id == " + calibrado.getId() + ")].enCalibracion").value(false))
                                .andExpect(jsonPath("$[?(@.id == " + sinDatos.getId() + ")].enCalibracion").value(true))
                                .andExpect(jsonPath("$[?(@.id == " + sinDatos.getId() + ")].diasRestantesCalibracion")
                                                .value(7))
                                .andExpect(jsonPath("$[?(@.id == " + conDatos.getId() + ")].enCalibracion").value(true))
                                .andExpect(jsonPath("$[?(@.id == " + conDatos.getId() + ")].diasRestantesCalibracion")
                                                .value(4))
                                .andExpect(jsonPath("$[?(@.id == " + sinCaravana.getId() + ")].enCalibracion")
                                                .value((Object) null));
        }

        // =========================================================================
        // DELETE /api/v1/animales/{id}
        // =========================================================================

        @Test
        @DisplayName("DELETE /api/v1/animales/{id} - Productor desactiva su animal exitosamente")
        @SuppressWarnings("null")
        void desactivarAnimal_asProductor_success() throws Exception {
                Long animalId = crearAnimal("Toro Delete", establecimientoId, rodeoLoteId);

                mockMvc.perform(delete("/api/v1/animales/" + animalId)
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk());

                // Verificar baja lógica en BD
                assertThat(animalRepository.findById(animalId)).isPresent();
                assertThat(animalRepository.findById(animalId).get().getEstadoActual())
                                .isEqualTo(EstadoAnimal.INACTIVO);
        }

        @Test
        @DisplayName("DELETE /api/v1/animales/{id} - Animal ya inactivo retorna 400")
        @SuppressWarnings("null")
        void desactivarAnimal_yaInactivo_badRequest() throws Exception {
                Long animalId = crearAnimal("Toro Inactivo", establecimientoId, rodeoLoteId);

                // Desactivar primera vez
                mockMvc.perform(delete("/api/v1/animales/" + animalId)
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk());

                // Intentar desactivar de nuevo → 400
                mockMvc.perform(delete("/api/v1/animales/" + animalId)
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("DELETE /api/v1/animales/{id} - Animal inexistente retorna 400")
        void desactivarAnimal_inexistente_badRequest() throws Exception {
                mockMvc.perform(delete("/api/v1/animales/9999")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("DELETE /api/v1/animales/{id} - Admin recibe 403 Forbidden")
        void desactivarAnimal_asAdmin_forbidden() throws Exception {
                mockMvc.perform(delete("/api/v1/animales/1")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("DELETE /api/v1/animales/{id} - Productor ajeno al establecimiento recibe 403")
        @SuppressWarnings("null")
        void desactivarAnimal_productorAjeno_forbidden() throws Exception {
                Long animalId = crearAnimal("Toro Ajeno", establecimientoId, rodeoLoteId);

                // Crear segundo productor SIN vínculo con el establecimiento
                Usuario otroProductor = new Usuario();
                otroProductor.setEmail("otro@vigia.dev");
                otroProductor.setPasswordHash(passwordEncoder.encode("otro123"));
                otroProductor.setNombre("Otro");
                otroProductor.setRol(Rol.PRODUCTOR);
                otroProductor.setActivo(true);
                otroProductor = usuarioRepository.save(otroProductor);

                // Darle su propio establecimiento para que pueda autenticarse
                Establecimiento otroEst = new Establecimiento();
                otroEst.setNombre("Otro Campo");
                otroEst.setLatitud(-36.0);
                otroEst.setLongitud(-60.0);
                otroEst.setActivo(true);
                otroEst.setFechaAlta(LocalDate.now());
                otroEst.setEmpleados(new ArrayList<>());
                otroEst.getEmpleados().add(new Empleado(otroEst, otroProductor));
                establecimientoRepository.save(otroEst);

                String otroToken = getTokenFor("otro@vigia.dev", "otro123");

                mockMvc.perform(delete("/api/v1/animales/" + animalId)
                                .header("Authorization", "Bearer " + otroToken))
                                .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("POST /api/v1/animales/{id}/estado-reproductivo - Productor registra exitosamente")
        @SuppressWarnings("null")
        void registrarEstadoReproductivo_asProductor_success() throws Exception {
                Long animalId = crearAnimal("Vaca 1", establecimientoId, rodeoLoteId);

                EstadoReproductivoRequest request = new EstadoReproductivoRequest();
                request.setEstado(TipoReproductivo.VACIA);
                request.setFechaUltimoParto(LocalDate.now().minusDays(30));
                request.setFechaUltimaInseminacion(LocalDate.now().minusDays(10));

                mockMvc.perform(post("/api/v1/animales/" + animalId + "/estado-reproductivo")
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.estado").value("VACIA"))
                                .andExpect(jsonPath("$.origen").value("MANUAL"));
        }

        @Test
        @DisplayName("POST /api/v1/animales/{id}/estado-reproductivo - Falla por fechas futuras")
        @SuppressWarnings("null")
        void registrarEstadoReproductivo_fechasFuturas_badRequest() throws Exception {
                Long animalId = crearAnimal("Vaca 2", establecimientoId, rodeoLoteId);

                EstadoReproductivoRequest request = new EstadoReproductivoRequest();
                request.setEstado(TipoReproductivo.VACIA);
                request.setFechaUltimoParto(LocalDate.now().plusDays(10));

                mockMvc.perform(post("/api/v1/animales/" + animalId + "/estado-reproductivo")
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("POST /api/v1/animales/{id}/estado-reproductivo - Exito con cualquier fecha")
        @SuppressWarnings("null")
        void registrarEstadoReproductivo_fechasCualquiera_success() throws Exception {
                Long animalId = crearAnimal("Vaca 3", establecimientoId, rodeoLoteId);

                EstadoReproductivoRequest request = new EstadoReproductivoRequest();
                request.setEstado(TipoReproductivo.VACIA);
                request.setFechaUltimaInseminacion(LocalDate.now().minusDays(20));
                request.setFechaUltimoParto(LocalDate.now().minusDays(10));

                mockMvc.perform(post("/api/v1/animales/" + animalId + "/estado-reproductivo")
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isCreated());
        }

        @Test
        @DisplayName("POST /api/v1/animales/{id}/estado-reproductivo - Admin recibe 403")
        @SuppressWarnings("null")
        void registrarEstadoReproductivo_asAdmin_forbidden() throws Exception {
                Long animalId = crearAnimal("Vaca 4", establecimientoId, rodeoLoteId);

                EstadoReproductivoRequest request = new EstadoReproductivoRequest();
                request.setEstado(TipoReproductivo.VACIA);

                mockMvc.perform(post("/api/v1/animales/" + animalId + "/estado-reproductivo")
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("PUT /api/v1/animales/{id}/estado-reproductivo/{estadoId} - Productor edita exitosamente")
        @SuppressWarnings("null")
        void editarEstadoReproductivo_asProductor_success() throws Exception {
                Long animalId = crearAnimal("Vaca 5", establecimientoId, rodeoLoteId);

                EstadoReproductivoRequest request = new EstadoReproductivoRequest();
                request.setEstado(TipoReproductivo.VACIA);

                MvcResult createResult = mockMvc.perform(post("/api/v1/animales/" + animalId + "/estado-reproductivo")
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isCreated())
                                .andReturn();

                Long estadoId = objectMapper.readTree(createResult.getResponse().getContentAsString()).get("id")
                                .asLong();

                EstadoReproductivoRequest editRequest = new EstadoReproductivoRequest();
                editRequest.setEstado(TipoReproductivo.GESTANTE);
                editRequest.setFechaUltimaInseminacion(LocalDate.now().minusDays(30));

                mockMvc.perform(put("/api/v1/animales/" + animalId + "/estado-reproductivo/" + estadoId)
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(editRequest)))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.estado").value("GESTANTE"));
        }

        private static final String MSG_SOLO_HEMBRAS = "Los estados reproductivos son solo para hembras.";

        @Test
        @DisplayName("POST y PUT estado-reproductivo - Un macho retorna 400")
        @SuppressWarnings("null")
        void estadoReproductivo_macho_badRequest() throws Exception {
                Long animalId = crearAnimal("Vaca a corregir", establecimientoId, rodeoLoteId);
                EstadoReproductivoRequest request = new EstadoReproductivoRequest();
                request.setEstado(TipoReproductivo.VACIA);
                MvcResult creado = mockMvc.perform(post("/api/v1/animales/" + animalId + "/estado-reproductivo")
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isCreated())
                                .andReturn();
                Long estadoId = objectMapper.readTree(creado.getResponse().getContentAsString()).get("id").asLong();

                // Se cargó como hembra por error y ahora se corrige a macho.
                Animal animal = animalRepository.findById(animalId).orElseThrow();
                animal.setSexo(Sexo.MACHO);
                animalRepository.saveAndFlush(animal);

                mockMvc.perform(post("/api/v1/animales/" + animalId + "/estado-reproductivo")
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isBadRequest())
                                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                                                .string(org.hamcrest.Matchers.containsString(MSG_SOLO_HEMBRAS)));
                mockMvc.perform(put("/api/v1/animales/" + animalId + "/estado-reproductivo/" + estadoId)
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isBadRequest())
                                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                                                .string(org.hamcrest.Matchers.containsString(MSG_SOLO_HEMBRAS)));
        }

        @Test
        @DisplayName("POST estado-reproductivo/csv - Un macho es error de fila y no se guarda nada")
        @SuppressWarnings("null")
        void cargarEstadosExcel_macho_errorDeFila() throws Exception {
                crearAnimal("Vaca CSV", establecimientoId, rodeoLoteId);
                Long toroId = crearAnimal("Toro CSV", establecimientoId, rodeoLoteId);
                Animal toro = animalRepository.findById(toroId).orElseThrow();
                toro.setSexo(Sexo.MACHO);
                animalRepository.saveAndFlush(toro);

                String csvContent = "IdCaravana,Alias,Estado,FechaUltimoParto,FechaUltimaInseminacion\n" +
                                ",Vaca CSV,GESTANTE,,\n" +
                                ",Toro CSV,VACIA,,\n";
                MockMultipartFile file = new MockMultipartFile("file", "estados.csv", "text/csv",
                                csvContent.getBytes());

                mockMvc.perform(multipart("/api/v1/animales/estado-reproductivo/csv")
                                .file(file)
                                .param("establecimientoId", establecimientoId.toString())
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isUnprocessableEntity())
                                .andExpect(jsonPath("$.exitosos").value(0))
                                .andExpect(jsonPath("$.fallidos").value(1))
                                .andExpect(jsonPath("$.errores[0].fila").value(3))
                                .andExpect(jsonPath("$.errores[0].error").value("Toro CSV: " + MSG_SOLO_HEMBRAS));
        }

        // =========================================================================
        // GET /api/v1/animales/{id}/estado-reproductivo (historial reproductivo
        // consolidado)
        // =========================================================================

        @Test
        @DisplayName("GET estado-reproductivo - Sale íntegro de estados_reproductivos, ordenado desc")
        @SuppressWarnings("null")
        void historialReproductivo_soloEstadosReproductivos_ordenadoDesc() throws Exception {
                Long animalId = crearAnimal("Vaca Historial", establecimientoId, rodeoLoteId);
                Animal animal = animalRepository.findById(animalId).orElseThrow();
                Usuario productor = usuarioRepository.findByEmail("productor@vigia.dev").orElseThrow();

                // 1) Parto (estado PARIDA manual) - el más antiguo
                EstadoReproductivo manual = new EstadoReproductivo();
                manual.setAnimal(animal);
                manual.setEstado(TipoReproductivo.PARIDA);
                manual.setOrigen(dev.vigia.backend.model.OrigenEstado.MANUAL);
                manual.setUsuarioRegistrador(productor);
                manual.setFechaUltParto(LocalDate.of(2026, 1, 10));
                manual.setFechaRegistro(LocalDateTime.now().minusDays(5));
                estadoReproductivoRepository.save(manual);

                // 2) Celo automático (ml-celo) - intermedio
                EstadoReproductivo automatico = new EstadoReproductivo();
                automatico.setAnimal(animal);
                automatico.setEstado(TipoReproductivo.POSIBLE_CELO);
                automatico.setOrigen(dev.vigia.backend.model.OrigenEstado.AUTOMATICO);
                automatico.setFechaRegistro(LocalDateTime.now().minusDays(2));
                estadoReproductivoRepository.save(automatico);

                // 3) Inseminación: fila INSEMINADA (la crea intervenirAlerta) - la más reciente
                EstadoReproductivo insem = new EstadoReproductivo();
                insem.setAnimal(animal);
                insem.setEstado(TipoReproductivo.INSEMINADA);
                insem.setOrigen(dev.vigia.backend.model.OrigenEstado.MANUAL);
                insem.setUsuarioRegistrador(productor);
                insem.setFechaUltInseminacion(LocalDate.now().minusDays(1));
                insem.setFechaRegistro(LocalDateTime.now().minusDays(1));
                estadoReproductivoRepository.save(insem);

                // Intervención suelta: NO debe aparecer (el historial ya no fusiona
                // intervenciones)
                Intervencion revision = new Intervencion();
                revision.setAnimal(animal);
                revision.setInterventor(productor);
                revision.setDescripcion("Control sanitario");
                revision.setTipo(TipoIntervencion.REVISION_VETERINARIA);
                revision.setFechaHora(LocalDateTime.now());
                intervencionRepository.save(revision);

                entityManager.flush();
                entityManager.clear();

                mockMvc.perform(get("/api/v1/animales/" + animalId + "/estado-reproductivo")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.length()").value(3))
                                .andExpect(jsonPath("$[0].estado").value("INSEMINADA"))
                                .andExpect(jsonPath("$[0].origen").value("MANUAL"))
                                .andExpect(jsonPath("$[0].registradoPor").value("Productor"))
                                .andExpect(jsonPath("$[1].estado").value("POSIBLE_CELO"))
                                .andExpect(jsonPath("$[1].origen").value("AUTOMATICO"))
                                .andExpect(jsonPath("$[1].registradoPor").isEmpty())
                                .andExpect(jsonPath("$[2].estado").value("PARIDA"))
                                .andExpect(jsonPath("$[2].fechaUltimoParto").value("2026-01-10"))
                                .andExpect(jsonPath("$[2].origen").value("MANUAL"))
                                .andExpect(jsonPath("$[2].registradoPor").value("Productor"));
        }

        @Test
        @DisplayName("GET estado-reproductivo - Ordenado desc; mismo estado con distinto origen (manual vs automático)")
        @SuppressWarnings("null")
        void historialReproductivo_ordenDescYOrigen() throws Exception {
                Long animalId = crearAnimal("Vaca Eventos", establecimientoId, rodeoLoteId);
                Animal animal = animalRepository.findById(animalId).orElseThrow();
                Usuario productor = usuarioRepository.findByEmail("productor@vigia.dev").orElseThrow();

                EstadoReproductivo gestante = new EstadoReproductivo();
                gestante.setAnimal(animal);
                gestante.setEstado(TipoReproductivo.GESTANTE);
                gestante.setOrigen(dev.vigia.backend.model.OrigenEstado.MANUAL);
                gestante.setUsuarioRegistrador(productor);
                gestante.setFechaRegistro(LocalDateTime.now().minusDays(30));
                estadoReproductivoRepository.save(gestante);

                // Celo cargado a mano -> origen MANUAL
                EstadoReproductivo celoManual = new EstadoReproductivo();
                celoManual.setAnimal(animal);
                celoManual.setEstado(TipoReproductivo.CELO);
                celoManual.setOrigen(dev.vigia.backend.model.OrigenEstado.MANUAL);
                celoManual.setUsuarioRegistrador(productor);
                celoManual.setFechaRegistro(LocalDateTime.now().minusDays(20));
                estadoReproductivoRepository.save(celoManual);

                // Celo detectado por ml-celo -> origen AUTOMATICO (mismo estado, distinto
                // origen)
                EstadoReproductivo celoAuto = new EstadoReproductivo();
                celoAuto.setAnimal(animal);
                celoAuto.setEstado(TipoReproductivo.POSIBLE_CELO);
                celoAuto.setOrigen(dev.vigia.backend.model.OrigenEstado.AUTOMATICO);
                celoAuto.setFechaRegistro(LocalDateTime.now().minusDays(10));
                estadoReproductivoRepository.save(celoAuto);

                EstadoReproductivo parida = new EstadoReproductivo();
                parida.setAnimal(animal);
                parida.setEstado(TipoReproductivo.PARIDA);
                parida.setOrigen(dev.vigia.backend.model.OrigenEstado.MANUAL);
                parida.setUsuarioRegistrador(productor);
                parida.setFechaUltParto(LocalDate.of(2026, 8, 1));
                parida.setFechaRegistro(LocalDateTime.now().minusDays(3));
                estadoReproductivoRepository.save(parida);

                entityManager.flush();
                entityManager.clear();

                mockMvc.perform(get("/api/v1/animales/" + animalId + "/estado-reproductivo")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.length()").value(4))
                                .andExpect(jsonPath("$[0].estado").value("PARIDA"))
                                .andExpect(jsonPath("$[1].estado").value("POSIBLE_CELO"))
                                .andExpect(jsonPath("$[1].origen").value("AUTOMATICO"))
                                .andExpect(jsonPath("$[2].estado").value("CELO"))
                                .andExpect(jsonPath("$[2].origen").value("MANUAL"))
                                .andExpect(jsonPath("$[3].estado").value("GESTANTE"))
                                .andExpect(jsonPath("$[3].origen").value("MANUAL"));
        }

        @Test
        @DisplayName("GET estado-reproductivo - Carga masiva conserva su origen CARGA_MASIVA")
        @SuppressWarnings("null")
        void historialReproductivo_cargaMasiva_origen() throws Exception {
                Long animalId = crearAnimal("Vaca Masiva", establecimientoId, rodeoLoteId);
                Animal animal = animalRepository.findById(animalId).orElseThrow();
                Usuario productor = usuarioRepository.findByEmail("productor@vigia.dev").orElseThrow();

                EstadoReproductivo masivo = new EstadoReproductivo();
                masivo.setAnimal(animal);
                masivo.setEstado(TipoReproductivo.VACIA);
                masivo.setOrigen(dev.vigia.backend.model.OrigenEstado.CARGA_MASIVA);
                masivo.setUsuarioRegistrador(productor);
                masivo.setFechaRegistro(LocalDateTime.now());
                estadoReproductivoRepository.save(masivo);

                entityManager.flush();
                entityManager.clear();

                mockMvc.perform(get("/api/v1/animales/" + animalId + "/estado-reproductivo")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$[0].origen").value("CARGA_MASIVA"));
        }

        @Test
        @DisplayName("GET estado-reproductivo - Campero autorizado (200)")
        void historialReproductivo_comoCampero_ok() throws Exception {
                Long animalId = crearAnimal("Vaca Campero", establecimientoId, rodeoLoteId);

                mockMvc.perform(get("/api/v1/animales/" + animalId + "/estado-reproductivo")
                                .header("Authorization", "Bearer " + camperoToken))
                                .andExpect(status().isOk());
        }

        @Test
        @DisplayName("GET estado-reproductivo - Admin ve el historial (bypass de establecimiento)")
        @SuppressWarnings("null")
        void historialReproductivo_comoAdmin_ok() throws Exception {
                Long animalId = crearAnimal("Vaca Admin", establecimientoId, rodeoLoteId);
                Animal animal = animalRepository.findById(animalId).orElseThrow();

                EstadoReproductivo e = new EstadoReproductivo();
                e.setAnimal(animal);
                e.setEstado(TipoReproductivo.VACIA);
                e.setOrigen(dev.vigia.backend.model.OrigenEstado.MANUAL);
                e.setFechaRegistro(LocalDateTime.now());
                estadoReproductivoRepository.save(e);
                entityManager.flush();
                entityManager.clear();

                mockMvc.perform(get("/api/v1/animales/" + animalId + "/estado-reproductivo")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.length()").value(1));
        }

        @Test
        @DisplayName("GET estado-reproductivo - Usuario de otro establecimiento recibe 403")
        @SuppressWarnings("null")
        void historialReproductivo_aislamientoPorEstablecimiento_forbidden() throws Exception {
                Establecimiento est2 = new Establecimiento();
                est2.setNombre("Estancia Ajena");
                est2.setActivo(true);
                est2.setFechaAlta(LocalDate.now());
                est2.setEmpleados(new ArrayList<>());
                est2 = establecimientoRepository.save(est2);

                RodeoLote rodeo2 = new RodeoLote(est2);
                rodeo2.setNombre("Rodeo Ajeno");
                rodeo2 = rodeoLoteRepository.save(rodeo2);

                Animal animalAjeno = new Animal(est2, rodeo2);
                animalAjeno.setAlias("Vaca Ajena");
                animalAjeno.setEstadoActual(EstadoAnimal.ACTIVO);
                animalAjeno = animalRepository.save(animalAjeno);

                mockMvc.perform(get("/api/v1/animales/" + animalAjeno.getId() + "/estado-reproductivo")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isForbidden());
        }

        private MockMultipartFile generateExcel(String[] headers, String[][] rows) throws Exception {
                org.apache.poi.ss.usermodel.Workbook workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook();
                org.apache.poi.ss.usermodel.Sheet sheet = workbook.createSheet("Animales");

                org.apache.poi.ss.usermodel.Row headerRow = sheet.createRow(0);
                for (int i = 0; i < headers.length; i++) {
                        headerRow.createCell(i).setCellValue(headers[i]);
                }

                for (int r = 0; r < rows.length; r++) {
                        org.apache.poi.ss.usermodel.Row row = sheet.createRow(r + 1);
                        for (int c = 0; c < rows[r].length; c++) {
                                if (rows[r][c] != null) {
                                        row.createCell(c).setCellValue(rows[r][c]);
                                }
                        }
                }

                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                workbook.write(bos);
                workbook.close();

                return new MockMultipartFile(
                                "file", "test.xlsx",
                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                bos.toByteArray());
        }

        @Test
        @DisplayName("POST /api/v1/animales/csv - Carga Exitosa (Productor)")
        @SuppressWarnings("null")
        void cargarAnimalesExcel_asProductor_success() throws Exception {
                String[] headers = { "IdCaravana", "Alias", "FechaNacimiento", "Raza", "RodeoLote" };
                String[][] rows = {
                                { "X-123", "Vaca Excel", "2020-01-01", "Angus", "Rodeo Base" }
                };

                MockMultipartFile file = generateExcel(headers, rows);

                mockMvc.perform(multipart("/api/v1/animales/csv")
                                .file(file)
                                .param("establecimientoId", establecimientoId.toString())
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.procesados").value(1))
                                .andExpect(jsonPath("$.exitosos").value(1))
                                .andExpect(jsonPath("$.fallidos").value(0))
                                .andExpect(jsonPath("$.animales[0].alias").value("Vaca Excel"))
                                .andExpect(jsonPath("$.animales[0].rodeoLoteId").value(rodeoLoteId))
                                .andExpect(jsonPath("$.animales[0].individuoId").isNumber());
                assertThat(animalRepository.findAll()).allSatisfy(a -> assertThat(a.getIndividuo()).isNotNull());
        }

        @Test
        @DisplayName("POST /api/v1/animales/csv - Con columna Sensor opcional, vincula la caravana solo a la fila que la trae")
        @SuppressWarnings("null")
        void cargarAnimalesExcel_conSensorOpcional_vinculaCaravana() throws Exception {
                Caravana libre = crearCaravanaDisponible("TEST-CSV-SENSOR");
                String[] headers = { "IdCaravana", "Alias (opcional)", "FechaNacimiento", "Raza (opcional)", "RodeoLote",
                                "Sensor (opcional)" };
                String[][] rows = {
                                { "S-1", "Con Sensor", "2020-01-01", "Angus", "Rodeo Base", "TEST-CSV-SENSOR" },
                                { "S-2", "Sin Sensor", "2020-01-01", "Angus", "Rodeo Base", null }
                };

                mockMvc.perform(multipart("/api/v1/animales/csv")
                                .file(generateExcel(headers, rows))
                                .param("establecimientoId", establecimientoId.toString())
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.exitosos").value(2))
                                .andExpect(jsonPath("$.animales[0].caravanaDevEui").value("TEST-CSV-SENSOR"))
                                .andExpect(jsonPath("$.animales[1].caravanaId").doesNotExist());

                Caravana enDb = caravanaRepository.findById(libre.getId()).orElseThrow();
                assertThat(enDb.getEstadoSensor()).isEqualTo(EstadoSensor.VINCULADO);
                assertThat(enDb.getFechaAsignacion()).isEqualTo(LocalDate.now());
        }

        @Test
        @DisplayName("POST /api/v1/animales/csv - Fecha y rodeo obligatorios, rodeo inexistente no se crea")
        @SuppressWarnings("null")
        void cargarAnimalesExcel_validacionesAltaManual_noGuardaNada() throws Exception {
                String[] headers = { "IdCaravana", "Alias", "FechaNacimiento", "Raza", "RodeoLote" };
                String[][] rows = {
                                { "X-1", "Vaca OK", "2020-01-01", "Angus", "Rodeo Base" },
                                { "X-2", "Vaca Sin Fecha", null, "Angus", "Rodeo Base" },
                                { "X-3", "Vaca Sin Rodeo", "2020-01-01", "Angus", null },
                                { "X-4", "Vaca Rodeo Nuevo", "2020-01-01", "Angus", "Rodeo Inventado" }
                };
                MockMultipartFile file = generateExcel(headers, rows);

                mockMvc.perform(multipart("/api/v1/animales/csv")
                                .file(file)
                                .param("establecimientoId", establecimientoId.toString())
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isUnprocessableEntity())
                                .andExpect(jsonPath("$.procesados").value(4))
                                .andExpect(jsonPath("$.exitosos").value(0))
                                .andExpect(jsonPath("$.fallidos").value(3))
                                .andExpect(jsonPath("$.errores[0]")
                                                .value("Fila 3: La fecha de nacimiento es obligatoria."))
                                .andExpect(jsonPath("$.errores[1]").value("Fila 4: El rodeo/lote es obligatorio."))
                                .andExpect(jsonPath("$.errores[2]").value(
                                                "Fila 5: El rodeo/lote 'Rodeo Inventado' no existe o no está activo en el establecimiento."));

                assertThat(animalRepository.findAll()).isEmpty();
                assertThat(rodeoLoteRepository.findByEstablecimientoId(establecimientoId)).hasSize(1);
        }

        @Test
        @DisplayName("POST /api/v1/animales/csv - Rechazo por Rol Incorrecto (Admin)")
        @SuppressWarnings("null")
        void cargarAnimalesExcel_asAdmin_forbidden() throws Exception {
                String[] headers = { "IdCaravana", "Alias", "FechaNacimiento", "Raza", "Establecimiento", "Rodeo" };
                String[][] rows = { { "X-123", "Vaca Excel", "2020-01-01", "Angus", "Estancia Test", "Rodeo Base" } };
                MockMultipartFile file = generateExcel(headers, rows);

                mockMvc.perform(multipart("/api/v1/animales/csv")
                                .file(file)
                                .param("establecimientoId", establecimientoId.toString())
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("POST /api/v1/animales/csv - Archivo mayor a 5MB")
        void cargarAnimalesExcel_fileTooLarge_badRequest() throws Exception {

                byte[] largeContent = new byte[6 * 1024 * 1024]; // 6MB
                MockMultipartFile file = new MockMultipartFile(
                                "file", "large.xlsx",
                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                largeContent);

                mockMvc.perform(multipart("/api/v1/animales/csv")
                                .file(file)
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().is4xxClientError());
        }

        // =========================================================================
        // POST /api/v1/animales/estado-reproductivo/csv
        // =========================================================================

        @Test
        @DisplayName("POST /api/v1/animales/estado-reproductivo/csv - Carga Exitosa (Productor)")
        @SuppressWarnings("null")
        void cargarEstadosExcel_asProductor_success() throws Exception {
                // Primero creamos el animal para que pueda encontrarlo
                Animal animal = new Animal();
                animal.setEstablecimiento(establecimientoRepository.findById(establecimientoId).get());
                animal.setEstadoActual(EstadoAnimal.ACTIVO);
                animal.setIdCaravanaOficial("CARAVANA-123");
                animal.setRaza("Angus");
                animal = animalRepository.save(animal);

                String csvContent = "IdCaravana,Alias,Estado,FechaUltimoParto,FechaUltimaInseminacion\n" +
                                animal.getIdCaravanaOficial() + ",,GESTANTE,2023-01-01,2023-02-01\n";

                MockMultipartFile file = new MockMultipartFile("file", "estados.csv", "text/csv",
                                csvContent.getBytes());

                mockMvc.perform(multipart("/api/v1/animales/estado-reproductivo/csv")
                                .file(file)
                                .param("establecimientoId", establecimientoId.toString())
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.procesados").value(1))
                                .andExpect(jsonPath("$.exitosos").value(1))
                                .andExpect(jsonPath("$.fallidos").value(0));
        }

        @Test
        @DisplayName("POST /api/v1/animales/estado-reproductivo/csv - Los errores informan la fila real del archivo")
        @SuppressWarnings("null")
        void cargarEstadosExcel_errores_informanFilaDelArchivo() throws Exception {
                Animal animal = new Animal();
                animal.setEstablecimiento(establecimientoRepository.findById(establecimientoId).get());
                animal.setEstadoActual(EstadoAnimal.ACTIVO);
                animal.setIdCaravanaOficial("CARAVANA-123");
                animal.setRaza("Angus");
                animal = animalRepository.save(animal);

                // Fila 2 válida, fila 3 con animal inexistente (falla al registrar), fila 4 con estado inválido
                // (falla al parsear).
                String csvContent = "IdCaravana,Alias,Estado,FechaUltimoParto,FechaUltimaInseminacion\n" +
                                animal.getIdCaravanaOficial() + ",,GESTANTE,,\n" +
                                "NO-EXISTE,,VACIA,,\n" +
                                animal.getIdCaravanaOficial() + ",,ESTADO_FALSO,,\n";

                MockMultipartFile file = new MockMultipartFile("file", "estados.csv", "text/csv",
                                csvContent.getBytes());

                mockMvc.perform(multipart("/api/v1/animales/estado-reproductivo/csv")
                                .file(file)
                                .param("establecimientoId", establecimientoId.toString())
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isUnprocessableEntity())
                                .andExpect(jsonPath("$.procesados").value(3))
                                .andExpect(jsonPath("$.exitosos").value(0))
                                .andExpect(jsonPath("$.fallidos").value(2))
                                .andExpect(jsonPath("$.errores[0].fila").value(3))
                                .andExpect(jsonPath("$.errores[0].error").value(
                                                org.hamcrest.Matchers.startsWith("NO-EXISTE: Animal no encontrado")))
                                .andExpect(jsonPath("$.errores[1].fila").value(4));
        }

        @Test
        @DisplayName("POST /api/v1/animales/estado-reproductivo/csv - Rechazo por Rol Incorrecto (Admin)")
        @SuppressWarnings("null")
        void cargarEstadosExcel_asAdmin_forbidden() throws Exception {
                String csvContent = "IdAnimal,Estado,FechaUltimoParto,FechaUltimaInseminacion\n1,GESTANTE,,\n";
                MockMultipartFile file = new MockMultipartFile("file", "estados.csv", "text/csv",
                                csvContent.getBytes());

                mockMvc.perform(multipart("/api/v1/animales/estado-reproductivo/csv")
                                .file(file)
                                .param("establecimientoId", establecimientoId.toString())
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isForbidden());
        }

        // =========================================================================
        // GET /api/v1/animales/mapa
        // =========================================================================

        @Test
        @DisplayName("GET /api/v1/animales/mapa - Listado exitoso y validacion de sin_datos_recientes")
        @SuppressWarnings("null")
        void getPosicionesMapa_success() throws Exception {
                // Configurar animal sin posición
                Long animal1Id = crearAnimal("Vaca Sin Pos", establecimientoId, rodeoLoteId);

                // Configurar animal con posición antigua (sin_datos_recientes = true)
                Long animal2Id = crearAnimal("Vaca Antigua", establecimientoId, rodeoLoteId);
                Animal animal2 = animalRepository.findById(animal2Id).orElseThrow();
                Caravana caravana2 = new Caravana();
                caravana2.setCodigo("C-ANTIGUA");
                caravana2.setActivo(true);
                caravana2.setDevEui("DEV-MET-003");
                caravana2 = caravanaRepository.save(caravana2);
                animal2.setCaravana(caravana2);
                animalRepository.save(animal2);

                Telemetria t2 = new Telemetria();
                t2.setCaravana(caravana2);
                t2.setFechaHora(LocalDateTime.now().minusMinutes(20));
                t2.setLatitud(-34.5);
                t2.setLongitud(-58.5);
                telemetriaRepository.save(t2);

                // Configurar animal con posición reciente (sin_datos_recientes = false)
                Long animal3Id = crearAnimal("Vaca Reciente", establecimientoId, rodeoLoteId);
                Animal animal3 = animalRepository.findById(animal3Id).orElseThrow();
                Caravana caravana3 = new Caravana();
                caravana3.setCodigo("C-RECIENTE");
                caravana3.setActivo(true);
                caravana3.setDevEui("DEV-MET-004");
                caravana3 = caravanaRepository.save(caravana3);
                animal3.setCaravana(caravana3);
                animalRepository.save(animal3);

                Telemetria t3 = new Telemetria();
                t3.setCaravana(caravana3);
                t3.setFechaHora(LocalDateTime.now().minusMinutes(5));
                t3.setLatitud(-34.1);
                t3.setLongitud(-58.1);
                telemetriaRepository.save(t3);

                mockMvc.perform(get("/api/v1/animales/mapa")
                                .param("establecimientoId", establecimientoId.toString())
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.length()").value(3))
                                .andExpect(jsonPath("$[?(@.id == " + animal1Id + ")].sinDatosRecientes").value(true))
                                .andExpect(jsonPath("$[?(@.id == " + animal2Id + ")].sinDatosRecientes").value(true))
                                .andExpect(jsonPath("$[?(@.id == " + animal3Id + ")].sinDatosRecientes").value(false));
        }

        @Test
        @DisplayName("GET /api/v1/animales/mapa - Aislamiento por establecimiento")
        @SuppressWarnings("null")
        void getPosicionesMapa_isolation() throws Exception {
                // Crear otro establecimiento con su rodeo
                Establecimiento est2 = new Establecimiento();
                est2.setNombre("Estancia Aislada");
                est2.setActivo(true);
                est2.setFechaAlta(LocalDate.now());
                est2.setEmpleados(new ArrayList<>()); // sin empleados
                est2 = establecimientoRepository.save(est2);

                RodeoLote rodeo2 = new RodeoLote(est2);
                rodeo2.setNombre("Rodeo 2");
                rodeo2 = rodeoLoteRepository.save(rodeo2);

                Animal animalEst2 = new Animal(est2, rodeo2);
                animalEst2.setAlias("Vaca Est 2");
                animalEst2.setEstadoActual(EstadoAnimal.ACTIVO);
                animalRepository.save(animalEst2);

                // El productor consulta su establecimiento (id 1) y no ve el del est2
                mockMvc.perform(get("/api/v1/animales/mapa")
                                .param("establecimientoId", establecimientoId.toString())
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$[?(@.id == " + animalEst2.getId() + ")]").isEmpty());

                // El productor intenta consultar mapa del est2 directamente
                mockMvc.perform(get("/api/v1/animales/mapa")
                                .param("establecimientoId", est2.getId().toString())
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("GET /api/v1/animales/mapa - El administrador ve solo el establecimiento pedido, o todos sin filtro")
        @SuppressWarnings("null")
        void getPosicionesMapa_administrador_filtraPorEstablecimiento() throws Exception {
                Long animalEst1Id = crearAnimal("Vaca Est 1", establecimientoId, rodeoLoteId);

                Establecimiento est2 = new Establecimiento();
                est2.setNombre("Estancia Admin");
                est2.setActivo(true);
                est2.setFechaAlta(LocalDate.now());
                est2.setEmpleados(new ArrayList<>());
                est2 = establecimientoRepository.save(est2);
                RodeoLote rodeo2 = new RodeoLote(est2);
                rodeo2.setNombre("Rodeo Admin");
                rodeo2 = rodeoLoteRepository.save(rodeo2);
                Animal animalEst2 = new Animal(est2, rodeo2);
                animalEst2.setAlias("Vaca Est 2");
                animalEst2.setEstadoActual(EstadoAnimal.ACTIVO);
                animalRepository.save(animalEst2);

                mockMvc.perform(get("/api/v1/animales/mapa")
                                .param("establecimientoId", est2.getId().toString())
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.length()").value(1))
                                .andExpect(jsonPath("$[0].id").value(animalEst2.getId()));

                mockMvc.perform(get("/api/v1/animales/mapa")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$[?(@.id == " + animalEst1Id + ")]").isNotEmpty())
                                .andExpect(jsonPath("$[?(@.id == " + animalEst2.getId() + ")]").isNotEmpty());
        }

        @Test
        @DisplayName("GET /api/v1/animales/mapa - Animales con y sin alertas, orden por severidad")
        @SuppressWarnings("null")
        void getPosicionesMapa_conAlertas() throws Exception {
                // 1. Animal sin alertas
                Long animal1Id = crearAnimal("Animal Sin Alertas", establecimientoId, rodeoLoteId);

                // 2. Animal con una alerta
                Long animal2Id = crearAnimal("Animal Una Alerta", establecimientoId, rodeoLoteId);
                Animal animal2 = animalRepository.findById(animal2Id).orElseThrow();
                Alerta alertaGeo = new Alerta();
                alertaGeo.setAnimal(animal2);
                alertaGeo.setDisparador(DisparadorAlerta.ABIGEATO);
                alertaGeo.setTipo("ABIGEATO");
                alertaGeo.setEstado(EstadoAlerta.PENDIENTE);
                alertaGeo.setSeveridad(SeveridadAlerta.MEDIA);
                alertaGeo.setTsGeneracion(LocalDateTime.now());
                alertaGeo.setValorUmbral(0.0);
                alertaGeo.setValorDetectado(0.0);
                alertaRepository.save(alertaGeo);

                // 3. Animal con múltiples alertas
                Long animal3Id = crearAnimal("Animal Multi Alertas", establecimientoId, rodeoLoteId);
                Animal animal3 = animalRepository.findById(animal3Id).orElseThrow();

                // Alerta Sanitaria (Severidad ALTA)
                Alerta alertaSalud = new Alerta();
                alertaSalud.setAnimal(animal3);
                alertaSalud.setDisparador(DisparadorAlerta.SALUD);
                alertaSalud.setTipo("SALUD");
                alertaSalud.setEstado(EstadoAlerta.PENDIENTE);
                alertaSalud.setSeveridad(SeveridadAlerta.ALTA);
                alertaSalud.setTsGeneracion(LocalDateTime.now());
                alertaSalud.setValorUmbral(0.0);
                alertaSalud.setValorDetectado(0.0);
                alertaRepository.save(alertaSalud);

                // Alerta Reproductiva (Severidad BAJA)
                Alerta alertaRepro = new Alerta();
                alertaRepro.setAnimal(animal3);
                alertaRepro.setDisparador(DisparadorAlerta.CELO);
                alertaRepro.setTipo("CELO");
                alertaRepro.setEstado(EstadoAlerta.PENDIENTE);
                alertaRepro.setSeveridad(SeveridadAlerta.BAJA);
                alertaRepro.setTsGeneracion(LocalDateTime.now());
                alertaRepro.setValorUmbral(0.0);
                alertaRepro.setValorDetectado(0.0);
                alertaRepository.save(alertaRepro);

                mockMvc.perform(get("/api/v1/animales/mapa")
                                .param("establecimientoId", establecimientoId.toString())
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                // Animal 1: 0 alertas
                                .andExpect(jsonPath("$[?(@.id == " + animal1Id + ")].alertasAnimal.length()").value(0))
                                // Animal 2: 1 alerta
                                .andExpect(jsonPath("$[?(@.id == " + animal2Id + ")].alertasAnimal.length()").value(1))
                                .andExpect(jsonPath("$[?(@.id == " + animal2Id + ")].alertasAnimal[0].tipo")
                                                .value("ABIGEATO"))
                                .andExpect(jsonPath("$[?(@.id == " + animal2Id + ")].alertasAnimal[0].severidad")
                                                .value("MEDIA"))
                                // Animal 3: 2 alertas, ordenadas por severidad (ALTA primero)
                                .andExpect(jsonPath("$[?(@.id == " + animal3Id + ")].alertasAnimal.length()").value(2))
                                .andExpect(jsonPath("$[?(@.id == " + animal3Id + ")].alertasAnimal[0].severidad")
                                                .value("ALTA"))
                                .andExpect(jsonPath("$[?(@.id == " + animal3Id + ")].alertasAnimal[0].tipo")
                                                .value("SALUD"))
                                .andExpect(jsonPath("$[?(@.id == " + animal3Id + ")].alertasAnimal[1].severidad")
                                                .value("BAJA"))
                                .andExpect(jsonPath("$[?(@.id == " + animal3Id + ")].alertasAnimal[1].tipo")
                                                .value("CELO"));
        }

        @Test
        @DisplayName("GET /api/v1/animales/mapa - Una alerta de aislamiento pendiente aparece en cada animal que lista, con sus animales")
        @SuppressWarnings("null")
        void getPosicionesMapa_aislamiento_enCadaAnimalListado() throws Exception {
                Animal principal = animalRepository.findById(
                                crearAnimal("Principal", establecimientoId, rodeoLoteId)).orElseThrow();
                Animal volvio = animalRepository.findById(
                                crearAnimal("Volvio", establecimientoId, rodeoLoteId)).orElseThrow();
                Long noListadoId = crearAnimal("No Listado", establecimientoId, rodeoLoteId);

                Alerta alerta = new Alerta();
                alerta.setAnimal(principal);
                alerta.setDisparador(DisparadorAlerta.AISLAMIENTO_SOCIAL);
                alerta.setTipo("AISLAMIENTO_SOCIAL");
                alerta.setEstado(EstadoAlerta.PENDIENTE);
                alerta.setSeveridad(SeveridadAlerta.ALTA);
                alerta.setTsGeneracion(LocalDateTime.now());
                alerta.setValorUmbral(150.0);
                alerta.setValorDetectado(400.0);
                alerta = alertaRepository.save(alerta);
                alertaAnimalAisladoRepository.save(AlertaAnimalAislado.builder()
                                .alerta(alerta).animal(principal)
                                .segundosFuera(1800L).distanciaGrupoM(400.0)
                                .tsInicio(LocalDateTime.now().minusMinutes(30))
                                .build());
                alertaAnimalAisladoRepository.save(AlertaAnimalAislado.builder()
                                .alerta(alerta).animal(volvio)
                                .segundosFuera(900L).distanciaGrupoM(200.0)
                                .tsInicio(LocalDateTime.now().minusMinutes(40))
                                .tsRegreso(LocalDateTime.now().minusMinutes(10))
                                .build());

                String json = mockMvc.perform(get("/api/v1/animales/mapa")
                                .param("establecimientoId", establecimientoId.toString())
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$[?(@.id == " + principal.getId() + ")].alertasAnimal.length()")
                                                .value(1))
                                .andExpect(jsonPath("$[?(@.id == " + volvio.getId() + ")].alertasAnimal.length()")
                                                .value(1))
                                .andExpect(jsonPath("$[?(@.id == " + volvio.getId() + ")].alertasAnimal[0].id")
                                                .value(alerta.getId().intValue()))
                                .andExpect(jsonPath("$[?(@.id == " + volvio.getId()
                                                + ")].alertasAnimal[0].animalesAislados.length()").value(2))
                                .andExpect(jsonPath("$[?(@.id == " + noListadoId + ")].alertasAnimal.length()")
                                                .value(0))
                                .andReturn().getResponse().getContentAsString();
                List<Object> regreso = JsonPath.read(json, "$[?(@.id == " + volvio.getId()
                                + ")].alertasAnimal[0].animalesAislados[?(@.animalId == " + volvio.getId()
                                + ")].tsRegreso");
                assertThat(regreso).singleElement().isNotNull();

                // Confirmada deja de estar activa: no aparece en ningún pin
                alerta.setEstado(EstadoAlerta.CONFIRMADA);
                alertaRepository.save(alerta);
                mockMvc.perform(get("/api/v1/animales/mapa")
                                .param("establecimientoId", establecimientoId.toString())
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$[?(@.id == " + principal.getId() + ")].alertasAnimal.length()")
                                                .value(0))
                                .andExpect(jsonPath("$[?(@.id == " + volvio.getId() + ")].alertasAnimal.length()")
                                                .value(0));
        }

        // =========================================================================
        // GET /api/v1/animales/{id}/metricas
        // =========================================================================

        @Test
        @DisplayName("GET /api/v1/animales/{id}/metricas - Historial completo (7 días con datos)")
        @SuppressWarnings("null")
        void getMetricasAnimal_historialCompleto() throws Exception {
                Long animalId = crearAnimal("Vaca Metricas Completa", establecimientoId, rodeoLoteId);
                Animal animal = animalRepository.findById(animalId).orElseThrow();

                Caravana caravana = new Caravana();
                caravana.setCodigo("CAR-MET-001");
                caravana.setFechaAsignacion(LocalDate.now().minusDays(10));
                caravana.setFechaAlta(LocalDate.now().minusDays(10));
                caravana.setDevEui("DEV-MET-001");
                caravanaRepository.save(caravana);

                animal.setCaravana(caravana);
                animalRepository.save(animal);

                LocalDate hoy = LocalDate.now();
                for (int i = 0; i < 7; i++) {
                        Telemetria t = new Telemetria();
                        t.setCaravana(caravana);
                        t.setFechaHora(hoy.minusDays(i).atTime(12, 0));
                        t.setLatitud(-34.0 + i);
                        t.setLongitud(-58.0 - i);
                        t.setMoveState(100 + i * 10);
                        telemetriaRepository.save(t);
                }

                mockMvc.perform(get("/api/v1/animales/" + animalId + "/metricas")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.length()").value(7))
                                .andExpect(jsonPath("$[0].sinDatos").value(false))
                                .andExpect(jsonPath("$[6].sinDatos").value(false));
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id}/metricas - Días sin datos")
        @SuppressWarnings("null")
        void getMetricasAnimal_diasSinDatos() throws Exception {
                Long animalId = crearAnimal("Vaca Metricas Incompleta", establecimientoId, rodeoLoteId);
                Animal animal = animalRepository.findById(animalId).orElseThrow();

                Caravana caravana = new Caravana();
                caravana.setCodigo("CAR-MET-002");
                caravana.setFechaAsignacion(LocalDate.now().minusDays(10));
                caravana.setFechaAlta(LocalDate.now().minusDays(10));
                caravana.setDevEui("DEV-MET-002");
                caravanaRepository.save(caravana);

                animal.setCaravana(caravana);
                animalRepository.save(animal);

                // Agregamos telemetría solo hace 1 día y hace 2 días (el resto sin datos)
                LocalDate hoy = LocalDate.now();
                for (int i = 1; i <= 2; i++) {
                        Telemetria t = new Telemetria();
                        t.setCaravana(caravana);
                        t.setFechaHora(hoy.minusDays(i).atTime(12, 0));
                        t.setLatitud(-34.0);
                        t.setLongitud(-58.0);
                        t.setMoveState(50);
                        telemetriaRepository.save(t);
                }

                mockMvc.perform(get("/api/v1/animales/" + animalId + "/metricas")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.length()").value(7))
                                // El último elemento de la lista (hoy) no debería tener datos
                                .andExpect(jsonPath("$[6].sinDatos").value(true))
                                // Hace 1 día debería tener datos
                                .andExpect(jsonPath("$[5].sinDatos").value(false));
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id}/metricas - Solo cuenta la telemetría desde la asignación de la caravana")
        @SuppressWarnings("null")
        void getMetricasAnimal_soloDesdeLaAsignacion() throws Exception {
                // La caravana tiene datos de los 7 días, pero se le asignó a este animal hace 2: lo anterior es de
                // otro animal.
                Animal animal = animalConCaravana("Vaca Caravana Reasignada", LocalDate.now().minusYears(2),
                                LocalDate.now().minusDays(2), "DEV-MET-ASIG");
                LocalDate hoy = LocalDate.now();
                for (int i = 0; i < 7; i++) {
                        telemetriaEn(animal, hoy.minusDays(i).atTime(12, 0));
                }

                mockMvc.perform(get("/api/v1/animales/" + animal.getId() + "/metricas")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.length()").value(7))
                                .andExpect(jsonPath("$[0].sinDatos").value(true))
                                .andExpect(jsonPath("$[3].sinDatos").value(true))
                                .andExpect(jsonPath("$[4].sinDatos").value(false))
                                .andExpect(jsonPath("$[6].sinDatos").value(false));
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id}/metricas - Aislamiento por establecimiento")
        @SuppressWarnings("null")
        void getMetricasAnimal_aislamientoEstablecimiento() throws Exception {
                // Crear un productor ajeno
                Usuario otroProductor = new Usuario();
                otroProductor.setEmail("otrop@vigia.dev");
                otroProductor.setPasswordHash(passwordEncoder.encode("otro123"));
                otroProductor.setNombre("Otro Productor");
                otroProductor.setRol(Rol.PRODUCTOR);
                otroProductor.setActivo(true);
                otroProductor = usuarioRepository.save(otroProductor);

                Establecimiento otroEst = new Establecimiento();
                otroEst.setNombre("Otro Campo Metricas");
                otroEst.setLatitud(-35.0);
                otroEst.setLongitud(-59.0);
                otroEst.setActivo(true);
                otroEst.setFechaAlta(LocalDate.now());
                otroEst.setEmpleados(new ArrayList<>());
                otroEst.getEmpleados().add(new Empleado(otroEst, otroProductor));
                establecimientoRepository.save(otroEst);

                String otroToken = getTokenFor("otrop@vigia.dev", "otro123");

                Long animalId = crearAnimal("Toro Establecimiento Ajeno", establecimientoId, rodeoLoteId);

                // Intento acceder a métricas de animalId (que es del establecimientoId) usando
                // el otroToken (que pertenece a otroEst)
                mockMvc.perform(get("/api/v1/animales/" + animalId + "/metricas")
                                .header("Authorization", "Bearer " + otroToken))
                                .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id}/metricas - El campero puede consultarlas")
        @SuppressWarnings("null")
        void getMetricasAnimal_campero() throws Exception {
                Long animalId = crearAnimal("Vaca Metricas Campero", establecimientoId, rodeoLoteId);

                // Son de solo lectura y la pestaña Actividad se las pide a todos los roles del establecimiento.
                mockMvc.perform(get("/api/v1/animales/" + animalId + "/metricas")
                                .header("Authorization", "Bearer " + camperoToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.length()").value(7));
        }

        @Test
        @DisplayName("POST /api/v1/animales/{id}/intervenciones - Veterinario registra intervención sin alerta → 201")
        @SuppressWarnings("null")
        void registrarIntervencion_veterinario_returns201() throws Exception {
                Long animalId = crearAnimal("Vaca Intervencion", establecimientoId, rodeoLoteId);
                String fechaHora = LocalDateTime.now().minusDays(1).withSecond(0).withNano(0).toString();
                long estadosSaludAntes = estadoSaludRepository.count();
                long estadosReproAntes = estadoReproductivoRepository.count();

                mockMvc.perform(post("/api/v1/animales/" + animalId + "/intervenciones")
                                .header("Authorization", "Bearer " + veterinarioToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"tipo\":\"TRATAMIENTO\",\"fechaHora\":\"" + fechaHora
                                                + "\",\"descripcion\":\"  Pediluvio con sulfato de cobre 5 %  \"}"))
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.id").isNumber())
                                .andExpect(jsonPath("$.alertaId").doesNotExist())
                                .andExpect(jsonPath("$.animalId").value(animalId))
                                .andExpect(jsonPath("$.interventor").value("Veterinario"))
                                .andExpect(jsonPath("$.tipo").value("TRATAMIENTO"))
                                .andExpect(jsonPath("$.descripcion").value("Pediluvio con sulfato de cobre 5 %"))
                                .andExpect(jsonPath("$.fechaHora").value(org.hamcrest.Matchers.startsWith(fechaHora)));

                mockMvc.perform(get("/api/v1/animales/" + animalId + "/intervenciones")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.length()").value(1))
                                .andExpect(jsonPath("$[0].descripcion").value("Pediluvio con sulfato de cobre 5 %"));

                assertThat(estadoSaludRepository.count()).isEqualTo(estadosSaludAntes);
                assertThat(estadoReproductivoRepository.count()).isEqualTo(estadosReproAntes);
        }

        @Test
        @DisplayName("POST /api/v1/animales/{id}/intervenciones - Sin fechaHora usa la hora actual")
        @SuppressWarnings("null")
        void registrarIntervencion_sinFechaHora_usaAhora() throws Exception {
                Long animalId = crearAnimal("Vaca Intervencion Sin Fecha", establecimientoId, rodeoLoteId);

                mockMvc.perform(post("/api/v1/animales/" + animalId + "/intervenciones")
                                .header("Authorization", "Bearer " + veterinarioToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"tipo\":\"VACUNACION\",\"descripcion\":\"Antiaftosa 2 ml SC\"}"))
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.fechaHora").value(org.hamcrest.Matchers.startsWith(
                                                LocalDate.now().toString())));
        }

        private static final String INTERVENCION_OK = "{\"tipo\":\"TRATAMIENTO\",\"descripcion\":\"Ivermectina 1 %\"}";

        @SuppressWarnings("null")
        private org.springframework.test.web.servlet.ResultActions postIntervencion(String token, Long animalId,
                        String body) throws Exception {
                return mockMvc.perform(post("/api/v1/animales/" + animalId + "/intervenciones")
                                .header("Authorization", "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body));
        }

        @Test
        @DisplayName("POST /api/v1/animales/{id}/intervenciones - PRODUCTOR → 403")
        void registrarIntervencion_productor_returns403() throws Exception {
                Long animalId = crearAnimal("Vaca Intv Productor", establecimientoId, rodeoLoteId);
                postIntervencion(productorToken, animalId, INTERVENCION_OK).andExpect(status().isForbidden());
                assertThat(intervencionRepository.count()).isZero();
        }

        @Test
        @DisplayName("POST /api/v1/animales/{id}/intervenciones - CAMPERO → 403")
        void registrarIntervencion_campero_returns403() throws Exception {
                Long animalId = crearAnimal("Vaca Intv Campero", establecimientoId, rodeoLoteId);
                postIntervencion(camperoToken, animalId, INTERVENCION_OK).andExpect(status().isForbidden());
                assertThat(intervencionRepository.count()).isZero();
        }

        @Test
        @DisplayName("POST /api/v1/animales/{id}/intervenciones - ADMINISTRADOR → 403")
        void registrarIntervencion_administrador_returns403() throws Exception {
                Long animalId = crearAnimal("Vaca Intv Admin", establecimientoId, rodeoLoteId);
                postIntervencion(adminToken, animalId, INTERVENCION_OK).andExpect(status().isForbidden());
                assertThat(intervencionRepository.count()).isZero();
        }

        @Test
        @DisplayName("POST /api/v1/animales/{id}/intervenciones - Veterinario de otro establecimiento → 403")
        @SuppressWarnings("null")
        void registrarIntervencion_veterinarioAjeno_returns403() throws Exception {
                Usuario otroVet = new Usuario();
                otroVet.setEmail("otrovet@vigia.dev");
                otroVet.setPasswordHash(passwordEncoder.encode("otro123"));
                otroVet.setNombre("Otro Vet");
                otroVet.setRol(Rol.VETERINARIO);
                otroVet.setActivo(true);
                otroVet = usuarioRepository.save(otroVet);

                Establecimiento otroEst = new Establecimiento();
                otroEst.setNombre("Otro Campo Intv");
                otroEst.setLatitud(-35.0);
                otroEst.setLongitud(-59.0);
                otroEst.setActivo(true);
                otroEst.setFechaAlta(LocalDate.now());
                otroEst.setEmpleados(new ArrayList<>());
                otroEst.getEmpleados().add(new Empleado(otroEst, otroVet));
                establecimientoRepository.save(otroEst);

                Long animalId = crearAnimal("Vaca Intv Ajena", establecimientoId, rodeoLoteId);
                postIntervencion(getTokenFor("otrovet@vigia.dev", "otro123"), animalId, INTERVENCION_OK)
                                .andExpect(status().isForbidden());
                assertThat(intervencionRepository.count()).isZero();
        }

        @Test
        @DisplayName("POST /api/v1/animales/{id}/intervenciones - Animal inexistente → 404")
        void registrarIntervencion_animalInexistente_returns404() throws Exception {
                postIntervencion(veterinarioToken, 999999L, INTERVENCION_OK).andExpect(status().isNotFound());
                assertThat(intervencionRepository.count()).isZero();
        }

        @Test
        @DisplayName("POST /api/v1/animales/{id}/intervenciones - Animal INACTIVO → 400")
        @SuppressWarnings("null")
        void registrarIntervencion_animalInactivo_returns400() throws Exception {
                Long animalId = crearAnimal("Vaca Intv Inactiva", establecimientoId, rodeoLoteId);
                Animal animal = animalRepository.findById(animalId).orElseThrow();
                animal.setEstadoActual(EstadoAnimal.INACTIVO);
                animalRepository.save(animal);

                postIntervencion(veterinarioToken, animalId, INTERVENCION_OK).andExpect(status().isBadRequest());
                assertThat(intervencionRepository.count()).isZero();
        }

        @Test
        @DisplayName("POST /api/v1/animales/{id}/intervenciones - Sin tipo → 400")
        void registrarIntervencion_sinTipo_returns400() throws Exception {
                Long animalId = crearAnimal("Vaca Intv Sin Tipo", establecimientoId, rodeoLoteId);
                postIntervencion(veterinarioToken, animalId, "{\"descripcion\":\"Algo\"}")
                                .andExpect(status().isBadRequest());
                assertThat(intervencionRepository.count()).isZero();
        }

        @Test
        @DisplayName("POST /api/v1/animales/{id}/intervenciones - INSEMINACION → 400")
        void registrarIntervencion_inseminacion_returns400() throws Exception {
                Long animalId = crearAnimal("Vaca Intv Inseminacion", establecimientoId, rodeoLoteId);
                postIntervencion(veterinarioToken, animalId, "{\"tipo\":\"INSEMINACION\",\"descripcion\":\"IA\"}")
                                .andExpect(status().isBadRequest());
                assertThat(intervencionRepository.count()).isZero();
        }

        @Test
        @DisplayName("POST /api/v1/animales/{id}/intervenciones - Descripción vacía → 400")
        void registrarIntervencion_descripcionVacia_returns400() throws Exception {
                Long animalId = crearAnimal("Vaca Intv Desc Vacia", establecimientoId, rodeoLoteId);
                postIntervencion(veterinarioToken, animalId, "{\"tipo\":\"OTRO\",\"descripcion\":\"   \"}")
                                .andExpect(status().isBadRequest());
                assertThat(intervencionRepository.count()).isZero();
        }

        @Test
        @DisplayName("POST /api/v1/animales/{id}/intervenciones - Sin descripción → 400")
        void registrarIntervencion_sinDescripcion_returns400() throws Exception {
                Long animalId = crearAnimal("Vaca Intv Sin Desc", establecimientoId, rodeoLoteId);
                postIntervencion(veterinarioToken, animalId, "{\"tipo\":\"OTRO\"}").andExpect(status().isBadRequest());
                assertThat(intervencionRepository.count()).isZero();
        }

        @Test
        @DisplayName("POST /api/v1/animales/{id}/intervenciones - Descripción de más de 1000 caracteres → 400")
        void registrarIntervencion_descripcionMuyLarga_returns400() throws Exception {
                Long animalId = crearAnimal("Vaca Intv Desc Larga", establecimientoId, rodeoLoteId);
                postIntervencion(veterinarioToken, animalId,
                                "{\"tipo\":\"OTRO\",\"descripcion\":\"" + "a".repeat(1001) + "\"}")
                                .andExpect(status().isBadRequest());
                assertThat(intervencionRepository.count()).isZero();
        }

        @Test
        @DisplayName("POST /api/v1/animales/{id}/intervenciones - fechaHora futura → 400")
        void registrarIntervencion_fechaFutura_returns400() throws Exception {
                Long animalId = crearAnimal("Vaca Intv Futura", establecimientoId, rodeoLoteId);
                String manana = LocalDateTime.now().plusDays(1).withSecond(0).withNano(0).toString();
                postIntervencion(veterinarioToken, animalId,
                                "{\"tipo\":\"OTRO\",\"fechaHora\":\"" + manana + "\",\"descripcion\":\"Futuro\"}")
                                .andExpect(status().isBadRequest());
                assertThat(intervencionRepository.count()).isZero();
        }

        @Test
        @DisplayName("POST /api/v1/animales/{id}/estado-salud - Éxito (Productor)")
        @SuppressWarnings("null")
        void registrarEstadoSalud_exito() throws Exception {
                Long animalId = crearAnimal("Vaca Enferma", establecimientoId, rodeoLoteId);

                dev.vigia.backend.dto.EstadoSaludRequest request = new dev.vigia.backend.dto.EstadoSaludRequest();
                request.setEstado(dev.vigia.backend.model.TipoEstadoSalud.ENFERMO);
                request.setDiagnosticoNotas("Presenta fiebre");
                request.setTratamientoIndicado("Antibioticos 500mg");

                mockMvc.perform(post("/api/v1/animales/" + animalId + "/estado-salud")
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.estado").value("ENFERMO"))
                                .andExpect(jsonPath("$.diagnosticoNotas").value("Presenta fiebre"))
                                .andExpect(jsonPath("$.origen").value("MANUAL"));
        }

        @Test
        @DisplayName("POST /api/v1/animales/{id}/estado-salud - Rechazo por rol incorrecto (Campero)")
        @SuppressWarnings("null")
        void registrarEstadoSalud_rechazoPorRolIncorrecto() throws Exception {
                Long animalId = crearAnimal("Vaca Rol Incorrecto 2", establecimientoId, rodeoLoteId);

                dev.vigia.backend.dto.EstadoSaludRequest request = new dev.vigia.backend.dto.EstadoSaludRequest();
                request.setEstado(dev.vigia.backend.model.TipoEstadoSalud.SANO);

                mockMvc.perform(post("/api/v1/animales/" + animalId + "/estado-salud")
                                .header("Authorization", "Bearer " + camperoToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("POST /api/v1/animales/{id}/estado-salud - Aislamiento por establecimiento")
        @SuppressWarnings("null")
        void registrarEstadoSalud_aislamientoEstablecimiento() throws Exception {
                // Crear un productor ajeno
                Usuario otroProductor = new Usuario();
                otroProductor.setEmail("otropsalud@vigia.dev");
                otroProductor.setPasswordHash(passwordEncoder.encode("otro123"));
                otroProductor.setNombre("Otro Productor Salud");
                otroProductor.setRol(Rol.PRODUCTOR);
                otroProductor.setActivo(true);
                otroProductor = usuarioRepository.save(otroProductor);

                Establecimiento otroEst = new Establecimiento();
                otroEst.setNombre("Otro Campo Salud");
                otroEst.setLatitud(-35.0);
                otroEst.setLongitud(-59.0);
                otroEst.setActivo(true);
                otroEst.setFechaAlta(LocalDate.now());
                otroEst.setEmpleados(new ArrayList<>());
                otroEst.getEmpleados().add(new Empleado(otroEst, otroProductor));
                establecimientoRepository.save(otroEst);

                String otroToken = getTokenFor("otropsalud@vigia.dev", "otro123");

                Long animalId = crearAnimal("Vaca Establecimiento Ajeno Salud", establecimientoId, rodeoLoteId);

                dev.vigia.backend.dto.EstadoSaludRequest request = new dev.vigia.backend.dto.EstadoSaludRequest();
                request.setEstado(dev.vigia.backend.model.TipoEstadoSalud.SANO);

                // Intento registrar estado de salud de animalId (del establecimientoId) usando
                // el otroToken (de otroEst)
                mockMvc.perform(post("/api/v1/animales/" + animalId + "/estado-salud")
                                .header("Authorization", "Bearer " + otroToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("POST /api/v1/animales/{id}/estado-salud - Rechazo por estado ausente")
        @SuppressWarnings("null")
        void registrarEstadoSalud_rechazoPorEstadoAusente() throws Exception {
                Long animalId = crearAnimal("Vaca Estado Ausente", establecimientoId, rodeoLoteId);

                dev.vigia.backend.dto.EstadoSaludRequest request = new dev.vigia.backend.dto.EstadoSaludRequest();
                request.setDiagnosticoNotas("Notas sin estado");

                mockMvc.perform(post("/api/v1/animales/" + animalId + "/estado-salud")
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id}/estado-salud - Éxito: devuelve el historial")
        @SuppressWarnings("null")
        void listarEstadosSalud_exito() throws Exception {
                Long animalId = crearAnimal("Vaca Historial Salud", establecimientoId, rodeoLoteId);

                dev.vigia.backend.dto.EstadoSaludRequest request = new dev.vigia.backend.dto.EstadoSaludRequest();
                request.setEstado(dev.vigia.backend.model.TipoEstadoSalud.EN_OBSERVACION);
                request.setDiagnosticoNotas("Decaída");

                mockMvc.perform(post("/api/v1/animales/" + animalId + "/estado-salud")
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isCreated());

                mockMvc.perform(get("/api/v1/animales/" + animalId + "/estado-salud")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.length()").value(1))
                                .andExpect(jsonPath("$[0].estado").value("EN_OBSERVACION"))
                                .andExpect(jsonPath("$[0].diagnosticoNotas").value("Decaída"))
                                .andExpect(jsonPath("$[0].origen").value("MANUAL"));
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id}/estado-salud - Aislamiento por establecimiento")
        @SuppressWarnings("null")
        void listarEstadosSalud_aislamientoEstablecimiento() throws Exception {
                Usuario otroProductor = new Usuario();
                otroProductor.setEmail("otropsaludget@vigia.dev");
                otroProductor.setPasswordHash(passwordEncoder.encode("otro123"));
                otroProductor.setNombre("Otro Productor Salud Get");
                otroProductor.setRol(Rol.PRODUCTOR);
                otroProductor.setActivo(true);
                usuarioRepository.save(otroProductor);

                Establecimiento otroEst = new Establecimiento();
                otroEst.setNombre("Otro Campo Salud Get");
                otroEst.setLatitud(-35.0);
                otroEst.setLongitud(-59.0);
                otroEst.setActivo(true);
                otroEst.setFechaAlta(LocalDate.now());
                otroEst.setEmpleados(new ArrayList<>());
                otroEst.getEmpleados().add(new Empleado(otroEst, otroProductor));
                establecimientoRepository.save(otroEst);

                String otroToken = getTokenFor("otropsaludget@vigia.dev", "otro123");

                Long animalId = crearAnimal("Vaca Ajena Historial Salud", establecimientoId, rodeoLoteId);

                mockMvc.perform(get("/api/v1/animales/" + animalId + "/estado-salud")
                                .header("Authorization", "Bearer " + otroToken))
                                .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id} - Incluye el último estado de salud manual")
        @SuppressWarnings("null")
        void getAnimalById_incluyeEstadoSalud() throws Exception {
                Long animalId = crearAnimal("Vaca Con Salud", establecimientoId, rodeoLoteId);

                dev.vigia.backend.dto.EstadoSaludRequest request = new dev.vigia.backend.dto.EstadoSaludRequest();
                request.setEstado(dev.vigia.backend.model.TipoEstadoSalud.ENFERMO);

                mockMvc.perform(post("/api/v1/animales/" + animalId + "/estado-salud")
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isCreated());

                // Forzar recarga desde la BD (el test corre en una única transacción)
                entityManager.flush();
                entityManager.clear();

                mockMvc.perform(get("/api/v1/animales/" + animalId)
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.estadoSalud").value("ENFERMO"));
        }

        // =========================================================================
        // GET /api/v1/animales/{id}/indicadores-salud
        // =========================================================================

        @SuppressWarnings("null")
        private void asignarCaravanaConMoveState(Long animalId, int moveState) {
                asignarCaravanaConMoveState(animalId, moveState, LocalDateTime.now());
        }

        @SuppressWarnings("null")
        private void asignarCaravanaConMoveState(Long animalId, int moveState, LocalDateTime fechaHoraTelemetria) {
                Animal animal = animalRepository.findById(animalId).orElseThrow();

                Caravana caravana = new Caravana();
                caravana.setCodigo("CAR-IND-" + UUID.randomUUID());
                caravana.setFechaAsignacion(LocalDate.now().minusDays(5));
                caravana.setFechaAlta(LocalDate.now().minusDays(5));
                caravana.setDevEui("DEV-IND-" + UUID.randomUUID());
                caravanaRepository.save(caravana);

                animal.setCaravana(caravana);
                animalRepository.save(animal);

                Telemetria telemetria = new Telemetria();
                telemetria.setCaravana(caravana);
                telemetria.setFechaHora(fechaHoraTelemetria);
                telemetria.setMoveState(moveState);
                telemetriaRepository.save(telemetria);

                PerfilReferencia perfil = new PerfilReferencia();
                perfil.setAnimal(animal);
                perfil.setPerfilJson("{\"mean_moveState_mean\": 100.0, \"mean_moveState_std\": 10.0}");
                perfil.setFechaCalculo(LocalDateTime.now());
                perfilReferenciaRepository.save(perfil);

                entityManager.flush();
                entityManager.clear();
        }

        @SuppressWarnings("null")
        private void asignarEstadoReproductivo(Long animalId, TipoReproductivo tipo) {
                Animal animal = animalRepository.findById(animalId).orElseThrow();
                EstadoReproductivo estado = new EstadoReproductivo();
                estado.setAnimal(animal);
                estado.setEstado(tipo);
                estado.setOrigen(dev.vigia.backend.model.OrigenEstado.MANUAL);
                estado.setFechaRegistro(LocalDateTime.now());
                estadoReproductivoRepository.save(estado);

                entityManager.flush();
                entityManager.clear();
        }

        @SuppressWarnings("null")
        private void asignarEstadoSalud(Long animalId, TipoEstadoSalud tipo) {
                Animal animal = animalRepository.findById(animalId).orElseThrow();
                EstadoSalud estado = new EstadoSalud();
                estado.setAnimal(animal);
                estado.setEstado(tipo);
                estado.setOrigen(dev.vigia.backend.model.OrigenEstado.MANUAL);
                estado.setFechaRegistro(LocalDateTime.now());
                estadoSaludRepository.save(estado);

                entityManager.flush();
                entityManager.clear();
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id}/indicadores-salud - Devuelve movimiento, estado reproductivo y estado de salud en verde")
        @SuppressWarnings("null")
        void getIndicadoresSalud_verde() throws Exception {
                Long animalId = crearAnimal("Vaca Indicadores Verde", establecimientoId, rodeoLoteId);

                asignarCaravanaConMoveState(animalId, 100); // igual a la media -> VERDE
                asignarEstadoReproductivo(animalId, TipoReproductivo.GESTANTE);
                asignarEstadoSalud(animalId, TipoEstadoSalud.SANO);

                mockMvc.perform(get("/api/v1/animales/" + animalId + "/indicadores-salud")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.animalId").value(animalId))
                                .andExpect(jsonPath("$.indicadores.length()").value(3))
                                .andExpect(jsonPath("$.indicadores[?(@.nombre == 'Estado de movimiento')].estado")
                                                .value("VERDE"))
                                .andExpect(jsonPath("$.indicadores[?(@.nombre == 'Estado de movimiento')].descripcion")
                                                .value(org.hamcrest.Matchers
                                                                .not(org.hamcrest.Matchers.emptyOrNullString())))
                                .andExpect(jsonPath("$.indicadores[?(@.nombre == 'Estado reproductivo')].estado")
                                                .value("VERDE"))
                                .andExpect(jsonPath("$.indicadores[?(@.nombre == 'Estado reproductivo')].descripcion")
                                                .value(org.hamcrest.Matchers
                                                                .not(org.hamcrest.Matchers.emptyOrNullString())))
                                .andExpect(jsonPath("$.indicadores[?(@.nombre == 'Estado de salud')].estado")
                                                .value("VERDE"))
                                .andExpect(jsonPath("$.indicadores[?(@.nombre == 'Estado de salud')].descripcion")
                                                .value(org.hamcrest.Matchers
                                                                .not(org.hamcrest.Matchers.emptyOrNullString())));
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id}/indicadores-salud - Movimiento en amarillo y rojo según desvío respecto al perfil")
        @SuppressWarnings("null")
        void getIndicadoresSalud_movimientoAmarilloYRojo() throws Exception {
                Long animalAmarilloId = crearAnimal("Vaca Indicadores Amarillo", establecimientoId, rodeoLoteId);
                asignarCaravanaConMoveState(animalAmarilloId, 115); // 1.5 std por encima de la media -> AMARILLO

                Long animalRojoId = crearAnimal("Vaca Indicadores Rojo", establecimientoId, rodeoLoteId);
                asignarCaravanaConMoveState(animalRojoId, 200); // muy por encima de la media -> ROJO

                mockMvc.perform(get("/api/v1/animales/" + animalAmarilloId + "/indicadores-salud")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.indicadores[?(@.nombre == 'Estado de movimiento')].estado")
                                                .value("AMARILLO"));

                mockMvc.perform(get("/api/v1/animales/" + animalRojoId + "/indicadores-salud")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.indicadores[?(@.nombre == 'Estado de movimiento')].estado")
                                                .value("ROJO"));
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id}/indicadores-salud - Estado reproductivo en amarillo (posible celo) y rojo (anestro)")
        @SuppressWarnings("null")
        void getIndicadoresSalud_reproductivoAmarilloYRojo() throws Exception {
                Long animalAmarilloId = crearAnimal("Vaca Reproductivo Amarillo", establecimientoId, rodeoLoteId);
                asignarEstadoReproductivo(animalAmarilloId, TipoReproductivo.POSIBLE_CELO);

                Long animalRojoId = crearAnimal("Vaca Reproductivo Rojo", establecimientoId, rodeoLoteId);
                asignarEstadoReproductivo(animalRojoId, TipoReproductivo.ANESTRO);

                mockMvc.perform(get("/api/v1/animales/" + animalAmarilloId + "/indicadores-salud")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.indicadores[?(@.nombre == 'Estado reproductivo')].estado")
                                                .value("AMARILLO"));

                mockMvc.perform(get("/api/v1/animales/" + animalRojoId + "/indicadores-salud")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.indicadores[?(@.nombre == 'Estado reproductivo')].estado")
                                                .value("ROJO"));
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id}/indicadores-salud - Animal sin caravana, estado reproductivo ni estado de salud devuelve SIN DATOS (no 500)")
        @SuppressWarnings("null")
        void getIndicadoresSalud_sinDatos() throws Exception {
                Long animalId = crearAnimal("Vaca Sin Caravana", establecimientoId, rodeoLoteId);

                mockMvc.perform(get("/api/v1/animales/" + animalId + "/indicadores-salud")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.caravana").value(org.hamcrest.Matchers.nullValue()))
                                .andExpect(jsonPath("$.indicadores[?(@.nombre == 'Estado de movimiento')].estado")
                                                .value("SIN DATOS"))
                                .andExpect(jsonPath("$.indicadores[?(@.nombre == 'Estado reproductivo')].estado")
                                                .value("SIN DATOS"))
                                .andExpect(jsonPath("$.indicadores[?(@.nombre == 'Estado de salud')].estado")
                                                .value("SIN DATOS"));
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id}/indicadores-salud - Estado de salud en amarillo (en observación) y rojo (enfermo)")
        @SuppressWarnings("null")
        void getIndicadoresSalud_estadoSaludAmarilloYRojo() throws Exception {
                Long animalAmarilloId = crearAnimal("Vaca Salud Amarillo", establecimientoId, rodeoLoteId);
                asignarEstadoSalud(animalAmarilloId, TipoEstadoSalud.EN_OBSERVACION);

                Long animalRojoId = crearAnimal("Vaca Salud Rojo", establecimientoId, rodeoLoteId);
                asignarEstadoSalud(animalRojoId, TipoEstadoSalud.ENFERMO);

                mockMvc.perform(get("/api/v1/animales/" + animalAmarilloId + "/indicadores-salud")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.indicadores[?(@.nombre == 'Estado de salud')].estado")
                                                .value("AMARILLO"));

                mockMvc.perform(get("/api/v1/animales/" + animalRojoId + "/indicadores-salud")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.indicadores[?(@.nombre == 'Estado de salud')].estado")
                                                .value("ROJO"));
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id}/indicadores-salud - Caravana con telemetría pero sin perfil de referencia devuelve SIN DATOS")
        @SuppressWarnings("null")
        void getIndicadoresSalud_sinPerfilReferencia() throws Exception {
                Long animalId = crearAnimal("Vaca Sin Perfil", establecimientoId, rodeoLoteId);
                Animal animal = animalRepository.findById(animalId).orElseThrow();

                Caravana caravana = new Caravana();
                caravana.setCodigo("CAR-SIN-PERFIL");
                caravana.setFechaAsignacion(LocalDate.now());
                caravana.setFechaAlta(LocalDate.now());
                caravana.setDevEui("DEV-SIN-PERFIL");
                caravanaRepository.save(caravana);
                animal.setCaravana(caravana);
                animalRepository.save(animal);

                Telemetria telemetria = new Telemetria();
                telemetria.setCaravana(caravana);
                telemetria.setFechaHora(LocalDateTime.now());
                telemetria.setMoveState(100);
                telemetriaRepository.save(telemetria);

                mockMvc.perform(get("/api/v1/animales/" + animalId + "/indicadores-salud")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.indicadores[?(@.nombre == 'Estado de movimiento')].estado")
                                                .value("SIN DATOS"));
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id}/indicadores-salud - Telemetría a menos de 6hs conserva el color calculado (caso límite)")
        @SuppressWarnings("null")
        void getIndicadoresSalud_telemetriaJustoDentroDeLas6Horas_mantieneColor() throws Exception {
                Long animalId = crearAnimal("Vaca Telemetria Reciente", establecimientoId, rodeoLoteId);
                // 5h59m de antigüedad: todavía dentro de la ventana de 6hs -> se calcula el
                // color normalmente.
                asignarCaravanaConMoveState(animalId, 100, LocalDateTime.now().minusHours(6).plusMinutes(1));

                mockMvc.perform(get("/api/v1/animales/" + animalId + "/indicadores-salud")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.indicadores[?(@.nombre == 'Estado de movimiento')].estado")
                                                .value("VERDE"));
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id}/indicadores-salud - Telemetría a más de 6hs pasa a SIN DATOS y no conserva el color previo (caso límite)")
        @SuppressWarnings("null")
        void getIndicadoresSalud_telemetriaSuperaLas6Horas_pasaASinDatos() throws Exception {
                Long animalId = crearAnimal("Vaca Telemetria Vieja", establecimientoId, rodeoLoteId);
                // 6h01m de antigüedad: supera la ventana de 6hs -> SIN DATOS, aunque el
                // moveState sea "normal" (VERDE).
                asignarCaravanaConMoveState(animalId, 100, LocalDateTime.now().minusHours(6).minusMinutes(1));

                mockMvc.perform(get("/api/v1/animales/" + animalId + "/indicadores-salud")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.indicadores[?(@.nombre == 'Estado de movimiento')].estado")
                                                .value("SIN DATOS"));
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id}/indicadores-salud - Telemetría vieja no conserva un estado ROJO previo")
        @SuppressWarnings("null")
        void getIndicadoresSalud_telemetriaViejaConValorAnomalo_noConservaRojo() throws Exception {
                Long animalId = crearAnimal("Vaca Telemetria Vieja Rojo", establecimientoId, rodeoLoteId);
                // moveState muy alejado de la media (daría ROJO), pero la telemetría es de hace
                // más de 6hs.
                asignarCaravanaConMoveState(animalId, 500, LocalDateTime.now().minusHours(7));

                mockMvc.perform(get("/api/v1/animales/" + animalId + "/indicadores-salud")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.indicadores[?(@.nombre == 'Estado de movimiento')].estado")
                                                .value("SIN DATOS"))
                                .andExpect(jsonPath("$.indicadores[0].nombre").value("Estado de movimiento"))
                                .andExpect(jsonPath("$.indicadores[0].descripcion",
                                                org.hamcrest.Matchers.containsString("6 horas")));
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id}/indicadores-salud - RBAC: el CAMPERO del establecimiento tiene acceso")
        @SuppressWarnings("null")
        void getIndicadoresSalud_rbacCampero_ok() throws Exception {
                Long animalId = crearAnimal("Vaca RBAC Campero", establecimientoId, rodeoLoteId);

                mockMvc.perform(get("/api/v1/animales/" + animalId + "/indicadores-salud")
                                .header("Authorization", "Bearer " + camperoToken))
                                .andExpect(status().isOk());
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id}/indicadores-salud - Veterinario y Administrador tienen acceso")
        @SuppressWarnings("null")
        void getIndicadoresSalud_veterinarioYAdmin_ok() throws Exception {
                Long animalId = crearAnimal("Vaca RBAC Vet Admin", establecimientoId, rodeoLoteId);

                mockMvc.perform(get("/api/v1/animales/" + animalId + "/indicadores-salud")
                                .header("Authorization", "Bearer " + veterinarioToken))
                                .andExpect(status().isOk());

                mockMvc.perform(get("/api/v1/animales/" + animalId + "/indicadores-salud")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk());
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id}/indicadores-salud - Aislamiento por establecimiento (403 para empleado ajeno)")
        @SuppressWarnings("null")
        void getIndicadoresSalud_aislamientoEstablecimiento() throws Exception {
                Usuario otroProductor = new Usuario();
                otroProductor.setEmail("otroprod.indicadores@vigia.dev");
                otroProductor.setPasswordHash(passwordEncoder.encode("otro123"));
                otroProductor.setNombre("Otro Productor Indicadores");
                otroProductor.setRol(Rol.PRODUCTOR);
                otroProductor.setActivo(true);
                usuarioRepository.save(otroProductor);

                Establecimiento otroEst = new Establecimiento();
                otroEst.setNombre("Otro Campo Indicadores");
                otroEst.setLatitud(-35.0);
                otroEst.setLongitud(-59.0);
                otroEst.setActivo(true);
                otroEst.setFechaAlta(LocalDate.now());
                otroEst.setEmpleados(new ArrayList<>());
                otroEst.getEmpleados().add(new Empleado(otroEst, otroProductor));
                establecimientoRepository.save(otroEst);

                String otroToken = getTokenFor("otroprod.indicadores@vigia.dev", "otro123");

                Long animalId = crearAnimal("Vaca Ajena Indicadores", establecimientoId, rodeoLoteId);

                mockMvc.perform(get("/api/v1/animales/" + animalId + "/indicadores-salud")
                                .header("Authorization", "Bearer " + otroToken))
                                .andExpect(status().isForbidden());
        }

        @SuppressWarnings("null")
        @Test
        @DisplayName("POST /api/v1/animales/{id}/vincular-caravana - Vinculación exitosa por un productor")
        void vincularCaravana_exitoso() throws Exception {
                Establecimiento est = establecimientoRepository.findById(establecimientoId).orElseThrow();

                Caravana caravana = new Caravana();
                caravana.setDevEui("TEST-DEV-EUI-01");
                caravana.setAlias("Sensor Caravana 01");
                caravana.setEstablecimiento(est);
                caravana.setEstadoSensor(EstadoSensor.DISPONIBLE);
                caravana.setActivo(false);
                caravana = caravanaRepository.save(caravana);

                Long animalId = crearAnimal("Vaca Para Sensor", establecimientoId, rodeoLoteId);

                VincularCaravanaRequest request = new VincularCaravanaRequest(caravana.getId());

                mockMvc.perform(post("/api/v1/animales/" + animalId + "/vincular-caravana")
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.caravanaId").value(caravana.getId()))
                                .andExpect(jsonPath("$.caravanaDevEui").value("TEST-DEV-EUI-01"))
                                .andExpect(jsonPath("$.caravanaAlias").value("Sensor Caravana 01"))
                                .andExpect(jsonPath("$.caravanaEstado").value("VINCULADO"));

                Caravana enDb = caravanaRepository.findById(caravana.getId()).orElseThrow();
                assertThat(enDb.getEstadoSensor()).isEqualTo(EstadoSensor.VINCULADO);
                assertThat(enDb.isActivo()).isTrue();
                assertThat(enDb.getFechaAsignacion()).isNotNull();

                Animal animalEnDb = animalRepository.findById(animalId).orElseThrow();
                assertThat(animalEnDb.getCaravana()).isNotNull();
                assertThat(animalEnDb.getCaravana().getId()).isEqualTo(caravana.getId());
        }

        @SuppressWarnings("null")
        @Test
        @DisplayName("POST /api/v1/animales/{id}/vincular-caravana - Cambiar de caravana borra el perfil de salud para recalibrar")
        void vincularCaravana_otraCaravana_borraPerfilDeSalud() throws Exception {
                Caravana anterior = crearCaravanaDisponible("TEST-RECAL-01");
                Caravana nueva = crearCaravanaDisponible("TEST-RECAL-02");
                Long animalId = crearAnimal("Vaca Recalibra", establecimientoId, rodeoLoteId);
                vincular(animalId, anterior.getId());
                guardarPerfil(animalId);

                vincular(animalId, nueva.getId())
                                .andExpect(jsonPath("$.caravanaId").value(nueva.getId()))
                                .andExpect(jsonPath("$.enCalibracion").value(true));

                assertThat(perfilReferenciaRepository.existsByAnimal(animalRepository.findById(animalId).orElseThrow()))
                                .isFalse();
                assertThat(caravanaRepository.findById(anterior.getId()).orElseThrow().getEstadoSensor())
                                .isEqualTo(EstadoSensor.DISPONIBLE);
        }

        @SuppressWarnings("null")
        @Test
        @DisplayName("POST /api/v1/animales/{id}/vincular-caravana - Volver a vincular la misma caravana no reinicia la calibración")
        void vincularCaravana_mismaCaravana_noReiniciaCalibracion() throws Exception {
                Caravana caravana = crearCaravanaDisponible("TEST-RECAL-03");
                Long animalId = crearAnimal("Vaca Misma Caravana", establecimientoId, rodeoLoteId);
                vincular(animalId, caravana.getId());
                caravana = caravanaRepository.findById(caravana.getId()).orElseThrow();
                caravana.setFechaAsignacion(LocalDate.now().minusDays(20));
                caravanaRepository.save(caravana);
                guardarPerfil(animalId);

                vincular(animalId, caravana.getId());

                assertThat(perfilReferenciaRepository.existsByAnimal(animalRepository.findById(animalId).orElseThrow()))
                                .isTrue();
                assertThat(caravanaRepository.findById(caravana.getId()).orElseThrow().getFechaAsignacion())
                                .isEqualTo(LocalDate.now().minusDays(20));
        }

        private org.springframework.test.web.servlet.ResultActions vincular(Long animalId, Long caravanaId)
                        throws Exception {
                return mockMvc.perform(post("/api/v1/animales/" + animalId + "/vincular-caravana")
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new VincularCaravanaRequest(caravanaId))))
                                .andExpect(status().isOk());
        }

        @SuppressWarnings("null")
        private void guardarPerfil(Long animalId) {
                PerfilReferencia perfil = new PerfilReferencia();
                perfil.setAnimal(animalRepository.findById(animalId).orElseThrow());
                perfil.setPerfilJson("{}");
                perfil.setFechaCalculo(LocalDateTime.now());
                perfilReferenciaRepository.save(perfil);
        }

        @SuppressWarnings("null")
        @Test
        @DisplayName("POST /api/v1/animales/{id}/vincular-caravana - Falla con 400 si la caravana ya está vinculada a otro animal")
        void vincularCaravana_yaVinculada_retornaBadRequest() throws Exception {
                Establecimiento est = establecimientoRepository.findById(establecimientoId).orElseThrow();

                Caravana caravana = new Caravana();
                caravana.setDevEui("TEST-DEV-EUI-OCUPADO");
                caravana.setEstablecimiento(est);
                caravana.setEstadoSensor(EstadoSensor.VINCULADO);
                caravana.setActivo(true);
                caravana = caravanaRepository.save(caravana);

                Long animal1Id = crearAnimal("Vaca Dueña", establecimientoId, rodeoLoteId);
                Animal animal1 = animalRepository.findById(animal1Id).orElseThrow();
                animal1.setCaravana(caravana);
                animalRepository.save(animal1);

                Long animal2Id = crearAnimal("Vaca Intruso", establecimientoId, rodeoLoteId);

                VincularCaravanaRequest request = new VincularCaravanaRequest(caravana.getId());

                mockMvc.perform(post("/api/v1/animales/" + animal2Id + "/vincular-caravana")
                                .header("Authorization", "Bearer " + productorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isBadRequest());
        }

        @SuppressWarnings("null")
        @Test
        @DisplayName("POST /api/v1/animales/{id}/vincular-caravana - Falla con 403 para rol VETERINARIO")
        void vincularCaravana_veterinario_retornaForbidden() throws Exception {
                Establecimiento est = establecimientoRepository.findById(establecimientoId).orElseThrow();

                Usuario vet = new Usuario();
                vet.setEmail("vet.sensores@vigia.dev");
                vet.setPasswordHash(passwordEncoder.encode("vet123"));
                vet.setNombre("Veterinario Sensores");
                vet.setRol(Rol.VETERINARIO);
                vet.setActivo(true);
                usuarioRepository.save(vet);
                est.getEmpleados().add(new Empleado(est, vet));
                establecimientoRepository.save(est);

                String vetToken = getTokenFor("vet.sensores@vigia.dev", "vet123");

                Caravana caravana = new Caravana();
                caravana.setDevEui("TEST-DEV-EUI-VET");
                caravana.setEstablecimiento(est);
                caravana.setEstadoSensor(EstadoSensor.DISPONIBLE);
                caravana = caravanaRepository.save(caravana);

                Long animalId = crearAnimal("Vaca Vet Test", establecimientoId, rodeoLoteId);

                VincularCaravanaRequest request = new VincularCaravanaRequest(caravana.getId());

                mockMvc.perform(post("/api/v1/animales/" + animalId + "/vincular-caravana")
                                .header("Authorization", "Bearer " + vetToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isForbidden());
        }

        @SuppressWarnings("null")
        @Test
        @DisplayName("DELETE /api/v1/animales/{id}/desvincular-caravana - Desvinculación exitosa por productor")
        void desvincularCaravana_exitoso() throws Exception {
                Establecimiento est = establecimientoRepository.findById(establecimientoId).orElseThrow();

                Caravana caravana = new Caravana();
                caravana.setDevEui("TEST-DEV-EUI-DESV");
                caravana.setEstablecimiento(est);
                caravana.setEstadoSensor(EstadoSensor.VINCULADO);
                caravana.setActivo(true);
                caravana = caravanaRepository.save(caravana);

                Long animalId = crearAnimal("Vaca Con Sensor Desv", establecimientoId, rodeoLoteId);
                Animal animal = animalRepository.findById(animalId).orElseThrow();
                animal.setCaravana(caravana);
                animalRepository.save(animal);

                mockMvc.perform(delete("/api/v1/animales/" + animalId + "/desvincular-caravana")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.caravanaId").doesNotExist());

                Caravana enDb = caravanaRepository.findById(caravana.getId()).orElseThrow();
                assertThat(enDb.getEstadoSensor()).isEqualTo(EstadoSensor.DISPONIBLE);
                assertThat(enDb.isActivo()).isFalse();

                Animal animalEnDb = animalRepository.findById(animalId).orElseThrow();
                assertThat(animalEnDb.getCaravana()).isNull();
        }

        private Caravana crearCaravanaDisponible(String devEui) {
                Caravana caravana = new Caravana();
                caravana.setDevEui(devEui);
                caravana.setEstablecimiento(establecimientoRepository.findById(establecimientoId).orElseThrow());
                caravana.setEstadoSensor(EstadoSensor.DISPONIBLE);
                caravana.setActivo(false);
                return caravanaRepository.save(caravana);
        }

        @SuppressWarnings("null")
        @Test
        @DisplayName("POST /api/v1/animales/asignar-caravanas - Asigna una caravana distinta a cada animal sin caravana")
        void asignarCaravanasAleatoriamente_asignaATodos() throws Exception {
                Caravana c1 = crearCaravanaDisponible("TEST-AUTO-01");
                Caravana c2 = crearCaravanaDisponible("TEST-AUTO-02");
                Long a1 = crearAnimal("Vaca Auto 1", establecimientoId, rodeoLoteId);
                Long a2 = crearAnimal("Vaca Auto 2", establecimientoId, rodeoLoteId);

                mockMvc.perform(post("/api/v1/animales/asignar-caravanas")
                                .param("establecimientoId", establecimientoId.toString())
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.length()").value(2));

                Animal animal1 = animalRepository.findById(a1).orElseThrow();
                Animal animal2 = animalRepository.findById(a2).orElseThrow();
                assertThat(List.of(animal1.getCaravana().getId(), animal2.getCaravana().getId()))
                                .containsExactlyInAnyOrder(c1.getId(), c2.getId());
                assertThat(caravanaRepository.findById(c1.getId()).orElseThrow().getEstadoSensor())
                                .isEqualTo(EstadoSensor.VINCULADO);
                assertThat(caravanaRepository.findById(c2.getId()).orElseThrow().getEstadoSensor())
                                .isEqualTo(EstadoSensor.VINCULADO);
        }

        @SuppressWarnings("null")
        @Test
        @DisplayName("POST /api/v1/animales/asignar-caravanas - Con menos caravanas que animales, asigna solo las disponibles")
        void asignarCaravanasAleatoriamente_menosCaravanasQueAnimales() throws Exception {
                Caravana caravana = crearCaravanaDisponible("TEST-AUTO-UNICA");
                Long a1 = crearAnimal("Vaca Auto Escasa 1", establecimientoId, rodeoLoteId);
                Long a2 = crearAnimal("Vaca Auto Escasa 2", establecimientoId, rodeoLoteId);

                mockMvc.perform(post("/api/v1/animales/asignar-caravanas")
                                .param("establecimientoId", establecimientoId.toString())
                                .header("Authorization", "Bearer " + camperoToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.length()").value(1))
                                .andExpect(jsonPath("$[0].caravanaId").value(caravana.getId()));

                long conCaravana = List.of(a1, a2).stream()
                                .map(id -> animalRepository.findById(id).orElseThrow())
                                .filter(a -> a.getCaravana() != null)
                                .count();
                assertThat(conCaravana).isEqualTo(1);
        }

        @SuppressWarnings("null")
        @Test
        @DisplayName("POST /api/v1/animales/asignar-caravanas - Con más caravanas que animales, las sobrantes quedan disponibles")
        void asignarCaravanasAleatoriamente_masCaravanasQueAnimales() throws Exception {
                List<Caravana> caravanas = List.of(
                                crearCaravanaDisponible("TEST-AUTO-SOBRA-01"),
                                crearCaravanaDisponible("TEST-AUTO-SOBRA-02"),
                                crearCaravanaDisponible("TEST-AUTO-SOBRA-03"));
                Long animalId = crearAnimal("Vaca Auto Sobra", establecimientoId, rodeoLoteId);

                mockMvc.perform(post("/api/v1/animales/asignar-caravanas")
                                .param("establecimientoId", establecimientoId.toString())
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.length()").value(1))
                                .andExpect(jsonPath("$[0].id").value(animalId));

                Long asignadaId = animalRepository.findById(animalId).orElseThrow().getCaravana().getId();
                assertThat(caravanas).extracting(Caravana::getId).contains(asignadaId);

                List<EstadoSensor> estados = caravanas.stream()
                                .map(c -> caravanaRepository.findById(c.getId()).orElseThrow().getEstadoSensor())
                                .toList();
                assertThat(estados).containsExactlyInAnyOrder(
                                EstadoSensor.VINCULADO, EstadoSensor.DISPONIBLE, EstadoSensor.DISPONIBLE);
        }

        @SuppressWarnings("null")
        @Test
        @DisplayName("POST /api/v1/animales/asignar-caravanas - No toca animales que ya tienen caravana")
        void asignarCaravanasAleatoriamente_respetaVinculados() throws Exception {
                Caravana vinculada = crearCaravanaDisponible("TEST-AUTO-YA-VINC");
                vinculada.setEstadoSensor(EstadoSensor.VINCULADO);
                vinculada.setActivo(true);
                caravanaRepository.save(vinculada);
                Long conSensor = crearAnimal("Vaca Ya Vinculada", establecimientoId, rodeoLoteId);
                Animal animal = animalRepository.findById(conSensor).orElseThrow();
                animal.setCaravana(vinculada);
                animalRepository.save(animal);

                crearCaravanaDisponible("TEST-AUTO-LIBRE");

                mockMvc.perform(post("/api/v1/animales/asignar-caravanas")
                                .param("establecimientoId", establecimientoId.toString())
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.length()").value(0));

                assertThat(animalRepository.findById(conSensor).orElseThrow().getCaravana().getId())
                                .isEqualTo(vinculada.getId());
        }

        @Test
        @DisplayName("POST /api/v1/animales/asignar-caravanas - Falla con 403 para rol VETERINARIO")
        void asignarCaravanasAleatoriamente_veterinario_retornaForbidden() throws Exception {
                mockMvc.perform(post("/api/v1/animales/asignar-caravanas")
                                .param("establecimientoId", establecimientoId.toString())
                                .header("Authorization", "Bearer " + veterinarioToken))
                                .andExpect(status().isForbidden());
        }

        @SuppressWarnings("null")
        @Test
        @DisplayName("POST /api/v1/animales/asignar-caravanas - Con rodeoLoteId, solo asigna a los animales de ese lote")
        void asignarCaravanasAleatoriamente_porLote_soloEseLote() throws Exception {
                RodeoLote cuarentena = new RodeoLote(establecimientoRepository.findById(establecimientoId).orElseThrow());
                cuarentena.setNombre("Lote Cuarentena Test");
                cuarentena = rodeoLoteRepository.save(cuarentena);
                crearCaravanaDisponible("TEST-LOTE-01");
                crearCaravanaDisponible("TEST-LOTE-02");
                Long enLote = crearAnimal("Vaca Lote Cuarentena", establecimientoId, cuarentena.getId());
                Long fueraDelLote = crearAnimal("Vaca Lote Base", establecimientoId, rodeoLoteId);

                mockMvc.perform(post("/api/v1/animales/asignar-caravanas")
                                .param("establecimientoId", establecimientoId.toString())
                                .param("rodeoLoteId", cuarentena.getId().toString())
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.length()").value(1))
                                .andExpect(jsonPath("$[0].id").value(enLote));

                assertThat(animalRepository.findById(enLote).orElseThrow().getCaravana()).isNotNull();
                assertThat(animalRepository.findById(fueraDelLote).orElseThrow().getCaravana()).isNull();
        }

        @Test
        @DisplayName("POST /api/v1/animales/asignar-caravanas - Falla con 404 si el rodeoLoteId no existe")
        void asignarCaravanasAleatoriamente_loteInexistente_retornaNotFound() throws Exception {
                mockMvc.perform(post("/api/v1/animales/asignar-caravanas")
                                .param("establecimientoId", establecimientoId.toString())
                                .param("rodeoLoteId", "999999")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isNotFound());
        }

        @SuppressWarnings("null")
        @Test
        @DisplayName("POST /api/v1/animales/asignar-caravanas - Falla con 403 si el rodeo es de otro establecimiento, sin asignar nada")
        void asignarCaravanasAleatoriamente_loteDeOtroEstablecimiento_retornaForbidden() throws Exception {
                Establecimiento otro = new Establecimiento();
                otro.setNombre("Otro Establecimiento Test");
                otro = establecimientoRepository.save(otro);
                RodeoLote ajeno = new RodeoLote(otro);
                ajeno.setNombre("Lote Ajeno");
                ajeno = rodeoLoteRepository.save(ajeno);
                Caravana caravana = crearCaravanaDisponible("TEST-LOTE-AJENO");
                crearAnimal("Vaca Lote Ajeno", establecimientoId, rodeoLoteId);

                mockMvc.perform(post("/api/v1/animales/asignar-caravanas")
                                .param("establecimientoId", establecimientoId.toString())
                                .param("rodeoLoteId", ajeno.getId().toString())
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isForbidden());

                assertThat(caravanaRepository.findById(caravana.getId()).orElseThrow().getEstadoSensor())
                                .isEqualTo(EstadoSensor.DISPONIBLE);
        }

        // ── Excel de asignaciones de caravanas ───────────────────────────────────

        /** DevEUI (columna G) de cada fila de datos del Excel, en orden. */
        private List<String> devEuisDelExcel(byte[] excel) throws Exception {
                try (org.apache.poi.xssf.usermodel.XSSFWorkbook workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(
                                new java.io.ByteArrayInputStream(excel))) {
                        org.apache.poi.ss.usermodel.Sheet sheet = workbook.getSheetAt(0);
                        assertThat(sheet.getRow(3).getCell(6).getStringCellValue()).isEqualTo("DevEUI");
                        List<String> devEuis = new ArrayList<>();
                        for (int i = 4; i <= sheet.getLastRowNum(); i++) {
                                devEuis.add(sheet.getRow(i).getCell(6).getStringCellValue());
                        }
                        return devEuis;
                }
        }

        private void vincular(Long animalId, Caravana caravana) {
                Animal animal = animalRepository.findById(animalId).orElseThrow();
                caravana.setEstadoSensor(EstadoSensor.VINCULADO);
                caravana.setAnimal(animal);
                animal.setCaravana(caravanaRepository.save(caravana));
                animalRepository.save(animal);
        }

        @SuppressWarnings("null")
        @Test
        @DisplayName("POST /api/v1/animales/asignaciones-caravanas/excel - Con ids, exporta solo esos animales")
        void exportarAsignacionesCaravanas_conIds_soloEsos() throws Exception {
                Long a1 = crearAnimal("Vaca Excel 1", establecimientoId, rodeoLoteId);
                Long a2 = crearAnimal("Vaca Excel 2", establecimientoId, rodeoLoteId);
                vincular(a1, crearCaravanaDisponible("TEST-EXCEL-01"));
                vincular(a2, crearCaravanaDisponible("TEST-EXCEL-02"));

                MvcResult result = mockMvc.perform(post("/api/v1/animales/asignaciones-caravanas/excel")
                                .param("establecimientoId", establecimientoId.toString())
                                .header("Authorization", "Bearer " + camperoToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(List.of(a1))))
                                .andExpect(status().isOk())
                                .andReturn();

                assertThat(result.getResponse().getContentType())
                                .isEqualTo("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
                assertThat(result.getResponse().getHeader("Content-Disposition")).contains("attachment", ".xlsx");
                assertThat(devEuisDelExcel(result.getResponse().getContentAsByteArray()))
                                .containsExactly("TEST-EXCEL-01");
        }

        @SuppressWarnings("null")
        @Test
        @DisplayName("POST /api/v1/animales/asignaciones-caravanas/excel - Sin body, exporta todos los animales con caravana")
        void exportarAsignacionesCaravanas_sinBody_todosConCaravana() throws Exception {
                Long conSensor = crearAnimal("Vaca Excel Con", establecimientoId, rodeoLoteId);
                crearAnimal("Vaca Excel Sin", establecimientoId, rodeoLoteId);
                vincular(conSensor, crearCaravanaDisponible("TEST-EXCEL-TODOS"));

                MvcResult result = mockMvc.perform(post("/api/v1/animales/asignaciones-caravanas/excel")
                                .param("establecimientoId", establecimientoId.toString())
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andReturn();

                long conCaravanaEnDb = animalRepository.findByEstablecimientoId(establecimientoId).stream()
                                .filter(a -> a.getCaravana() != null)
                                .count();
                assertThat(devEuisDelExcel(result.getResponse().getContentAsByteArray()))
                                .contains("TEST-EXCEL-TODOS")
                                .hasSize((int) conCaravanaEnDb);
        }

        @Test
        @DisplayName("POST /api/v1/animales/asignaciones-caravanas/excel - Falla con 403 para rol VETERINARIO")
        void exportarAsignacionesCaravanas_veterinario_retornaForbidden() throws Exception {
                mockMvc.perform(post("/api/v1/animales/asignaciones-caravanas/excel")
                                .param("establecimientoId", establecimientoId.toString())
                                .header("Authorization", "Bearer " + veterinarioToken))
                                .andExpect(status().isForbidden());
        }

        // ── Índice de cohesión (#346) ────────────────────────────────────────────

        private void guardarCohesion(Long animalId, LocalDateTime fecha, double indice) {
                dev.vigia.backend.model.RegistroCohesion registro = dev.vigia.backend.model.RegistroCohesion.builder()
                                .animal(animalRepository.findById(animalId).orElseThrow())
                                .establecimiento(establecimientoRepository.findById(establecimientoId).orElseThrow())
                                .fecha(fecha)
                                .indiceCohesion(indice)
                                .tiempoFueraGrupoS(0L)
                                .build();
                registroCohesionRepository.save(registro);
        }

        /** Posición en la serie por defecto (hoy y los 6 días anteriores) del día de la fecha. */
        private static int diaEnSerie(LocalDateTime fecha) {
                return (int) java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now().minusDays(6), fecha.toLocalDate());
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id}/cohesion - Sin desde/hasta: un punto por día de los últimos 7, con los días sin datos en null")
        @SuppressWarnings("null")
        void getCohesion_sinRango_sieteDiasConDiasSinDatosEnNull() throws Exception {
                Long vaca = crearAnimal("Vaca Cohesion", establecimientoId, rodeoLoteId);
                Long companera = crearAnimal("Companera", establecimientoId, rodeoLoteId);
                LocalDateTime corrida1 = LocalDateTime.now().minusDays(2).withNano(0);
                LocalDateTime corrida2 = LocalDateTime.now().minusMinutes(1).withNano(0);
                guardarCohesion(vaca, corrida1, 0.8);
                guardarCohesion(companera, corrida1, 0.6);
                guardarCohesion(vaca, corrida2, 0.4);
                guardarCohesion(companera, corrida2, 1.0);
                // Fuera de la ventana de 7 días: no debe aparecer
                guardarCohesion(vaca, LocalDateTime.now().minusDays(10), 0.1);

                int dia1 = diaEnSerie(corrida1);
                int dia2 = diaEnSerie(corrida2);
                int sinDatos = dia1 == 0 ? 1 : 0;
                mockMvc.perform(get("/api/v1/animales/" + vaca + "/cohesion")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.actual").value(40.0))
                                .andExpect(jsonPath("$.serie.length()").value(7))
                                .andExpect(jsonPath("$.serie[0].ts").value(org.hamcrest.Matchers.startsWith(
                                                LocalDate.now().minusDays(6) + "T00:00")))
                                .andExpect(jsonPath("$.serie[" + dia1 + "].valor").value(80.0))
                                .andExpect(jsonPath("$.serie[" + dia1 + "].promedioRodeo").value(70.0))
                                .andExpect(jsonPath("$.serie[" + dia2 + "].valor").value(40.0))
                                .andExpect(jsonPath("$.serie[" + dia2 + "].promedioRodeo").value(70.0))
                                .andExpect(jsonPath("$.serie[" + sinDatos + "].valor").value(org.hamcrest.Matchers.nullValue()))
                                .andExpect(jsonPath("$.serie[" + sinDatos + "].promedioRodeo").value(org.hamcrest.Matchers.nullValue()))
                                .andExpect(jsonPath("$.promedioRodeo").value(70.0));
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id}/cohesion - Sin análisis en el período: actual y promedios en null, días en null")
        @SuppressWarnings("null")
        void getCohesion_sinDatos_actualNull() throws Exception {
                Long vaca = crearAnimal("Vaca Sin Datos", establecimientoId, rodeoLoteId);

                mockMvc.perform(get("/api/v1/animales/" + vaca + "/cohesion")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.actual").value(org.hamcrest.Matchers.nullValue()))
                                .andExpect(jsonPath("$.promedioRodeo").value(org.hamcrest.Matchers.nullValue()))
                                .andExpect(jsonPath("$.promedioPeriodoAnterior").value(org.hamcrest.Matchers.nullValue()))
                                .andExpect(jsonPath("$.serie.length()").value(7))
                                .andExpect(jsonPath("$.serie[*].valor").value(org.hamcrest.Matchers.everyItem(
                                                org.hamcrest.Matchers.nullValue())));
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id}/cohesion - Rango de hasta 48 h con offset: un punto por hora")
        @SuppressWarnings("null")
        void getCohesion_rangoCortoConOffset_puntosPorHora() throws Exception {
                Long vaca = crearAnimal("Vaca Horas", establecimientoId, rodeoLoteId);
                java.time.ZonedDateTime hasta = java.time.ZonedDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.HOURS);
                java.time.ZonedDateTime desde = hasta.minusHours(23);
                guardarCohesion(vaca, hasta.toLocalDateTime().minusHours(2).plusMinutes(10), 0.5);

                mockMvc.perform(get("/api/v1/animales/" + vaca + "/cohesion")
                                .param("desde", desde.toOffsetDateTime().withOffsetSameInstant(java.time.ZoneOffset.UTC).toString())
                                .param("hasta", hasta.toOffsetDateTime().withOffsetSameInstant(java.time.ZoneOffset.UTC).toString())
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.serie.length()").value(24))
                                .andExpect(jsonPath("$.serie[21].valor").value(50.0))
                                .andExpect(jsonPath("$.serie[20].valor").value(org.hamcrest.Matchers.nullValue()))
                                .andExpect(jsonPath("$.actual").value(50.0));
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id}/cohesion - Un veterinario del establecimiento puede consultarlo")
        void getCohesion_veterinario_200() throws Exception {
                Long vaca = crearAnimal("Vaca Vet", establecimientoId, rodeoLoteId);

                mockMvc.perform(get("/api/v1/animales/" + vaca + "/cohesion")
                                .header("Authorization", "Bearer " + veterinarioToken))
                                .andExpect(status().isOk());
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id}/cohesion - ADMINISTRADOR no accede a datos operativos: 403")
        void getCohesion_administrador_403() throws Exception {
                Long vaca = crearAnimal("Vaca Admin", establecimientoId, rodeoLoteId);

                mockMvc.perform(get("/api/v1/animales/" + vaca + "/cohesion")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id}/cohesion - Animal inexistente: 404")
        void getCohesion_animalInexistente_404() throws Exception {
                mockMvc.perform(get("/api/v1/animales/999999/cohesion")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id}/cohesion - Usuario de otro establecimiento recibe 403")
        @SuppressWarnings("null")
        void getCohesion_usuarioAjeno_403() throws Exception {
                Usuario otroProductor = new Usuario();
                otroProductor.setEmail("otro-cohesion@vigia.dev");
                otroProductor.setPasswordHash(passwordEncoder.encode("otro123"));
                otroProductor.setNombre("Otro Productor");
                otroProductor.setRol(Rol.PRODUCTOR);
                otroProductor.setActivo(true);
                otroProductor = usuarioRepository.save(otroProductor);

                Establecimiento otroEst = new Establecimiento();
                otroEst.setNombre("Otro Campo Cohesion");
                otroEst.setLatitud(-35.0);
                otroEst.setLongitud(-59.0);
                otroEst.setActivo(true);
                otroEst.setFechaAlta(LocalDate.now());
                otroEst.setEmpleados(new ArrayList<>());
                otroEst.getEmpleados().add(new Empleado(otroEst, otroProductor));
                establecimientoRepository.save(otroEst);

                String otroToken = getTokenFor("otro-cohesion@vigia.dev", "otro123");
                Long animalId = crearAnimal("Vaca Ajena Cohesion", establecimientoId, rodeoLoteId);

                mockMvc.perform(get("/api/v1/animales/" + animalId + "/cohesion")
                                .header("Authorization", "Bearer " + otroToken))
                                .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("GET /api/v1/animales/{id}/cohesion - desde posterior a hasta devuelve 400")
        @SuppressWarnings("null")
        void getCohesion_rangoInvertido_400() throws Exception {
                Long animalId = crearAnimal("Vaca Rango", establecimientoId, rodeoLoteId);

                mockMvc.perform(get("/api/v1/animales/" + animalId + "/cohesion")
                                .param("desde", "2026-10-10T00:00:00Z")
                                .param("hasta", "2026-10-01T00:00:00Z")
                                .header("Authorization", "Bearer " + productorToken))
                                .andExpect(status().isBadRequest());
        }
}
