package pe.edu.unmsm.fisi.retail.integracion.eventos;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import pe.edu.unmsm.fisi.retail.model.AccesoUsuario;
import pe.edu.unmsm.fisi.retail.model.EventoRecibido;
import pe.edu.unmsm.fisi.retail.repository.AccesoUsuarioRepository;
import pe.edu.unmsm.fisi.retail.repository.EventoRecibidoRepository;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Criterios de {@code specs/generales/eventos-asincronos.md} §6, sin broker (la lógica de cada mensaje). */
@SpringBootTest(properties = "retail.outbox.habilitado=false")
@ActiveProfiles({"local", "mock"})
class ProcesadoresEventosTest {

    @Autowired
    private ProcesadorEventosVentas ventas;
    @Autowired
    private ProcesadorEventosSeguridad seguridad;
    @Autowired
    private EventoRecibidoRepository eventos;
    @Autowired
    private AccesoUsuarioRepository accesos;

    private static byte[] json(String texto) {
        return texto.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] pedido(String id, String tipo, String canal) {
        return json("""
                {"idEvento":"%s","tipo":"%s","pedidoId":"PED-2026-00110","fecha":"2026-12-10T15:02:07Z",
                 "datos":{"canal":"%s","total":79.90,"moneda":"PEN","motivo":"Pago rechazado","campoNuevo":1}}
                """.formatted(id, tipo, canal));
    }

    private static byte[] usuario(String id, String tipo, UUID usuarioId, String fecha, String datos) {
        return json("""
                {"eventoId":"%s","tipo":"%s","version":1,"fecha":"%s","usuarioId":"%s","datos":%s}
                """.formatted(id, tipo, fecha, usuarioId, datos));
    }

    @Test
    @DisplayName("Evento de Ventas procesado una vez: el duplicado no se vuelve a aplicar")
    void ventasUnaSolaVez() {
        String id = UUID.randomUUID().toString();

        assertThat(ventas.procesar(pedido(id, "pedido.anulado", "RETAIL"))).isEqualTo("procesado");
        assertThat(ventas.procesar(pedido(id, "pedido.anulado", "RETAIL"))).isEqualTo("duplicado");

        EventoRecibido guardado = eventos.findById(EventoRecibido.clave("VENTAS", id)).orElseThrow();
        assertThat(guardado.getEstado()).isEqualTo(EventoRecibido.ESTADO_PROCESADO);
        assertThat(guardado.getReferencia()).isEqualTo("PED-2026-00110");
        assertThat(guardado.getDetalle()).isEqualTo("Pago rechazado");
    }

    @Test
    @DisplayName("Los eventos de otro canal se registran como descartados")
    void otroCanalDescartado() {
        String id = UUID.randomUUID().toString();

        assertThat(ventas.procesar(pedido(id, "pedido.pagado", "WEB"))).isEqualTo("descartado");
        assertThat(eventos.findById(EventoRecibido.clave("VENTAS", id)).orElseThrow().getEstado())
                .isEqualTo(EventoRecibido.ESTADO_DESCARTADO);
    }

    @Test
    @DisplayName("Mensaje inválido: no es JSON o le falta el id → EventoInvalidoException (va a la DLQ)")
    void mensajeInvalido() {
        assertThatThrownBy(() -> ventas.procesar(json("esto no es json"))).isInstanceOf(EventoInvalidoException.class);
        assertThatThrownBy(() -> ventas.procesar(json("{\"tipo\":\"pedido.pagado\"}")))
                .isInstanceOf(EventoInvalidoException.class);
        assertThatThrownBy(() -> seguridad.procesar(json("{\"eventoId\":\"x\",\"tipo\":\"usuario.bloqueado\","
                + "\"fecha\":\"2026-12-10T15:00:00Z\",\"usuarioId\":\"no-uuid\"}")))
                .isInstanceOf(EventoInvalidoException.class);
    }

    @Test
    @DisplayName("Vendedor bloqueado sin fecha de fin: su token deja de servir")
    void bloqueoIndefinido() {
        UUID usuarioId = UUID.randomUUID();

        seguridad.procesar(usuario(UUID.randomUUID().toString(), "usuario.bloqueado", usuarioId,
                "2026-12-10T15:00:00Z", "{\"automatico\":false,\"hasta\":null}"));

        AccesoUsuario acceso = accesos.findById(usuarioId).orElseThrow();
        assertThat(acceso.motivoDeRechazo(Instant.now(), Instant.now())).contains("bloqueada");
    }

