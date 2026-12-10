package pe.edu.unmsm.fisi.retail.config.gestionapi;

import pe.edu.unmsm.fisi.retail.config.observabilidad.MetricasRetail;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Exige que las peticiones lleguen por el API Management de Retail (SEG-7 de {@code seguridad.md},
 * contrato v0.6.0 §2.8).
 *
 * <p>El APIM agrega {@code X-Retail-Pasarela} con un secreto que solo conocen él y el backend. Con
 * {@code RETAIL_PASARELA_SECRETO} definido, una petición que llegue directo a Railway sin esa cabecera
 * recibe {@code 403 PASARELA_REQUERIDA}: así nadie se salta la clave, el límite ni las métricas del APIM.
 * Sin la variable, el filtro no hace nada. Los health quedan fuera, porque los consultan el monitoreo y
 * el heartbeat del POS.</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class PasarelaFilter extends OncePerRequestFilter {

    public static final String ENCABEZADO = "X-Retail-Pasarela";
    public static final String CODIGO = "PASARELA_REQUERIDA";
    private static final List<String> RUTAS_EXENTAS = List.of("/api/v1/retail/health", "/actuator/health");

    private final byte[] secreto;
    private final ObjectMapper mapper;

    public PasarelaFilter(@Value("${retail.api.pasarela.secreto:}") String secreto, ObjectMapper mapper) {
        this.secreto = secreto == null ? new byte[0] : secreto.trim().getBytes(StandardCharsets.UTF_8);
        this.mapper = mapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest peticion) {
        String ruta = peticion.getRequestURI();
        return secreto.length == 0
                || "OPTIONS".equalsIgnoreCase(peticion.getMethod())
                || RUTAS_EXENTAS.stream().anyMatch(ruta::startsWith);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest peticion, HttpServletResponse respuesta, FilterChain cadena)
            throws ServletException, IOException {
        String recibido = peticion.getHeader(ENCABEZADO);
        // Comparación en tiempo constante: no revela por cuánto se acercó un intento.
        if (recibido != null && MessageDigest.isEqual(secreto, recibido.getBytes(StandardCharsets.UTF_8))) {
            cadena.doFilter(peticion, respuesta);
            return;
        }
        MetricasRetail.rechazoSeguridad("pasarela");
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN,
                "La API de Retail solo se consume a través de su API Management");
        problema.setType(URI.create("https://retail.g4/problemas/pasarela-requerida"));
        problema.setTitle("Pasarela requerida");
        problema.setInstance(URI.create(peticion.getRequestURI()));
        problema.setProperty("code", CODIGO);
        problema.setProperty("correlationId", Correlacion.de(peticion));
        problema.setProperty("timestamp", OffsetDateTime.now().toString());
        respuesta.setStatus(HttpStatus.FORBIDDEN.value());
        respuesta.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        respuesta.setCharacterEncoding(StandardCharsets.UTF_8.name());
        mapper.writeValue(respuesta.getOutputStream(), problema);
    }
}
