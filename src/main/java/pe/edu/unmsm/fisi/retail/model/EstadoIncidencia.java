package pe.edu.unmsm.fisi.retail.model;

import java.util.List;

/**
 * Estado local de una incidencia de inventario (columna {@code estado_cuarentena}, contrato §5.12).
 *
 * <ul>
 *   <li>{@link #PENDIENTE_REPORTE}: recién registrada; Inventory (G6) todavía no la aceptó y el outbox
 *   la reintenta.</li>
 *   <li>{@link #EN_CUARENTENA}: Inventory la aceptó; puede entrar en un acta de merma (RF-34).</li>
 *   <li>{@link #RECHAZADA_INVENTARIO}: Inventory rechazó el reporte de forma definitiva (CA-RF33-05). La prenda
 *   sigue bloqueada y no entra en un acta; se regulariza a mano con G6.</li>
 *   <li>{@link #DERIVADO_ALMACEN} y {@link #BAJA_DEFINITIVA}: liquidada por un acta.</li>
 * </ul>
 *
 * <p>La <strong>cuarentena activa</strong>, la que bloquea la venta en el POS (RF-33), son
 * {@code PENDIENTE_REPORTE}, {@code EN_CUARENTENA} y {@code RECHAZADA_INVENTARIO}.</p>
 */
public enum EstadoIncidencia {
    PENDIENTE_REPORTE,
    EN_CUARENTENA,
    RECHAZADA_INVENTARIO,
    DERIVADO_ALMACEN,
    BAJA_DEFINITIVA;

    /** Estados que bloquean la venta del SKU en la tienda (RF-33). */
    public static final List<EstadoIncidencia> CUARENTENA_ACTIVA = List.of(PENDIENTE_REPORTE, EN_CUARENTENA, RECHAZADA_INVENTARIO);

    public boolean bloqueaVenta() {
        return CUARENTENA_ACTIVA.contains(this);
    }
}