    @Test
    @DisplayName("Bloqueo vencido: pasada la fecha 'hasta' ya no se rechaza, aunque no llegue desbloqueado")
    void bloqueoVencido() {
        UUID usuarioId = UUID.randomUUID();

        seguridad.procesar(usuario(UUID.randomUUID().toString(), "usuario.bloqueado", usuarioId,
                "2026-12-10T15:00:00Z", "{\"automatico\":true,\"hasta\":\"2026-12-10T15:15:00Z\"}"));

        AccesoUsuario acceso = accesos.findById(usuarioId).orElseThrow();
        assertThat(acceso.motivoDeRechazo(null, Instant.parse("2026-12-10T15:10:00Z"))).isNotNull();
        assertThat(acceso.motivoDeRechazo(null, Instant.parse("2026-12-10T15:16:00Z"))).isNull();
    }

    @Test
    @DisplayName("Evento desordenado: un bloqueo más viejo que el desbloqueo ya aplicado se descarta")
    void eventoDesordenado() {
        UUID usuarioId = UUID.randomUUID();

        seguridad.procesar(usuario(UUID.randomUUID().toString(), "usuario.desbloqueado", usuarioId,
                "2026-12-10T15:20:00Z", "{\"via\":\"ADMINISTRADOR\"}"));
        String resultado = seguridad.procesar(usuario(UUID.randomUUID().toString(), "usuario.bloqueado", usuarioId,
                "2026-12-10T15:10:00Z", "{\"automatico\":false,\"hasta\":null}"));

        assertThat(resultado).isEqualTo("descartado");
        assertThat(accesos.findById(usuarioId).orElseThrow().motivoDeRechazo(Instant.now(), Instant.now())).isNull();
    }

    @Test
    @DisplayName("roles_cambiados invalida los tokens emitidos antes; desactivado y reactivado se aplican")
    void rolesYBaja() {
        UUID usuarioId = UUID.randomUUID();
        OffsetDateTime cambio = OffsetDateTime.of(2026, 12, 10, 15, 30, 0, 0, ZoneOffset.UTC);

        seguridad.procesar(usuario(UUID.randomUUID().toString(), "usuario.roles_cambiados", usuarioId,
                cambio.toString(), "{\"roles\":[\"VENDEDOR\"]}"));
        AccesoUsuario acceso = accesos.findById(usuarioId).orElseThrow();
        assertThat(acceso.motivoDeRechazo(cambio.minusMinutes(5).toInstant(), cambio.toInstant())).isNotNull();
        assertThat(acceso.motivoDeRechazo(cambio.plusMinutes(1).toInstant(), cambio.toInstant())).isNull();

        seguridad.procesar(usuario(UUID.randomUUID().toString(), "usuario.desactivado", usuarioId,
                cambio.plusMinutes(2).toString(), "{}"));
        assertThat(accesos.findById(usuarioId).orElseThrow().motivoDeRechazo(cambio.plusMinutes(3).toInstant(),
                cambio.toInstant())).contains("baja");

        seguridad.procesar(usuario(UUID.randomUUID().toString(), "usuario.reactivado", usuarioId,
                cambio.plusMinutes(4).toString(), "{\"roles\":[\"VENDEDOR\"]}"));
        assertThat(accesos.findById(usuarioId).orElseThrow().motivoDeRechazo(cambio.plusMinutes(5).toInstant(),
                cambio.toInstant())).isNull();
    }

    @Test
    @DisplayName("Tipos que no cambian el acceso (alta, atributos) se descartan sin crear registros de acceso")
    void tiposIgnorados() {
        UUID usuarioId = UUID.randomUUID();

        assertThat(seguridad.procesar(usuario(UUID.randomUUID().toString(), "usuario.atributos_actualizados",
                usuarioId, "2026-12-10T15:00:00Z", "{\"campos\":[\"celular\"]}"))).isEqualTo("descartado");
        assertThat(accesos.findById(usuarioId)).isEmpty();
    }
}
