package pe.edu.unmsm.fisi.retail.config.observabilidad;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import pe.edu.unmsm.fisi.retail.model.EstadoOutbox;
import pe.edu.unmsm.fisi.retail.repository.OutboxEventoRepository;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;

/**
 * Estado del outbox hacia Inventory (G6) como métricas ({@code observabilidad.md} §3.2), base de la
 * alerta "Incidencias sin llegar a G6". Las consultas corren solo cuando se exportan las métricas
 * (una vez por minuto), no en cada petición.
 */
@Component
public class MetricasOutbox {

    private final OutboxEventoRepository repositorio;
    private final Clock reloj;

    @org.springframework.beans.factory.annotation.Autowired
    public MetricasOutbox(OutboxEventoRepository repositorio, MeterRegistry registro) {
        this(repositorio, registro, Clock.systemUTC());
    }

    MetricasOutbox(OutboxEventoRepository repositorio, MeterRegistry registro, Clock reloj) {
        this.repositorio = repositorio;
        this.reloj = reloj;
        MetricasRetail.inicializarRechazos();
        Gauge.builder("retail.outbox.pendientes", this, m -> m.contar(EstadoOutbox.PENDIENTE))
                .description("Eventos del outbox en PENDIENTE").register(registro);
        Gauge.builder("retail.outbox.fallidos", this, m -> m.contar(EstadoOutbox.FALLIDO))
                .description("Eventos del outbox en FALLIDO").register(registro);
        Gauge.builder("retail.outbox.antiguedad", this, MetricasOutbox::antiguedadSegundos)
                .description("Edad en segundos del evento PENDIENTE más antiguo (0 si no hay)")
                .baseUnit("seconds").register(registro);
    }

    double contar(EstadoOutbox estado) {
        try {
            return repositorio.countByEstado(estado);
        } catch (RuntimeException e) {
            return Double.NaN; // base caída: sin dato, en lugar de romper la exportación
        }
    }

    double antiguedadSegundos() {
        try {
            OffsetDateTime masAntiguo = repositorio.pendienteMasAntiguo(EstadoOutbox.PENDIENTE);
            if (masAntiguo == null) {
                return 0;
            }
            return Math.max(0, Duration.between(masAntiguo.toInstant(), reloj.instant()).toSeconds());
        } catch (RuntimeException e) {
            return Double.NaN;
        }
    }
}
