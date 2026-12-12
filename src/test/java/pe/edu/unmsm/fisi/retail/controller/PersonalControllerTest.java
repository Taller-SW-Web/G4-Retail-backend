package pe.edu.unmsm.fisi.retail.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.unmsm.fisi.retail.model.PerfilTienda;
import pe.edu.unmsm.fisi.retail.model.PersonalTienda;
import pe.edu.unmsm.fisi.retail.repository.PersonalTiendaRepository;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Personal de la tienda (F1, RF-02, contrato 5.1.1): el supervisor ve al personal activo de su tienda
 * y cambia su perfil desde el POS. Nadie mas puede, y nadie cambia el suyo.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"local", "mock"})
@Transactional
class PersonalControllerTest {

    private static final String RUTA = "/api/v1/retail/personal";
    private static final String VENDEDOR = "bbbbbbbb-0000-0000-0000-000000000001";
    private static final String SUPERVISOR = "bbbbbbbb-0000-0000-0000-000000000004";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private PersonalTiendaRepository personal;

    @Test
    @DisplayName("El supervisor ve al personal activo de su tienda y reconoce su propia fila")
    void listaElPersonalDeSuTienda() throws Exception {
        otro("VEN-BAJA", tiendaDelSupervisor(), false);
        otro("VEN-AJENO", "TIENDA-OTRA", true);

        como(SUPERVISOR, get(RUTA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].codigoVendedor", hasItem("VEN-001")))
                .andExpect(jsonPath("$[*].codigoVendedor", not(hasItem("VEN-BAJA"))))
                .andExpect(jsonPath("$[*].codigoVendedor", not(hasItem("VEN-AJENO"))))
                .andExpect(jsonPath("$[?(@.codigoVendedor=='SUP-001')].propio").value(true))
                .andExpect(jsonPath("$[?(@.codigoVendedor=='VEN-001')].propio").value(false))
                .andExpect(jsonPath("$[*].registradoEn", everyItem(not(""))));
    }

    @Test
    @DisplayName("El supervisor asciende a un vendedor y despues lo regresa")
    void cambiaElPerfil() throws Exception {
        UUID id = idDe(VENDEDOR);

        como(SUPERVISOR, cambio(id, "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.perfilTienda").value("SUPERVISOR"));
        como(VENDEDOR, get("/api/v1/retail/perfil"))
                .andExpect(jsonPath("$.perfilTienda").value("SUPERVISOR"));

        como(SUPERVISOR, cambio(id, "VENDEDOR")).andExpect(status().isOk());
        assertThat(personal.findById(id).orElseThrow().getPerfilTienda()).isEqualTo(PerfilTienda.VENDEDOR);
    }

    @Test
    @DisplayName("Un vendedor no ve la lista ni cambia perfiles: 403 ROL_NO_PERMITIDO")
    void elVendedorNoPuede() throws Exception {
        como(VENDEDOR, get(RUTA)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ROL_NO_PERMITIDO"));
        como(VENDEDOR, cambio(idDe(VENDEDOR), "SUPERVISOR")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ROL_NO_PERMITIDO"));
        assertThat(personal.findById(idDe(VENDEDOR)).orElseThrow().getPerfilTienda()).isEqualTo(PerfilTienda.VENDEDOR);
    }

    @Test
    @DisplayName("Nadie cambia su propio perfil: la tienda no se queda sin supervisor")
    void noCambiaElPropio() throws Exception {
        como(SUPERVISOR, cambio(idDe(SUPERVISOR), "VENDEDOR")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PERFIL_PROPIO"));
    }

    @Test
    @DisplayName("Alguien de otra tienda, de baja o inexistente responde 404 PERSONAL_NO_ENCONTRADO")
    void soloSuTienda() throws Exception {
        for (UUID id : new UUID[]{otro("VEN-AJENO", "TIENDA-OTRA", true), otro("VEN-BAJA", tiendaDelSupervisor(), false),
                UUID.randomUUID()}) {
            como(SUPERVISOR, cambio(id, "SUPERVISOR")).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("PERSONAL_NO_ENCONTRADO"));
        }
    }

    @Test
    @DisplayName("Un perfil que no existe se rechaza con 400, y sin sesion responde 401")
    void datosInvalidos() throws Exception {
        // CAJERO es historico (D-08) y GERENTE no existe: ninguno se asigna.
        como(SUPERVISOR, cambio(idDe(VENDEDOR), "CAJERO")).andExpect(status().isBadRequest());
        como(SUPERVISOR, cambio(idDe(VENDEDOR), "GERENTE")).andExpect(status().isBadRequest());
        como(SUPERVISOR, put(RUTA + "/" + idDe(VENDEDOR) + "/perfil").contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isBadRequest());
        mvc.perform(get(RUTA)).andExpect(status().isUnauthorized());
    }

    private ResultActions como(String usuario, MockHttpServletRequestBuilder peticion) throws Exception {
        return mvc.perform(peticion.with(jwt().jwt(j -> j.subject(usuario))));
    }

    private MockHttpServletRequestBuilder cambio(UUID id, String perfil) {
        return put(RUTA + "/" + id + "/perfil").contentType(MediaType.APPLICATION_JSON)
                .content("{\"perfilTienda\":\"" + perfil + "\"}");
    }

    private UUID idDe(String usuario) {
        return personal.findByUsuarioIdAndActivoTrue(UUID.fromString(usuario)).orElseThrow().getIdPersonal();
    }

    private String tiendaDelSupervisor() {
        return personal.findByUsuarioIdAndActivoTrue(UUID.fromString(SUPERVISOR)).orElseThrow().getTiendaId();
    }

    private UUID otro(String codigo, String tienda, boolean activo) {
        return personal.saveAndFlush(PersonalTienda.builder().usuarioId(UUID.randomUUID()).tiendaId(tienda)
                .codigoVendedor(codigo).perfilTienda(PerfilTienda.VENDEDOR).activo(activo).build()).getIdPersonal();
    }
}
