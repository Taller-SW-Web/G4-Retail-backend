package pe.edu.unmsm.fisi.retail.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** SEG-5 de {@code specs/generales/seguridad.md}: ningún valor externo rompe la línea del log. */
class LogsTest {

    @Test
    @DisplayName("SEG-5: escapa los saltos de línea para que no se pueda fabricar una línea de log falsa")
    void escapaSaltosDeLinea() {
        String ataque = "B001-1\r\n2026-12-10 INFO venta aprobada";

        String seguro = Logs.seguro(ataque);

        assertThat(seguro).doesNotContain("\r", "\n")
                .isEqualTo("B001-1\\r\\n2026-12-10 INFO venta aprobada");
    }

    @Test
    @DisplayName("Reemplaza otros caracteres de control y respeta el texto normal")
    void reemplazaControles() {
        assertThat(Logs.seguro("PED-2026-00101\u0007\u001b[31m")).isEqualTo("PED-2026-00101??[31m");
        assertThat(Logs.seguro("Camiseta Selección 2026")).isEqualTo("Camiseta Selección 2026");
    }

    @Test
    @DisplayName("Recorta los valores demasiado largos y deja pasar null")
    void recortaYNulo() {
        assertThat(Logs.seguro("x".repeat(2000))).hasSize(Logs.LARGO_MAXIMO + 1);
        assertThat(Logs.seguro(null)).isNull();
    }
}
