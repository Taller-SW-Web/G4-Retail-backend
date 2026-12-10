package pe.edu.unmsm.fisi.retail.integracion.eventos;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;

/** Lectura tolerante del JSON de un evento: campos desconocidos se ignoran; faltantes obligatorios → DLQ. */
final class LectorEvento {

    private LectorEvento() {
    }

    static JsonNode leer(ObjectMapper mapper, byte[] cuerpo) {
        try {
            JsonNode nodo = mapper.readTree(cuerpo);
            if (nodo == null || !nodo.isObject()) {
                throw new EventoInvalidoException("El mensaje no es un objeto JSON");
            }
            return nodo;
        } catch (IOException e) {
            throw new EventoInvalidoException("El mensaje no es JSON válido");
        }
    }

    static String texto(JsonNode nodo, String campo) {
        JsonNode valor = nodo.path(campo);
        if (valor.isMissingNode() || valor.isNull() || valor.asText().isBlank()) {
            throw new EventoInvalidoException("Falta el campo obligatorio '" + campo + "'");
        }
        return valor.asText();
    }

    static String textoOpcional(JsonNode nodo, String campo) {
        JsonNode valor = nodo.path(campo);
        return valor.isMissingNode() || valor.isNull() ? null : valor.asText();
    }

    static OffsetDateTime fecha(JsonNode nodo, String campo) {
        try {
            return OffsetDateTime.parse(texto(nodo, campo));
        } catch (DateTimeParseException e) {
            throw new EventoInvalidoException("El campo '" + campo + "' no es una fecha ISO-8601");
        }
    }

    static OffsetDateTime fechaOpcional(JsonNode nodo, String campo) {
        String valor = textoOpcional(nodo, campo);
        if (valor == null || valor.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(valor);
        } catch (DateTimeParseException e) {
            throw new EventoInvalidoException("El campo '" + campo + "' no es una fecha ISO-8601");
        }
    }

    static String recortar(String valor, int maximo) {
        if (valor == null) {
            return null;
        }
        return valor.length() > maximo ? valor.substring(0, maximo) : valor;
    }
}
