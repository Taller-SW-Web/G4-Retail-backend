package pe.edu.unmsm.fisi.retail.service;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import pe.edu.unmsm.fisi.retail.dto.ControlDtos.PedidoAnuladoResponse;
import pe.edu.unmsm.fisi.retail.integracion.eventos.ConsumidoresEventos;
import pe.edu.unmsm.fisi.retail.integracion.eventos.ProcesadorEventosVentas;
import pe.edu.unmsm.fisi.retail.model.EventoRecibido;
import pe.edu.unmsm.fisi.retail.repository.EventoRecibidoRepository;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Pedidos del canal RETAIL que Ventas (G5) anuló, según los eventos {@code pedido.anulado} recibidos por
 * RabbitMQ ({@code eventos-asincronos.md} §5.1, contrato v0.6.0 §5.11). No llama a G5: lee lo que llegó.
 */
@Service
public class PedidosAnuladosService {

    static final Duration VENTANA = Duration.ofHours(24);
    static final int MAXIMO = 20;

    private final EventoRecibidoRepository eventos;
    private final ConsumidoresEventos consumidores;
    private final PickupService pickupService;
    private final Clock reloj;

    public PedidosAnuladosService(EventoRecibidoRepository eventos, ConsumidoresEventos consumidores,
                                  PickupService pickupService, Clock reloj) {
        this.eventos = eventos;
        this.consumidores = consumidores;
        this.pickupService = pickupService;
        this.reloj = reloj;
    }

    public List<PedidoAnuladoResponse> recientes(UUID usuarioId) {
        pickupService.codigoSucursalDe(usuarioId); // 403 si no es personal de la tienda
        if (!consumidores.activo("ventas")) {
            return List.of(); // sin consumidor de G5 no hay tabla que leer (ver contrato §2.10)
        }
        OffsetDateTime desde = OffsetDateTime.now(reloj).minus(VENTANA);
        return eventos.findByOrigenAndTipoAndEstadoAndRecibidoEnAfterOrderByRecibidoEnDesc(
                        ProcesadorEventosVentas.ORIGEN, ProcesadorEventosVentas.PEDIDO_ANULADO,
                        EventoRecibido.ESTADO_PROCESADO, desde, PageRequest.of(0, MAXIMO))
                .stream()
                .map(e -> new PedidoAnuladoResponse(e.getReferencia(), e.getDetalle(), e.getFechaEvento(),
                        e.getRecibidoEn()))
                .toList();
    }
}
