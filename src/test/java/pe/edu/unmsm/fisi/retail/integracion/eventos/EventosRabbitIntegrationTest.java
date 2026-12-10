package pe.edu.unmsm.fisi.retail.integracion.eventos;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import pe.edu.unmsm.fisi.retail.model.EventoRecibido;
import pe.edu.unmsm.fisi.retail.repository.EventoRecibidoRepository;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integración real (TEO_11: "no mockees lo que estás integrando"): RabbitMQ y PostgreSQL en contenedores,
 * con los exchanges y payloads que publican Ventas (G5) y Seguridad (G7).
 * Cubre los criterios de {@code specs/generales/eventos-asincronos.md} §6 de punta a punta.
 */
@Testcontainers
@org.springframework.test.annotation.DirtiesContext
@SpringBootTest(properties = "retail.outbox.habilitado=false")
@AutoConfigureMockMvc
@ActiveProfiles({"local", "mock"})
@DisplayName("Eventos RabbitMQ de G5 y G7 — integración con broker y base reales")
class EventosRabbitIntegrationTest {

    private static final String VENDEDOR = "bbbbbbbb-0000-0000-0000-000000000001";

    @Container
    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:3.13-management-alpine");

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry registro) {
        // Los exchanges son de G5 y G7: existen antes de que Retail se conecte.
        CachingConnectionFactory conexion = new CachingConnectionFactory(URI.create(RABBIT.getAmqpUrl()));
        RabbitAdmin admin = new RabbitAdmin(conexion);
        admin.declareExchange(new TopicExchange("ventas.eventos", true, false));
        admin.declareExchange(new TopicExchange("seguridad.usuarios", true, false));
        conexion.destroy();

        registro.add("retail.eventos.ventas.url", RABBIT::getAmqpUrl);
        registro.add("retail.eventos.seguridad.url", RABBIT::getAmqpUrl);
        registro.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registro.add("spring.datasource.username", POSTGRES::getUsername);
        registro.add("spring.datasource.password", POSTGRES::getPassword);
        registro.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }

    @Autowired
    private MockMvc mvc;
    @Autowired
    private EventoRecibidoRepository eventos;

    private static void publicar(String exchange, String routingKey, String cuerpo) {
        CachingConnectionFactory conexion = new CachingConnectionFactory(URI.create(RABBIT.getAmqpUrl()));
        try {
            MessageProperties propiedades = new MessageProperties();
            propiedades.setContentType("application/json");
            new RabbitTemplate(conexion).send(exchange, routingKey,
                    new org.springframework.amqp.core.Message(cuerpo.getBytes(StandardCharsets.UTF_8), propiedades));
        } finally {
            conexion.destroy();
        }
    }

    private static void esperar(BooleanSupplier condicion, String descripcion) throws InterruptedException {
        long limite = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (System.nanoTime() < limite) {
            if (condicion.getAsBoolean()) {
                return;
            }
            Thread.sleep(200);
        }
        throw new AssertionError("No ocurrió a tiempo: " + descripcion);
    }

    private static long mensajesEn(String cola) {
        CachingConnectionFactory conexion = new CachingConnectionFactory(URI.create(RABBIT.getAmqpUrl()));
        try {
            var info = new RabbitAdmin(conexion).getQueueInfo(cola);
            return info == null ? -1 : info.getMessageCount();
        } finally {
            conexion.destroy();
        }
    }

    @Test
    @DisplayName("pedido.anulado de G5 llega dos veces: un solo registro y una sola alerta en la torre de control")
    void pedidoAnuladoUnaVez() throws Exception {
        String id = UUID.randomUUID().toString();
        String evento = """
                {"idEvento":"%s","tipo":"pedido.anulado","pedidoId":"PED-2026-00777",
                 "fecha":"%s","datos":{"canal":"RETAIL","total":79.90,"moneda":"PEN","motivo":"Pago rechazado"}}
                """.formatted(id, OffsetDateTime.now(ZoneOffset.UTC));

        publicar("ventas.eventos", "pedido.anulado", evento);
        publicar("ventas.eventos", "pedido.anulado", evento);

        esperar(() -> eventos.existsById(EventoRecibido.clave("VENTAS", id)), "registro del evento");
        esperar(() -> mensajesEn("retail.eventos-pedido.q") == 0, "cola vacía");
        mvc.perform(get("/api/v1/retail/control/pedidos-anulados").with(jwt().jwt(j -> j.subject(VENDEDOR))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.pedidoId == 'PED-2026-00777')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.pedidoId == 'PED-2026-00777')].motivo").value("Pago rechazado"));
        assertThat(eventos.findAll().stream().filter(e -> e.getEventoId().equals(id)).count()).isEqualTo(1);
    }

    @Test
    @DisplayName("Un mensaje que no es JSON termina en la DLQ y la cola sigue procesando")
    void mensajeInvalidoALaDlq() throws Exception {
        long antes = Math.max(0, mensajesEn("retail.eventos-pedido.dlq"));
        String siguiente = UUID.randomUUID().toString();

        publicar("ventas.eventos", "pedido.pagado", "esto no es json");
        publicar("ventas.eventos", "pedido.pagado", """
                {"idEvento":"%s","tipo":"pedido.pagado","pedidoId":"PED-2026-00778",
                 "fecha":"2026-12-10T15:00:00Z","datos":{"canal":"RETAIL"}}
                """.formatted(siguiente));

        esperar(() -> mensajesEn("retail.eventos-pedido.dlq") == antes + 1, "mensaje en la DLQ");
        esperar(() -> eventos.existsById(EventoRecibido.clave("VENTAS", siguiente)), "siguiente mensaje procesado");
    }

    @Test
    @DisplayName("usuario.bloqueado de G7 corta el acceso con 403 USUARIO_BLOQUEADO; el desbloqueo lo devuelve")
    void vendedorBloqueadoYDesbloqueado() throws Exception {
        mvc.perform(get("/api/v1/retail/perfil").with(jwt().jwt(j -> j.subject(VENDEDOR))))
                .andExpect(status().isOk());

        String bloqueo = UUID.randomUUID().toString();
        publicar("seguridad.usuarios", "usuario.bloqueado", """
                {"eventoId":"%s","tipo":"usuario.bloqueado","version":1,"fecha":"%s",
                 "usuarioId":"%s","datos":{"automatico":false,"hasta":null}}
                """.formatted(bloqueo, OffsetDateTime.now(ZoneOffset.UTC), VENDEDOR));
        esperar(() -> eventos.existsById(EventoRecibido.clave("SEGURIDAD", bloqueo)), "bloqueo aplicado");

        mvc.perform(get("/api/v1/retail/perfil").with(jwt().jwt(j -> j.subject(VENDEDOR))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("USUARIO_BLOQUEADO"));

        String desbloqueo = UUID.randomUUID().toString();
        publicar("seguridad.usuarios", "usuario.desbloqueado", """
                {"eventoId":"%s","tipo":"usuario.desbloqueado","version":1,"fecha":"%s",
                 "usuarioId":"%s","datos":{"via":"ADMINISTRADOR"}}
                """.formatted(desbloqueo, OffsetDateTime.now(ZoneOffset.UTC).plusSeconds(1), VENDEDOR));
        esperar(() -> eventos.existsById(EventoRecibido.clave("SEGURIDAD", desbloqueo)), "desbloqueo aplicado");

        mvc.perform(get("/api/v1/retail/perfil").with(jwt().jwt(j -> j.subject(VENDEDOR))))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Broker activo: el health sigue en UP (los brokers no cuentan para el health)")
    void healthNoDependeDelBroker() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
    }
}
