package pe.edu.unmsm.fisi.retail.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import pe.edu.unmsm.fisi.retail.client.dto.VentasCrearPedidoRequest;
import pe.edu.unmsm.fisi.retail.dto.VentaRequest;
import pe.edu.unmsm.fisi.retail.integracion.productos.ProductosPort;
import pe.edu.unmsm.fisi.retail.integracion.productos.dto.PaginaProductos;
import pe.edu.unmsm.fisi.retail.integracion.productos.dto.ProductoComercial;
import pe.edu.unmsm.fisi.retail.integracion.productos.dto.VarianteComercial;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Contrato §5.5 v0.6.1: el pedido lleva el productoId de G6 para que Marketplace permita la recompra. */
@DisplayName("Id de producto en el pedido enviado a Ventas")
class ProductoIdEnPedidoTest {

    private static final String PRODUCTO = "32a4172c-81b2-4643-8d0f-ae66f627f2ef";
    private static final String SKU = "PUM-703441-04-BLA-M";

    private final ProductosPort productos = mock(ProductosPort.class);
    private VentaService servicio;

    @BeforeEach
    void preparar() {
        when(productos.productosDeSkus(any())).thenCallRealMethod();
        when(productos.variantesDe(any())).thenCallRealMethod();
        servicio = new VentaService(null, null, null, null, productos, null, null, null, null, null, true, null);
    }

    private String productoIdEnviado() {
        VentaRequest venta = new VentaRequest("POS-01", "turno-1", null,
                List.of(new VentaRequest.ItemVentaDto(SKU, 1, new BigDecimal("39.90"))),
                new VentaRequest.PagoDto("EFECTIVO", new BigDecimal("39.90"), null, null),
                new VentaRequest.ComprobanteDto("BOLETA", null, null), false, null, null);
        VentasCrearPedidoRequest pedido = servicio.armarPedidoVentasRequest(
                venta, new BigDecimal("39.90"), OffsetDateTime.now(), "TIENDA-MIRAFLORES");
        return pedido.items().getFirst().productoId();
    }

    private static PaginaProductos pagina(int numero, long total, String id) {
        ProductoComercial producto = mock(ProductoComercial.class);
        when(producto.productId()).thenReturn(id);
        return new PaginaProductos(List.of(producto), numero, 100, total);
    }

    @Test
    @DisplayName("Envía el id de G6 del producto al que pertenece el SKU")
    void enviaElIdDeProductos() {
        PaginaProductos unica = pagina(1, 1, PRODUCTO);
        when(productos.listarProductos(any())).thenReturn(unica);
        when(productos.listarVariantes(PRODUCTO)).thenReturn(List.of(new VarianteComercial("v", SKU, null, null, null)));

        assertThat(productoIdEnviado()).isEqualTo(PRODUCTO);
    }

    @Test
    @DisplayName("Lo encuentra aunque el producto esté después de los primeros 100")
    void recorreLasPaginas() {
        PaginaProductos primera = pagina(1, 101, "otro");
        PaginaProductos segunda = pagina(2, 101, PRODUCTO);
        when(productos.listarProductos(argThat(f -> f != null && f.pagina() == 1))).thenReturn(primera);
        when(productos.listarProductos(argThat(f -> f != null && f.pagina() == 2))).thenReturn(segunda);
        when(productos.listarVariantes("otro")).thenReturn(List.of());
        when(productos.listarVariantes(PRODUCTO)).thenReturn(List.of(new VarianteComercial("v", SKU, null, null, null)));

        assertThat(productoIdEnviado()).isEqualTo(PRODUCTO);
    }

    @Test
    @DisplayName("Si Productos falla, el cobro sigue con el identificador de respaldo")
    void siProductosFallaNoImpideElCobro() {
        when(productos.listarProductos(any())).thenThrow(new IllegalStateException("G6 caído"));

        assertThat(productoIdEnviado()).isEqualTo("PROD-" + SKU);
        Mockito.verify(productos).listarProductos(any());
    }
}
