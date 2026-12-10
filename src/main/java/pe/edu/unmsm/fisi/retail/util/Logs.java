package pe.edu.unmsm.fisi.retail.util;

/**
 * Saneamiento de valores antes de escribirlos en el log (OWASP A09, SEG-5 de {@code seguridad.md}).
 *
 * <p>Un valor que viene del cliente o de otro módulo puede traer saltos de línea y fabricar líneas de
 * log falsas ("inyección en logs"). Aquí se escapan {@code \r} y {@code \n} y se reemplaza cualquier otro
 * carácter de control, de modo que cada evento ocupa siempre una sola línea y se lee tal como llegó.</p>
 */
public final class Logs {

    /** Largo máximo de un valor en el log: evita que un parámetro enorme inunde el registro. */
    static final int LARGO_MAXIMO = 500;

    private Logs() {
    }

    /** Texto apto para el log, o {@code null} si el valor es {@code null}. */
    public static String seguro(Object valor) {
        if (valor == null) {
            return null;
        }
        String texto = String.valueOf(valor)
                .replace("\r", "\\r")
                .replace("\n", "\\n")
                .replaceAll("\\p{Cntrl}", "?");
        return texto.length() > LARGO_MAXIMO ? texto.substring(0, LARGO_MAXIMO) + "…" : texto;
    }
}
