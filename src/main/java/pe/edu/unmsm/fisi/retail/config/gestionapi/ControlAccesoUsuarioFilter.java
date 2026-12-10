package pe.edu.unmsm.fisi.retail.config.gestionapi;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import pe.edu.unmsm.fisi.retail.config.observabilidad.MetricasRetail;
import pe.edu.unmsm.fisi.retail.integracion.eventos.ConsumidoresEventos;
import pe.edu.unmsm.fisi.retail.repository.AccesoUsuarioRepository;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Corta el acceso de un usuario que Seguridad (G7) bloqueó, desactivó o cuyos roles cambiaron, aunque su
 * token siga vigente (SEG-8 de {@code seguridad.md}, {@code eventos-asincronos.md} §5.2).
 *
 * <p>Corre después de la cadena de seguridad, cuando el JWT ya está validado. Solo consulta la base si el
 * consumidor de eventos de Seguridad está activo; sin él, no hace nada.</p>
 */
@Component
public class ControlAccesoUsuarioFilter extends OncePerRequestFilter {

    public static final String CODIGO = "USUARIO_BLOQUEADO";

    private final ObjectProvider<AccesoUsuarioRepository> accesos;
    private final ObjectProvider<ConsumidoresEventos> consumidores;
    private final ObjectMapper mapper;
    private final Clock reloj;

    /**
     * Dependencias perezosas: en las pruebas de un solo controlador ({@code @WebMvcTest}) no existen el
     * repositorio ni los consumidores, y entonces el filtro simplemente no actúa.
     */
    public ControlAccesoUsuarioFilter(ObjectProvider<AccesoUsuarioRepository> accesos,
                                      ObjectProvider<ConsumidoresEventos> consumidores,
                                      ObjectMapper mapper, ObjectProvider<Clock> reloj) {
        this.accesos = accesos;
        this.consumidores = consumidores;
        this.mapper = mapper;
        this.reloj = reloj.getIfAvailable(Clock::systemUTC);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest peticion) {
        ConsumidoresEventos activos = consumidores.getIfAvailable();
        return activos == null || !activos.activo("seguridad") || accesos.getIfAvailable() == null;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest peticion, HttpServletResponse respuesta, FilterChain cadena)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof Jwt jwt) {
            UUID usuarioId = uuid(jwt.getSubject());
            if (usuarioId != null) {
                String motivo = accesos.getObject().findById(usuarioId)
                        .map(a -> a.motivoDeRechazo(jwt.getIssuedAt(), reloj.instant()))
                        .orElse(null);
                if (motivo != null) {
                    MetricasRetail.rechazoSeguridad("usuario_bloqueado");
                    escribir403(peticion, respuesta, motivo);
                    return;
                }
            }
        }
        cadena.doFilter(peticion, respuesta);
    }

    private static UUID uuid(String valor) {
        try {
            return valor == null ? null : UUID.fromString(valor);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private void escribir403(HttpServletRequest peticion, HttpServletResponse respuesta, String motivo)
            throws IOException {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, motivo);
        problema.setType(URI.create("https://retail.g4/problemas/usuario-bloqueado"));
        problema.setTitle("Acceso revocado por Seguridad");
        problema.setInstance(URI.create(peticion.getRequestURI()));
        problema.setProperty("code", CODIGO);
        problema.setProperty("correlationId", Correlacion.de(peticion));
        problema.setProperty("timestamp", OffsetDateTime.now(reloj).toString());
        respuesta.setStatus(HttpStatus.FORBIDDEN.value());
        respuesta.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        respuesta.setCharacterEncoding(StandardCharsets.UTF_8.name());
        mapper.writeValue(respuesta.getOutputStream(), problema);
    }
}
