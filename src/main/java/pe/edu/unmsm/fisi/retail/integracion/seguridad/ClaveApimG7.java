package pe.edu.unmsm.fisi.retail.integracion.seguridad;

import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;

/**
 * Agrega la clave de suscripción del APIM de Seguridad (G7) a las llamadas que van a Azure API Management
 * (contrato §4.1). La clave viene de {@code G7_APIM_KEY} y solo se envía a hosts {@code *.azure-api.net}:
 * si una URL sigue apuntando a Render, la clave no sale.
 */
public final class ClaveApimG7 implements ClientHttpRequestInterceptor {

    /** Encabezado de suscripción de Azure API Management. */
    public static final String ENCABEZADO = "Ocp-Apim-Subscription-Key";

    private static final String SUFIJO_APIM = ".azure-api.net";

    private final String clave;

    public ClaveApimG7(String clave) {
        this.clave = clave == null ? "" : clave.trim();
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest peticion, byte[] cuerpo, ClientHttpRequestExecution ejecucion)
            throws IOException {
        String host = peticion.getURI().getHost();
        if (!clave.isEmpty() && host != null && host.endsWith(SUFIJO_APIM)) {
            peticion.getHeaders().set(ENCABEZADO, clave);
        }
        return ejecucion.execute(peticion, cuerpo);
    }
}
