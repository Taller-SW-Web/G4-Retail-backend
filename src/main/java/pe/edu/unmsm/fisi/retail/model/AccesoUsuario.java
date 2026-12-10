package pe.edu.unmsm.fisi.retail.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Estado de acceso de un usuario según los eventos de Seguridad (G7) ({@code eventos-asincronos.md} §5.2).
 *
 * <p>Es una tabla propia: no se toca {@code RET_PERSONAL_TIENDA.activo}, que administra la tienda.</p>
 */
@Entity
@Table(name = "RET_ACCESO_USUARIO")
@Getter
@Setter
@NoArgsConstructor
public class AccesoUsuario {

    @Id
    @Column(name = "usuario_id")
    private UUID usuarioId;

    @Column(name = "bloqueado", nullable = false)
    private boolean bloqueado;

    /** Fin del bloqueo; {@code null} con {@code bloqueado = true} significa indefinido. */
    @Column(name = "bloqueado_hasta")
    private OffsetDateTime bloqueadoHasta;

    @Column(name = "desactivado", nullable = false)
    private boolean desactivado;

    /** Los tokens emitidos antes de esta fecha ya no sirven ({@code usuario.roles_cambiados}). */
    @Column(name = "tokens_validos_desde")
    private OffsetDateTime tokensValidosDesde;

    /** {@code fecha} del último evento aplicado: descarta los que llegan desordenados. */
    @Column(name = "ultimo_evento_en", nullable = false)
    private OffsetDateTime ultimoEventoEn;

    @Column(name = "actualizado_en", nullable = false)
    private OffsetDateTime actualizadoEn;

    public AccesoUsuario(UUID usuarioId) {
        this.usuarioId = usuarioId;
    }

    /**
     * Motivo por el que el token ya no debe aceptarse, o {@code null} si puede pasar.
     *
     * @param emitidoEn {@code iat} del token; {@code null} si no lo trae
     */
    public String motivoDeRechazo(Instant emitidoEn, Instant ahora) {
        if (desactivado) {
            return "La cuenta fue dada de baja en Seguridad";
        }
        if (bloqueado && (bloqueadoHasta == null || bloqueadoHasta.toInstant().isAfter(ahora))) {
            return "La cuenta está bloqueada en Seguridad";
        }
        if (tokensValidosDesde != null && (emitidoEn == null || emitidoEn.isBefore(tokensValidosDesde.toInstant()))) {
            return "Los roles cambiaron después de emitir este token; inicie sesión de nuevo";
        }
        return null;
    }
}
