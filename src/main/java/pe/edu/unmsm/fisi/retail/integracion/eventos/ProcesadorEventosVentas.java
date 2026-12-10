package pe.edu.unmsm.fisi.retail.integracion.eventos;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.unmsm.fisi.retail.config.observabilidad.MetricasRetail;
import pe.edu.unmsm.fisi.retail.model.EventoRecibido;
import pe.edu.unmsm.fisi.retail.repository.EventoRecibidoRepository;
import pe.edu.unmsm.fisi.retail.util.Logs;

import java.time.Clock;
import java.time.OffsetDateTime;

/**
 * Eventos {@code pedido.*} de Ventas (G5) ({@code eventos-asincronos.md} §5.1).
 *
 * <p>Payload: {@code EventoPedidoPayload} de G5 ({@code idEvento}, {@code tipo}, {@code pedidoId},
 * {@code fecha}, {@code datos.canal}, {@code datos.motivo}, ...). Solo interesan los del canal RETAIL;
 * {@code pedido.anulado} se muestra en la torre de control (F11).</p>
 */
@Slf4j
@Service
public class ProcesadorEventosVentas {

    public static final String ORIGEN = "VENTAS";
    public static final String PEDIDO_ANULADO = "pedido.anulado";

    private final EventoRecibidoRepository eventos;
    private final ObjectMapper mapper;
    private final Clock reloj;

    @org.springframework.beans.factory.annotation.Autowired
    public ProcesadorEventosVentas(EventoRecibidoRepository eventos, ObjectMapper mapper) {
        this(eventos, mapper, Clock.systemUTC());
    }

    ProcesadorEventosVentas(EventoRecibidoRepository eventos, ObjectMapper mapper, Clock reloj) {
        this.eventos = eventos;
        this.mapper = mapper;
        this.reloj = reloj;
    }

    /**
     * Procesa un mensaje en una transacción. El ACK a RabbitMQ sale después de confirmarla.
     *
     * @return {@code procesado}, {@code duplicado} o {@code descartado}
     */
    @Transactional
    public String procesar(byte[] cuerpo) {
        JsonNode evento = LectorEvento.leer(mapper, cuerpo);
        String eventoId = LectorEvento.texto(evento, "idEvento");
        String tipo = LectorEvento.texto(evento, "tipo");
        OffsetDateTime fecha = LectorEvento.fecha(evento, "fecha");
        String pedidoId = LectorEvento.textoOpcional(evento, "pedidoId");
        JsonNode datos = evento.path("datos");

        String clave = EventoRecibido.clave(ORIGEN, eventoId);
        if (eventos.existsById(clave)) {
            log.info("Evento de Ventas duplicado: {} {}", Logs.seguro(tipo), Logs.seguro(eventoId));
            MetricasRetail.eventoRecibido("ventas", "duplicado");
            return "duplicado";
        }

        boolean esRetail = "RETAIL".equalsIgnoreCase(LectorEvento.textoOpcional(datos, "canal"));
        EventoRecibido registro = new EventoRecibido();
        registro.setId(clave);
        registro.setOrigen(ORIGEN);
        registro.setEventoId(LectorEvento.recortar(eventoId, 100));
        registro.setTipo(LectorEvento.recortar(tipo, 60));
        registro.setReferencia(LectorEvento.recortar(pedidoId, 100));
        registro.setDetalle(LectorEvento.recortar(LectorEvento.textoOpcional(datos, "motivo"), 300));
        registro.setEstado(esRetail ? EventoRecibido.ESTADO_PROCESADO : EventoRecibido.ESTADO_DESCARTADO);
        registro.setFechaEvento(fecha);
        registro.setRecibidoEn(OffsetDateTime.now(reloj));
        eventos.saveAndFlush(registro);

        String resultado = esRetail ? "procesado" : "descartado";
        log.info("Evento de Ventas {}: {} pedido={}", resultado, Logs.seguro(tipo), Logs.seguro(pedidoId));
        MetricasRetail.eventoRecibido("ventas", resultado);
        return resultado;
    }
}
