package pe.edu.unmsm.fisi.retail.config.gestionapi;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

/** SEG-7 de {@code specs/generales/seguridad.md}: con la pasarela activa, solo entra lo que llega por el APIM. */
class PasarelaFilterTest {

    private static MockHttpServletResponse llamar(String secreto, String ruta, String cabecera) throws Exception {
        MockHttpServletRequest peticion = new MockHttpServletRequest("GET", ruta);
        if (cabecera != null) {
            peticion.addHeader(PasarelaFilter.ENCABEZADO, cabecera);
        }
        MockHttpServletResponse respuesta = new MockHttpServletResponse();
        new PasarelaFilter(secreto, new ObjectMapper()).doFilter(peticion, respuesta, new MockFilterChain());
        return respuesta;
    }

    @Test
    @DisplayName("SEG-7: sin la cabecera del APIM responde 403 PASARELA_REQUERIDA")
    void sinCabeceraRechaza() throws Exception {
        MockHttpServletResponse respuesta = llamar("s3cr3t0", "/api/v1/retail/perfil", null);

        assertThat(respuesta.getStatus()).isEqualTo(403);
        assertThat(respuesta.getContentAsString()).contains("PASARELA_REQUERIDA");
    }

    @Test
    @DisplayName("SEG-7: con un secreto incorrecto también responde 403")
    void secretoIncorrectoRechaza() throws Exception {
        assertThat(llamar("s3cr3t0", "/api/v1/retail/perfil", "otro").getStatus()).isEqualTo(403);
    }

    @Test
    @DisplayName("SEG-7: con el secreto correcto deja pasar")
    void secretoCorrectoPasa() throws Exception {
        assertThat(llamar("s3cr3t0", "/api/v1/retail/perfil", "s3cr3t0").getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("SEG-7: los health siguen respondiendo aunque falte la cabecera")
    void healthExento() throws Exception {
        assertThat(llamar("s3cr3t0", "/api/v1/retail/health", null).getStatus()).isEqualTo(200);
        assertThat(llamar("s3cr3t0", "/actuator/health", null).getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("Sin secreto configurado el filtro no hace nada (desactivado por defecto)")
    void desactivadoPorDefecto() throws Exception {
        assertThat(llamar("", "/api/v1/retail/perfil", null).getStatus()).isEqualTo(200);
    }
}
