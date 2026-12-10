package pe.edu.unmsm.fisi.retail.integracion.eventos;

import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.AcknowledgeMode;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.MessageListener;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.config.RetryInterceptorBuilder;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.amqp.rabbit.retry.RejectAndDontRequeueRecoverer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.retry.policy.SimpleRetryPolicy;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Consumidores de RabbitMQ de Retail ({@code specs/generales/eventos-asincronos.md}, contrato v0.6.0 §2.10).
 *
 * <p>Ventas (G5) y Seguridad (G7) pueden publicar en brokers distintos, así que cada origen tiene su propia
 * conexión. Un origen sin URL no arranca y no afecta al POS. Por mensaje:</p>
 * <ul>
 *   <li>ACK automático después de que el procesador confirma su transacción.</li>
 *   <li>Hasta 3 intentos ante errores temporales; luego, a la DLQ.</li>
 *   <li>Un mensaje ilegible ({@link EventoInvalidoException}) va directo a la DLQ, sin reintentos.</li>
 * </ul>
 * <p>Las colas se declaran en cada conexión (también tras una reconexión).</p>
 */
@Slf4j
@Component
public class ConsumidoresEventos implements SmartLifecycle {

    /** Configuración de un origen de eventos. */
    public record Origen(String nombre, String url, String exchange, String cola, String binding) {
        String dlq() {
            return cola.endsWith(".q") ? cola.substring(0, cola.length() - 2) + ".dlq" : cola + ".dlq";
        }

        boolean activo() {
            return url != null && !url.isBlank();
        }
    }

    private final List<Origen> origenes;
    private final Map<String, Function<byte[], String>> procesadores;
    private final boolean declarar;
    private final List<SimpleMessageListenerContainer> contenedores = new ArrayList<>();
    private final List<CachingConnectionFactory> conexiones = new ArrayList<>();
    private volatile boolean corriendo;

    public ConsumidoresEventos(
            ProcesadorEventosVentas ventas,
            ProcesadorEventosSeguridad seguridad,
            @Value("${retail.eventos.ventas.url:}") String urlVentas,
            @Value("${retail.eventos.ventas.exchange:ventas.eventos}") String exchangeVentas,
            @Value("${retail.eventos.ventas.cola:retail.eventos-pedido.q}") String colaVentas,
            @Value("${retail.eventos.ventas.binding:pedido.*}") String bindingVentas,
            @Value("${retail.eventos.seguridad.url:}") String urlSeguridad,
            @Value("${retail.eventos.seguridad.exchange:seguridad.usuarios}") String exchangeSeguridad,
            @Value("${retail.eventos.seguridad.cola:retail.usuarios}") String colaSeguridad,
            @Value("${retail.eventos.seguridad.binding:usuario.*}") String bindingSeguridad,
            @Value("${retail.eventos.declarar:true}") boolean declarar) {
        this.origenes = List.of(
                new Origen("ventas", urlVentas, exchangeVentas, colaVentas, bindingVentas),
                new Origen("seguridad", urlSeguridad, exchangeSeguridad, colaSeguridad, bindingSeguridad));
        this.procesadores = Map.of("ventas", ventas::procesar, "seguridad", seguridad::procesar);
        this.declarar = declarar;
    }

    @Override
    public synchronized void start() {
        for (Origen origen : origenes) {
            if (!origen.activo()) {
                log.info("Eventos de {}: sin URL de broker, consumidor apagado", origen.nombre());
                continue;
            }
            try {
                iniciar(origen);
            } catch (RuntimeException e) {
                // Una URL mal escrita no debe tumbar el POS: se registra y se sigue sin ese consumidor.
                log.error("Eventos de {}: no se pudo iniciar el consumidor ({})", origen.nombre(), e.getMessage());
            }
        }
        corriendo = true;
    }

    private void iniciar(Origen origen) {
        CachingConnectionFactory conexion = new CachingConnectionFactory(URI.create(origen.url().trim()));
        conexion.setConnectionNameStrategy(f -> "ms-retail-" + origen.nombre());
        conexiones.add(conexion);

        if (declarar) {
            RabbitAdmin admin = new RabbitAdmin(conexion);
            conexion.addConnectionListener(c -> declararColas(admin, origen));
        }

        SimpleMessageListenerContainer contenedor = new SimpleMessageListenerContainer(conexion);
        contenedor.setQueueNames(origen.cola());
        contenedor.setAcknowledgeMode(AcknowledgeMode.AUTO);
        contenedor.setDefaultRequeueRejected(false);
        contenedor.setPrefetchCount(10);
        contenedor.setConcurrentConsumers(1);
        contenedor.setMissingQueuesFatal(false);
        contenedor.setShutdownTimeout(2_000);
        contenedor.setAdviceChain(RetryInterceptorBuilder.stateless()
                .retryPolicy(new SimpleRetryPolicy(3,
                        Map.of(AmqpRejectAndDontRequeueException.class, false), true, true))
                .backOffOptions(500, 2.0, 2_000)
                .recoverer(new RejectAndDontRequeueRecoverer())
                .build());
        Function<byte[], String> procesador = procesadores.get(origen.nombre());
        contenedor.setMessageListener((MessageListener) mensaje -> procesador.apply(mensaje.getBody()));
        contenedor.afterPropertiesSet();
        contenedor.start();
        contenedores.add(contenedor);
        log.info("Eventos de {}: escuchando {} (exchange {}, binding {})", origen.nombre(), origen.cola(),
                origen.exchange(), origen.binding());
    }

    /** Cola durable con su DLQ y el binding al exchange del productor (el exchange es del otro grupo). */
    static void declararColas(RabbitAdmin admin, Origen origen) {
        try {
            Queue dlq = QueueBuilder.durable(origen.dlq()).build();
            Queue cola = QueueBuilder.durable(origen.cola())
                    .deadLetterExchange("")
                    .deadLetterRoutingKey(origen.dlq())
                    .build();
            admin.declareQueue(dlq);
            admin.declareQueue(cola);
            Binding enlace = BindingBuilder.bind(cola).to(new TopicExchange(origen.exchange())).with(origen.binding());
            admin.declareBinding(enlace);
        } catch (RuntimeException e) {
            log.warn("Eventos de {}: no se pudieron declarar las colas ({}). Se usan las existentes.",
                    origen.nombre(), e.getMessage());
        }
    }

    @Override
    public synchronized void stop() {
        contenedores.forEach(SimpleMessageListenerContainer::stop);
        conexiones.forEach(CachingConnectionFactory::destroy);
        contenedores.clear();
        conexiones.clear();
        corriendo = false;
    }

    @Override
    public boolean isRunning() {
        return corriendo;
    }

    /** ¿Hay consumidor activo para el origen? Lo usa la torre de control y el control de acceso. */
    public boolean activo(String nombre) {
        return origenes.stream().anyMatch(o -> o.nombre().equals(nombre) && o.activo());
    }
}
