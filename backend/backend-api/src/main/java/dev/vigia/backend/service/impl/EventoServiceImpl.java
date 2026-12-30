package dev.vigia.backend.service.impl;

import java.time.LocalDate;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import dev.vigia.backend.client.GoogleCalendarClient;
import dev.vigia.backend.dto.EventoRequest;
import dev.vigia.backend.dto.EventoResponse;
import dev.vigia.backend.model.Establecimiento;
import dev.vigia.backend.model.EventoCalendario;
import dev.vigia.backend.model.Rol;
import dev.vigia.backend.model.Usuario;
import dev.vigia.backend.repository.EstablecimientoRepository;
import dev.vigia.backend.repository.EventoCalendarioRepository;
import dev.vigia.backend.repository.UsuarioRepository;
import dev.vigia.backend.service.EventoService;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional
public class EventoServiceImpl implements EventoService {

    private final EventoCalendarioRepository eventoRepository;
    private final EstablecimientoRepository establecimientoRepository;
    private final UsuarioRepository usuarioRepository;

    @Override
    @Transactional(readOnly = true)
    public List<EventoResponse> listar(Long establecimientoId, LocalDate desde, LocalDate hasta, String email) {
        EventoService.validarPeriodo(desde, hasta);
        exigirMiembro(establecimientoId, email);
        Usuario usuario = usuario(email);
        return eventoRepository.findDelPeriodo(establecimientoId, desde, hasta).stream()
                .map(evento -> aResponse(evento, usuario))
                .toList();
    }

    @Override
    public EventoResponse crear(Long establecimientoId, EventoRequest request, String email) {
        EventoCalendario evento = new EventoCalendario();
        evento.setEstablecimiento(exigirMiembro(establecimientoId, email));
        exigirLugar(establecimientoId, hoy());
        Usuario usuario = usuario(email);
        evento.setCreadoPor(usuario);
        copiarDatos(request, evento);
        return aResponse(eventoRepository.save(evento), usuario);
    }

    @Override
    public EventoResponse editar(Long eventoId, EventoRequest request, String email) {
        if (request.getVersion() == null) {
            throw new IllegalArgumentException("Falta la versión del evento que se está editando");
        }
        Usuario usuario = usuario(email);
        EventoCalendario evento = buscarEditable(eventoId, usuario);
        if (!request.getVersion().equals(evento.getVersion())) {
            throw new ObjectOptimisticLockingFailureException(EventoCalendario.class, eventoId);
        }
        LocalDate hoy = hoy();
        if (evento.getFecha().isBefore(hoy) && !request.getFecha().isBefore(hoy)) {
            exigirLugar(evento.getEstablecimiento().getId(), hoy);
        }
        copiarDatos(request, evento);
        // Con flush: la respuesta tiene que llevar la versión nueva.
        return aResponse(eventoRepository.saveAndFlush(evento), usuario);
    }

    @Override
    public void eliminar(Long eventoId, String email) {
        eventoRepository.delete(buscarEditable(eventoId, usuario(email)));
    }

    /** El evento, si el usuario es miembro de su establecimiento y lo puede editar. */
    private EventoCalendario buscarEditable(Long eventoId, Usuario usuario) {
        EventoCalendario evento = eventoRepository.findById(eventoId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "El evento no existe"));
        exigirMiembro(evento.getEstablecimiento().getId(), usuario.getEmail());
        if (!puedeEditar(evento, usuario)) {
            throw new AccessDeniedException("Solo quien creó el evento o un productor puede modificarlo");
        }
        return evento;
    }

    /** Quien lo creó o un productor. Supone que ya se verificó que el usuario es miembro del establecimiento. */
    private static boolean puedeEditar(EventoCalendario evento, Usuario usuario) {
        return usuario.getRol() == Rol.PRODUCTOR
                || (evento.getCreadoPor() != null && evento.getCreadoPor().getId().equals(usuario.getId()));
    }

    private Establecimiento exigirMiembro(Long establecimientoId, String email) {
        return establecimientoRepository.findActivoConMiembroActivo(establecimientoId, email)
                .orElseThrow(() -> new AccessDeniedException("No tiene acceso a este establecimiento"));
    }

    // ponytail: sin bloqueo, varias altas a la vez pueden pasarse por unas pocas.
    private void exigirLugar(Long establecimientoId, LocalDate hoy) {
        if (eventoRepository.countDesde(establecimientoId, hoy) >= MAX_PROXIMOS) {
            throw new IllegalArgumentException("El establecimiento ya tiene " + MAX_PROXIMOS
                    + " eventos de hoy en adelante, el máximo. Eliminá alguno para agregar otro");
        }
    }

    private static LocalDate hoy() {
        return LocalDate.now(GoogleCalendarClient.ZONA);
    }

    private Usuario usuario(String email) {
        return usuarioRepository.findByEmail(email)
                .orElseThrow(() -> new AccessDeniedException("Usuario no encontrado"));
    }

    private static void copiarDatos(EventoRequest request, EventoCalendario evento) {
        evento.setTitulo(request.getTitulo().trim());
        evento.setTipo(request.getTipo());
        evento.setFecha(request.getFecha());
        evento.setHora(request.getHora());
        evento.setLugar(opcional(request.getLugar()));
        evento.setDescripcion(opcional(request.getDescripcion()));
    }

    private static String opcional(String texto) {
        return texto == null || texto.isBlank() ? null : texto.trim();
    }

    private static EventoResponse aResponse(EventoCalendario evento, Usuario usuario) {
        return EventoResponse.builder()
                .id(evento.getId())
                .establecimientoId(evento.getEstablecimiento().getId())
                .titulo(evento.getTitulo())
                .fecha(evento.getFecha())
                .hora(evento.getHora())
                .tipo(evento.getTipo())
                .lugar(evento.getLugar())
                .descripcion(evento.getDescripcion())
                .version(evento.getVersion())
                .puedeEditar(puedeEditar(evento, usuario))
                .build();
    }
}
