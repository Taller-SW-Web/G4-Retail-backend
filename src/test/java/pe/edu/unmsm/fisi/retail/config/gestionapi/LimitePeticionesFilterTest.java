package pe.edu.unmsm.fisi.retail.config.gestionapi;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * SEG-4 de {@code specs/generales/seguridad.md}: el límite sin sesión no se evade cambiando
 * {@code X-Forwarded-For}, porque esa cabecera la escribe el propio cliente.
 */
class LimitePeticionesFilterTest {

    private static final String RUTA = "/actuator/health";

    @AfterEach
    void limpiarContexto() {
        SecurityContextHolder.clearContext();
    }

    private static LimitePeticionesFilter filtro(String cabeceraIp) {
        StaticListableBeanFactory fabrica = new StaticListableBeanFactory();
        fabrica.addBean("reloj", Clock.systemUTC());
        return new LimitePeticionesFilter(true, 120, cabeceraIp, fabrica.getBeanProvider(Clock.class),
                new ObjectMapper());
    }

    private static int llamar(LimitePeticionesFilter filtro, String xff, String ipProxy) throws Exception {
        MockHttpServletRequest peticion = new MockHttpServletRequest("GET", RUTA);
        peticion.setRemoteAddr("10.10.10.10");
        if (xff != null) {
            peticion.addHeader("X-Forwarded-For", xff);
        }
        if (ipProxy != null) {
            peticion.addHeader("X-Real-IP", ipProxy);
        }
        MockHttpServletResponse respuesta = new MockHttpServletResponse();
        filtro.doFilter(peticion, respuesta, new MockFilterChain());
        return respuesta.getStatus();
    }

    @Test
    @DisplayName("SEG-4: 130 peticiones con un X-Forwarded-For distinto cada una reciben 429 desde la 121")
    void xffFalsificadoNoEvadeElLimite() throws Exception {
        LimitePeticionesFilter filtro = filtro("X-Real-IP");
        int rechazadas = 0;
        int primeraRechazada = -1;
        for (int i = 1; i <= 130; i++) {
            int estado = llamar(filtro, "203.0.113." + i, "198.51.100.7");
            if (estado == 429) {
                rechazadas++;
                if (primeraRechazada < 0) {
                    primeraRechazada = i;
                }
            }
        }
        assertThat(primeraRechazada).isEqualTo(121);
        assertThat(rechazadas).isEqualTo(10);
    }

    @Test
    @DisplayName("Sin cabecera del proxy cuenta por la IP de la conexión, nunca por X-Forwarded-For")
    void sinCabeceraDelProxyUsaLaConexion() throws Exception {
        LimitePeticionesFilter filtro = filtro("");
        int ultima = 0;
        for (int i = 1; i <= 121; i++) {
            ultima = llamar(filtro, "203.0.113." + i, null);
        }
        assertThat(ultima).isEqualTo(429);
    }

    @Test
    @DisplayName("Clientes distintos según el proxy tienen ventanas distintas")
    void clientesDistintosNoSeMezclan() throws Exception {
        LimitePeticionesFilter filtro = filtro("X-Real-IP");
        for (int i = 0; i < 120; i++) {
            llamar(filtro, null, "198.51.100.1");
        }
        assertThat(llamar(filtro, null, "198.51.100.1")).isEqualTo(429);
        assertThat(llamar(filtro, null, "198.51.100.2")).isEqualTo(200);
    }
}
