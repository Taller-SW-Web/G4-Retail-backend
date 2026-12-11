package pe.edu.unmsm.fisi.retail.config.observabilidad;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Metrics;

import java.math.BigDecimal;
import java.util.List;

/**
 * Métricas de negocio de Retail ({@code specs/generales/observabilidad.md}, §3.2).
 *
 * <p>Se registran en el registro global de Micrometer, al que Spring Boot agrega su propio registro y
 * del que lee el agente de OpenTelemetry para enviarlas a Grafana Cloud. Así cualquier clase puede
 * medir sin cambiar su constructor.</p>
 *
 * <p><strong>Cardinalidad:</strong> las etiquetas solo toman valores de una lista corta. Nunca SKU,
 * documento, usuario ni pedido.</p>
 */
public final class MetricasRetail {

    public static final String VENTAS = "retail.ventas";
    public static final String VENTAS_MONTO = "retail.ventas.monto";
    public static final String EVENTOS_RECIBIDOS = "retail.eventos.recibidos";
    public static final String SEGURIDAD_RECHAZOS = "retail.seguridad.rechazos";

    /** Motivos posibles de {@link #rechazoSeguridad(String)}. */
    public static final List<String> MOTIVOS_RECHAZO =
            List.of("token_invalido", "acceso_denegado", "limite", "pasarela", "usuario_bloqueado");

    private MetricasRetail() {
    }

    /**
     * Registra los contadores de rechazo en 0 al arrancar. Sin esto, cada serie nace con su primer
     * rechazo y {@code increase()} de Grafana no ve ese primer salto, así que la alerta
     * {@code RetailAbusoSeguridad} no se dispara después de un despliegue.
     */
    public static void inicializarRechazos() {
        MOTIVOS_RECHAZO.forEach(motivo -> Counter.builder(SEGURIDAD_RECHAZOS)
                .description("Peticiones rechazadas por un control de seguridad")
                .tag("motivo", motivo).register(registro()));
    }

    private static MeterRegistry registro() {
        return Metrics.globalRegistry;
    }

    /** Venta registrada: suma 1 y acumula su importe en soles. */
    public static void ventaRegistrada(String metodo, BigDecimal total) {
        Counter.builder(VENTAS).description("Ventas que intenta el POS")
                .tag("resultado", "registrada").tag("metodo", metodoNormalizado(metodo))
                .register(registro()).increment();
        if (total != null) {
            DistributionSummary.builder(VENTAS_MONTO).description("Importe de las ventas registradas")
                    .baseUnit("PEN").register(registro()).record(total.doubleValue());
        }
    }

    /** Venta rechazada por una regla de negocio, una validación o un módulo externo. */
    public static void ventaRechazada(String metodo) {
        Counter.builder(VENTAS).description("Ventas que intenta el POS")
                .tag("resultado", "rechazada").tag("metodo", metodoNormalizado(metodo))
                .register(registro()).increment();
    }

    /**
     * Mensaje de RabbitMQ consumido.
     *
     * @param origen    {@code ventas} o {@code seguridad}
     * @param resultado {@code procesado}, {@code duplicado}, {@code descartado} o {@code error}
     */
    public static void eventoRecibido(String origen, String resultado) {
        Counter.builder(EVENTOS_RECIBIDOS).description("Mensajes de RabbitMQ consumidos")
                .tag("origen", origen).tag("resultado", resultado)
                .register(registro()).increment();
    }

    /**
     * Petición rechazada por un control de seguridad.
     *
     * @param motivo {@code token_invalido}, {@code acceso_denegado}, {@code limite}, {@code pasarela}
     *               o {@code usuario_bloqueado}
     */
    public static void rechazoSeguridad(String motivo) {
        Counter.builder(SEGURIDAD_RECHAZOS).description("Peticiones rechazadas por un control de seguridad")
                .tag("motivo", motivo).register(registro()).increment();
    }

    /** Solo métodos conocidos; cualquier otro valor cae en {@code OTRO} para no abrir la cardinalidad. */
    static String metodoNormalizado(String metodo) {
        if (metodo == null) {
            return "DESCONOCIDO";
        }
        return switch (metodo) {
            case "EFECTIVO", "TARJETA_POS" -> metodo;
            default -> "OTRO";
        };
    }
}
