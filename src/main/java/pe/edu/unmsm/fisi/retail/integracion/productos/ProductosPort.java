package pe.edu.unmsm.fisi.retail.integracion.productos;

import pe.edu.unmsm.fisi.retail.integracion.productos.dto.DisponibilidadComercial;
import pe.edu.unmsm.fisi.retail.integracion.productos.dto.FiltroCatalogo;
import pe.edu.unmsm.fisi.retail.integracion.productos.dto.PaginaProductos;
import pe.edu.unmsm.fisi.retail.integracion.productos.dto.Precio;
import pe.edu.unmsm.fisi.retail.integracion.productos.dto.ProductoComercial;
import pe.edu.unmsm.fisi.retail.integracion.productos.dto.VarianteComercial;
import org.slf4j.LoggerFactory;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Puerto hacia el modulo Productos y Ofertas (G6).
 *
 * <p>Las firmas reproducen el OpenAPI que publica G6 en
 * {@code G6-Productos-Ofertas-docs/contratos/http/openapi.yaml}. Hay dos implementaciones
 * intercambiables por perfil de Spring: el mock de la Semana 8 y el adaptador HTTP real. Pasar de
 * una a otra debe ser solo configuracion (seccion 6 del contrato de API v0.4).</p>
 *
 * <p><strong>Retail solo lee.</strong> Las operaciones de inventario que modifican saldos estan
 * prohibidas para este modulo: el stock lo orquesta Ventas (G4-P0-01 y G4-P0-05).</p>
 */
public interface ProductosPort {

    /**
     * Catalogo comercial paginado.
     *
     * <p>G6: {@code GET /productos}. Ojo: su paginacion empieza en <strong>1</strong>, mientras que
     * el contrato de Retail expone {@code page} empezando en 0; la conversion se hace aqui.</p>
     */
    PaginaProductos listarProductos(FiltroCatalogo filtro);

    /**
     * Variantes vendibles de un producto, que es de donde salen talla, color y SKU.
     *
     * <p>G6: {@code GET /productos/{productoId}/variantes}. Son una llamada aparte del catalogo.</p>
     */
    List<VarianteComercial> listarVariantes(String productoId);

    /**
     * Traduce un codigo de barras a un SKU vendible.
     *
     * <p>G6: {@code POST /productos/codigos-barras/resolver}, que recibe {@code codigo_barras} y
     * responde <strong>solo el sku</strong>. No se debe asumir que el codigo de barras es el SKU.</p>
     *
     * @return el SKU, o vacio si el codigo no corresponde a ningun producto
     */
    Optional<String> resolverCodigoBarras(String codigoBarras);

    /**
     * Precio vigente de un SKU.
     *
     * <p>G6: {@code GET /precios/skus/{sku}}. El catalogo no trae precios, por eso la pantalla de
     * venta necesita esta segunda llamada.</p>
     */
    Optional<Precio> consultarPrecio(String sku);

    /**
     * Precios vigentes de varios SKU, por SKU; el que no tiene precio no aparece. El adaptador real
     * los pide en lote ({@code GET /precios?skus=}, hasta 100 por llamada); esta versión, uno por uno.
     */
    default Map<String, Precio> preciosDe(List<String> skus) {
        Map<String, Precio> resultado = new java.util.LinkedHashMap<>();
        for (String sku : skus) {
            if (!resultado.containsKey(sku)) {
                consultarPrecio(sku).ifPresent(precio -> resultado.put(sku, precio));
            }
        }
        return resultado;
    }

    /**
     * Disponibilidad comercial, sin cantidades.
     *
     * <p>G6: {@code GET /inventario/disponibilidad}. Productos no expone saldos a los canales
     * (X-P0-03), asi que esto devuelve un estado, nunca un numero de unidades.</p>
     */
    List<DisponibilidadComercial> consultarDisponibilidad(List<String> skus);

    /**
     * Nombre de cada marca por su {@code marca_id} (G6: {@code GET /marcas}). Vacío si la fuente no publica
     * nombres o no responde: el catálogo muestra entonces el id.
     */
    /**
     * Variantes de varios productos, por id de producto y en el mismo orden. El adaptador real las
     * pide en paralelo; esta versión, una tras otra.
     */
    default Map<String, List<VarianteComercial>> variantesDe(List<String> productoIds) {
        Map<String, List<VarianteComercial>> resultado = new java.util.LinkedHashMap<>();
        for (String id : productoIds) {
            resultado.computeIfAbsent(id, this::listarVariantes);
        }
        return resultado;
    }

    /**
     * Id de producto de cada SKU para los pedidos que se envían a Ventas (contrato §5.5). Marketplace lo
     * usa en la recompra. G6 no publica una búsqueda de SKU a producto, así que se recorre el catálogo
     * (en caché). El SKU que no se encuentra no aparece; si G6 falla, se devuelve lo hallado hasta ahí,
     * porque este dato nunca debe impedir un cobro.
     */
    default Map<String, String> productosDeSkus(Collection<String> skus) {
        Set<String> pendientes = new HashSet<>(skus);
        Map<String, String> resultado = new HashMap<>();
        try {
            PaginaProductos pagina;
            int numero = 1;
            do {
                pagina = listarProductos(new FiltroCatalogo(null, null, null, numero, 100));
                variantesDe(pagina.items().stream().map(ProductoComercial::productId).toList())
                        .forEach((productoId, variantes) -> variantes.stream()
                                .map(VarianteComercial::sku)
                                .filter(pendientes::remove)
                                .forEach(sku -> resultado.put(sku, productoId)));
            } while (!pendientes.isEmpty() && !pagina.items().isEmpty() && numero++ * 100L < pagina.total());
        } catch (RuntimeException e) {
            LoggerFactory.getLogger(ProductosPort.class)
                    .warn("Sin el id de producto de {} para el pedido: {}", pendientes, e.getMessage());
        }
        return resultado;
    }

    default Map<String, String> nombresDeMarcas() {
        return Map.of();
    }

    /** Nombre de cada categoría por su {@code categoria_id} (G6: {@code GET /categorias}). */
    default Map<String, String> nombresDeCategorias() {
        return Map.of();
    }
}
