package pe.edu.unmsm.fisi.retail.integracion.seguridad;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.http.HttpStatus;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Contrato §4.1: el JWKS y el token de G7 van por su APIM con la clave de suscripción,
 * y la clave solo se envía a hosts {@code *.azure-api.net}.
 */
class ClaveApimG7Test {

    private static final ClientHttpRequestExecution EJECUCION =
            (peticion, cuerpo) -> new MockClientHttpResponse(new byte[0], HttpStatus.OK);

    private static MockClientHttpRequest peticion(String url) {
        return new MockClientHttpRequest(HttpMethod.GET, URI.create(url));
    }

    @Test
    void agregaLaClaveCuandoLaPeticionVaAlApimDeG7() throws Exception {
        MockClientHttpRequest req = peticion("https://g7-seguridad-apim.azure-api.net/seguridad/v1/auth/token");

        ClientHttpResponse r = new ClaveApimG7("clave-de-prueba").intercept(req, new byte[0], EJECUCION);

        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(req.getHeaders().getFirst(ClaveApimG7.ENCABEZADO)).isEqualTo("clave-de-prueba");
    }

    @Test
    void noEnviaLaClaveAOtroHost() throws Exception {
        MockClientHttpRequest req = peticion("https://g7-auth-service.onrender.com/api/v1/auth/token");

        new ClaveApimG7("clave-de-prueba").intercept(req, new byte[0], EJECUCION);

        assertThat(req.getHeaders().containsKey(ClaveApimG7.ENCABEZADO)).isFalse();
    }

    @Test
    void sinClaveConfiguradaNoAgregaNada() throws Exception {
        MockClientHttpRequest req = peticion("https://g7-seguridad-apim.azure-api.net/seguridad/v1/auth/token");

        new ClaveApimG7("  ").intercept(req, new byte[0], EJECUCION);

        assertThat(req.getHeaders().containsKey(ClaveApimG7.ENCABEZADO)).isFalse();
    }
}
