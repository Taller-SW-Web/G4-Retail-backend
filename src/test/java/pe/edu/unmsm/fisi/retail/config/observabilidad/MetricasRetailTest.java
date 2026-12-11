package pe.edu.unmsm.fisi.retail.config.observabilidad;

import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** {@code specs/generales/observabilidad.md} §3.2 y criterio "Venta medida". */
class MetricasRetailTest {

    private SimpleMeterRegistry registro;

    @BeforeEach
    void registrar() {
        registro = new SimpleMeterRegistry();
        Metrics.addRegistry(registro);
    }

    @AfterEach
    void quitar() {
        Metrics.removeRegistry(registro);
        registro.close();
    }

    @Test
    @DisplayName("Venta medida: suma 1 a retail.ventas registrada y acumula su total en retail.ventas.monto")
    void ventaRegistrada() {
        MetricasRetail.ventaRegistrada("EFECTIVO", new BigDecimal("129.90"));

        assertThat(registro.get(MetricasRetail.VENTAS).tag("resultado", "registrada").tag("metodo", "EFECTIVO")
                .counter().count()).isEqualTo(1.0);
        assertThat(registro.get(MetricasRetail.VENTAS_MONTO).summary().totalAmount()).isEqualTo(129.90);
    }

    @Test
    @DisplayName("Un medio de pago desconocido no abre una serie nueva por cada valor")
    void cardinalidadAcotada() {
        MetricasRetail.ventaRechazada("CUALQUIER-COSA-123");
        MetricasRetail.ventaRechazada(null);

        assertThat(registro.get(MetricasRetail.VENTAS).tag("metodo", "OTRO").counter().count()).isEqualTo(1.0);
        assertThat(registro.get(MetricasRetail.VENTAS).tag("metodo", "DESCONOCIDO").counter().count()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("Cuenta los rechazos de seguridad y los eventos recibidos por motivo y resultado")
    void rechazosYEventos() {
        MetricasRetail.rechazoSeguridad("token_invalido");
        MetricasRetail.rechazoSeguridad("token_invalido");
        MetricasRetail.eventoRecibido("ventas", "duplicado");

        assertThat(registro.get(MetricasRetail.SEGURIDAD_RECHAZOS).tag("motivo", "token_invalido").counter().count())
                .isEqualTo(2.0);
        assertThat(registro.get(MetricasRetail.EVENTOS_RECIBIDOS).tag("origen", "ventas").tag("resultado", "duplicado")
                .counter().count()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("Al arrancar, los rechazos de seguridad existen en 0 para que la alerta vea el primer aumento")
    void rechazosNacenEnCero() {
        MetricasRetail.inicializarRechazos();

        for (String motivo : MetricasRetail.MOTIVOS_RECHAZO) {
            assertThat(registro.get(MetricasRetail.SEGURIDAD_RECHAZOS).tag("motivo", motivo).counter().count())
                    .isZero();
        }
        MetricasRetail.rechazoSeguridad("pasarela");
        assertThat(registro.get(MetricasRetail.SEGURIDAD_RECHAZOS).tag("motivo", "pasarela").counter().count())
                .isEqualTo(1.0);
    }
}
