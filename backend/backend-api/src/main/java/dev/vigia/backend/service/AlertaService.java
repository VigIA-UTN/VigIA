package dev.vigia.backend.service;

import dev.vigia.backend.dto.AlertaDetalleResponse;
import dev.vigia.backend.dto.AlertaResponse;
import dev.vigia.backend.dto.AlertaResumenResponse;
import dev.vigia.backend.dto.DiagnosticoRequest;
import dev.vigia.backend.dto.DiagnosticoResponse;
import dev.vigia.backend.dto.IntervencionRequest;
import dev.vigia.backend.dto.LineaTiempoEventoResponse;
import dev.vigia.backend.dto.VentanaInseminacionResponse;
import dev.vigia.backend.model.EstadoAlerta;
import java.time.LocalDateTime;
import java.util.List;

public interface AlertaService {

        AlertaResumenResponse obtenerResumenAlertas(String emailUsuario, Long establecimientoId);

        default List<AlertaResponse> listarAlertas(String emailUsuario, Long establecimientoId, String tipo,
                        String severidad, EstadoAlerta estado) {
                return listarAlertas(emailUsuario, establecimientoId, tipo, severidad, estado, null);
        }

        /** @param rodeoId opcional: solo las alertas de los animales de ese rodeo */
        List<AlertaResponse> listarAlertas(String emailUsuario, Long establecimientoId, String tipo, String severidad,
                        EstadoAlerta estado, Long rodeoId);

        /**
         * Celos confirmados sin intervención cuya ventana puede seguir abierta. No verifica el acceso al
         * establecimiento: lo hace quien llama.
         */
        List<AlertaResponse> listarCelosSinIntervencion(Long establecimientoId, LocalDateTime ahora);

        List<AlertaResponse> listarAlertasCelo(String emailUsuario, Long establecimientoId, EstadoAlerta estado);

        List<AlertaResponse> listarAlertasSalud(String emailUsuario, Long establecimientoId, EstadoAlerta estado);

        AlertaDetalleResponse obtenerDetalleAlerta(String emailUsuario, Long establecimientoId, Long alertaId);

        AlertaResponse actualizarEstadoAlerta(String emailUsuario, Long alertaId, EstadoAlerta nuevoEstado,
                        String notas);

        AlertaResponse archivarAlertaPorVencimiento(String emailUsuario, Long establecimientoId, Long alertaId);

        VentanaInseminacionResponse obtenerEstadoVentanaInseminacion(String emailUsuario, Long establecimientoId,
                        Long alertaId);

        AlertaResponse intervenirAlerta(String emailUsuario, Long alertaId, IntervencionRequest request);

        DiagnosticoResponse registrarDiagnostico(String emailUsuario, Long alertaId, DiagnosticoRequest request);

        List<DiagnosticoResponse> listarDiagnosticos(String emailUsuario, Long animalId, Long establecimientoId);

        List<LineaTiempoEventoResponse> obtenerLineaTiempoAlertas(
                        String emailUsuario,
                        Long animalId,
                        String tipo,
                        LocalDateTime desde,
                        LocalDateTime hasta);
}
