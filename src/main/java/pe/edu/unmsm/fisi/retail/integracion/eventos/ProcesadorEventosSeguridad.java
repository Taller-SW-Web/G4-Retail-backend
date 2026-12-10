package pe.edu.unmsm.fisi.retail.integracion.eventos;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.unmsm.fisi.retail.config.observabilidad.MetricasRetail;
import pe.edu.unmsm.fisi.retail.model.AccesoUsuario;
import pe.edu.unmsm.fisi.retail.model.EventoRecibido;
import pe.edu.unmsm.fisi.retail.repository.AccesoUsuarioRepository;
import pe.edu.unmsm.fisi.retail.repository.EventoRecibidoRepository;
import pe.edu.unmsm.fisi.retail.util.Logs;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Set;
import java.util.UUID;

/**
 * Eventos {@code usuario.*} de Seguridad (G7) ({@code eventos-asincronos.md} §5.2).
 *
 * <p>Sobre de G7: {@code {eventoId, tipo, version, fecha, usuarioId, datos}}. Reglas del catálogo de G7:
 * entrega al menos una vez (deduplicar por {@code eventoId}), sin orden garantizado (descartar lo más viejo
 * que el último aplicado), un bloqueo con {@code hasta} vence solo y {@code reactivado} no crea registros.</p>
 */
@Slf4j
@Service
public class ProcesadorEventosSeguridad {

    public static final String ORIGEN = "SEGURIDAD";
    private static final Set<String> TIPOS = Set.of("usuario.bloqueado", "usuario.desbloqueado",
            "usuario.desactivado", "usuario.reactivado", "usuario.roles_cambiados");

    private final EventoRecibidoRepository eventos;
    private final AccesoUsuarioRepository accesos;
    private final ObjectMapper mapper;
    private final Clock reloj;

    @org.springframework.beans.factory.annotation.Autowired
    public ProcesadorEventosSeguridad(EventoRecibidoRepository eventos, AccesoUsuarioRepository accesos,
                                      ObjectMapper mapper) {
        this(eventos, accesos, mapper, Clock.systemUTC());
    }

    ProcesadorEventosSeguridad(EventoRecibidoRepository eventos, AccesoUsuarioRepository accesos,
                               ObjectMapper mapper, Clock reloj) {
        this.eventos = eventos;
        this.accesos = accesos;
        this.mapper = mapper;
        this.reloj = reloj;
    }

    /** @return {@code procesado}, {@code duplicado} o {@code descartado} */
    @Transactional
    public String procesar(byte[] cuerpo) {
        JsonNode evento = LectorEvento.leer(mapper, cuerpo);
        String eventoId = LectorEvento.texto(evento, "eventoId");
        String tipo = LectorEvento.texto(evento, "tipo");
        OffsetDateTime fecha = LectorEvento.fecha(evento, "fecha");
        UUID usuarioId;
        try {
            usuarioId = UUID.fromString(LectorEvento.texto(evento, "usuarioId"));
        } catch (IllegalArgumentException e) {
            throw new EventoInvalidoException("usuarioId no es un UUID");
        }
        JsonNode datos = evento.path("datos");

        String clave = EventoRecibido.clave(ORIGEN, eventoId);
        if (eventos.existsById(clave)) {
            MetricasRetail.eventoRecibido("seguridad", "duplicado");
            return "duplicado";
        }

        String resultado = aplicar(tipo, fecha, usuarioId, datos);
        EventoRecibido registro = new EventoRecibido();
        registro.setId(clave);
        registro.setOrigen(ORIGEN);
        registro.setEventoId(LectorEvento.recortar(eventoId, 100));
        registro.setTipo(LectorEvento.recortar(tipo, 60));
        registro.setReferencia(usuarioId.toString());
        registro.setEstado("procesado".equals(resultado) ? EventoRecibido.ESTADO_PROCESADO
                : EventoRecibido.ESTADO_DESCARTADO);
        registro.setFechaEvento(fecha);
        registro.setRecibidoEn(OffsetDateTime.now(reloj));
        eventos.saveAndFlush(registro);

        log.info("Evento de Seguridad {}: {} usuario={}", resultado, Logs.seguro(tipo), usuarioId);
        MetricasRetail.eventoRecibido("seguridad", resultado);
        return resultado;
    }

    private String aplicar(String tipo, OffsetDateTime fecha, UUID usuarioId, JsonNode datos) {
        if (!TIPOS.contains(tipo)) {
            return "descartado"; // altas, atributos, etc.: a Retail no le cambian nada
        }
        AccesoUsuario acceso = accesos.findById(usuarioId).orElseGet(() -> new AccesoUsuario(usuarioId));
        if (acceso.getUltimoEventoEn() != null && fecha.isBefore(acceso.getUltimoEventoEn())) {
            return "descartado"; // llegó desordenado: ya se aplicó algo más reciente
        }
        switch (tipo) {
            case "usuario.bloqueado" -> {
                acceso.setBloqueado(true);
                acceso.setBloqueadoHasta(LectorEvento.fechaOpcional(datos, "hasta"));
            }
            case "usuario.desbloqueado" -> {
                acceso.setBloqueado(false);
                acceso.setBloqueadoHasta(null);
            }
            case "usuario.desactivado" -> acceso.setDesactivado(true);
            case "usuario.reactivado" -> acceso.setDesactivado(false);
            case "usuario.roles_cambiados" -> acceso.setTokensValidosDesde(fecha);
            default -> {
                return "descartado";
            }
        }
        acceso.setUltimoEventoEn(fecha);
        acceso.setActualizadoEn(OffsetDateTime.now(reloj));
        accesos.save(acceso);
        return "procesado";
    }
}
