package pe.edu.unmsm.fisi.retail.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * Evento recibido por RabbitMQ ({@code specs/generales/eventos-asincronos.md} §4).
 *
 * <p>La clave es {@code origen:eventoId}: insertar dos veces el mismo evento choca con la clave primaria,
 * y así un mensaje repetido no vuelve a aplicar su efecto (entrega al menos una vez).</p>
 */
@Entity
@Table(name = "RET_EVENTO_RECIBIDO", indexes = {
        @Index(name = "ix_evento_recibido_consulta", columnList = "origen, tipo, recibido_en")
})
@Getter
@Setter
@NoArgsConstructor
public class EventoRecibido {

    public static final String ESTADO_PROCESADO = "PROCESADO";
    public static final String ESTADO_DESCARTADO = "DESCARTADO";

    @Id
    @Column(name = "id", length = 150)
    private String id;

    /** {@code VENTAS} o {@code SEGURIDAD}. */
    @Column(name = "origen", nullable = false, length = 20)
    private String origen;

    @Column(name = "evento_id", nullable = false, length = 100)
    private String eventoId;

    @Column(name = "tipo", nullable = false, length = 60)
    private String tipo;

    /** {@code pedidoId} (Ventas) o {@code usuarioId} (Seguridad). */
    @Column(name = "referencia", length = 100)
    private String referencia;

    /** Dato breve para mostrar (p. ej. el motivo de la anulación). Sin datos personales. */
    @Column(name = "detalle", length = 300)
    private String detalle;

    @Column(name = "estado", nullable = false, length = 20)
    private String estado;

    @Column(name = "fecha_evento", nullable = false)
    private OffsetDateTime fechaEvento;

    @Column(name = "recibido_en", nullable = false)
    private OffsetDateTime recibidoEn;

    public static String clave(String origen, String eventoId) {
        return origen + ":" + eventoId;
    }
}
