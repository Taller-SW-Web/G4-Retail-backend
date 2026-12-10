package pe.edu.unmsm.fisi.retail.config.observabilidad;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** {@code observabilidad.md} §3.1: health público, con revisión de la base y sin detalles internos. */
@SpringBootTest(properties = "retail.outbox.habilitado=false")
@AutoConfigureMockMvc
@ActiveProfiles({"local", "mock"})
class HealthActuatorIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Test
    @DisplayName("/actuator/health responde UP sin token y sin exponer componentes")
    void healthPublicoSinDetalles() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist())
                .andExpect(jsonPath("$.details").doesNotExist());
    }

    @Test
    @DisplayName("Los demás endpoints de actuator no se publican")
    void otrosEndpointsNoExpuestos() throws Exception {
        mvc.perform(get("/actuator/env")).andExpect(status().is4xxClientError());
        mvc.perform(get("/actuator/metrics")).andExpect(status().is4xxClientError());
    }
}
