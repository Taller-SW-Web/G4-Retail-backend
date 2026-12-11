package pe.edu.unmsm.fisi.retail.config.observabilidad;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import pe.edu.unmsm.fisi.retail.model.EstadoOutbox;
import pe.edu.unmsm.fisi.retail.repository.OutboxEventoRepository;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Criterio "Outbox atascado" de {@code specs/generales/observabilidad.md}. */
class MetricasOutboxTest {

    private static final Instant AHORA = Instant.parse("2026-12-10T15:00:00Z");

    @Test
    @DisplayName("Outbox atascado: un PENDIENTE de hace 10 minutos da antigüedad >= 600 y pendientes >= 1")
    void outboxAtascado() {
        OutboxEventoRepository repositorio = mock(OutboxEventoRepository.class);
        when(repositorio.countByEstado(EstadoOutbox.PENDIENTE)).thenReturn(1L);
        when(repositorio.countByEstado(EstadoOutbox.FALLIDO)).thenReturn(0L);
        when(repositorio.pendienteMasAntiguo(EstadoOutbox.PENDIENTE))
                .thenReturn(OffsetDateTime.ofInstant(AHORA.minusSeconds(600), ZoneOffset.UTC));
        SimpleMeterRegistry registro = new SimpleMeterRegistry();

        // El Gauge guarda una referencia débil: se retiene el objeto para que no se recolecte a mitad de la prueba.
        MetricasOutbox metricas = new MetricasOutbox(repositorio, registro, Clock.fixed(AHORA, ZoneOffset.UTC));

        assertThat(registro.get("retail.outbox.antiguedad").gauge().value()).isGreaterThanOrEqualTo(600);
        assertThat(registro.get("retail.outbox.pendientes").gauge().value()).isEqualTo(1);
        assertThat(registro.get("retail.outbox.fallidos").gauge().value()).isZero();
        java.lang.ref.Reference.reachabilityFence(metricas);
    }

    @Test
    @DisplayName("Sin pendientes la antigüedad es 0, y si la base falla la métrica queda sin dato")
    void sinPendientesYBaseCaida() {
        OutboxEventoRepository repositorio = mock(OutboxEventoRepository.class);
        when(repositorio.pendienteMasAntiguo(EstadoOutbox.PENDIENTE)).thenReturn(null);
        when(repositorio.countByEstado(EstadoOutbox.FALLIDO)).thenThrow(new IllegalStateException("sin conexión"));
        SimpleMeterRegistry registro = new SimpleMeterRegistry();

        new MetricasOutbox(repositorio, registro, Clock.fixed(AHORA, ZoneOffset.UTC));

        assertThat(registro.get("retail.outbox.antiguedad").gauge().value()).isZero();
        assertThat(registro.get("retail.outbox.fallidos").gauge().value()).isNaN();
    }
}
