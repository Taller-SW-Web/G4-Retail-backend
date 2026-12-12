package pe.edu.unmsm.fisi.retail.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.unmsm.fisi.retail.dto.CambioPerfilRequest;
import pe.edu.unmsm.fisi.retail.dto.PersonalResponse;
import pe.edu.unmsm.fisi.retail.exception.AccesoDenegadoException;
import pe.edu.unmsm.fisi.retail.service.PersonalTiendaService;

import java.util.List;
import java.util.UUID;

/** Personal de la tienda (F1, RF-02, contrato 5.1.1). Solo SUPERVISOR. */
@RestController
@RequestMapping("/api/v1/retail/personal")
@RequiredArgsConstructor
public class PersonalController {

    private final PersonalTiendaService servicio;

    /** Personal activo de la tienda del supervisor. {@code 403 ROL_NO_PERMITIDO} si no lo es. */
    @GetMapping
    public List<PersonalResponse> listar(@AuthenticationPrincipal Jwt token) {
        return servicio.listar(usuarioDelToken(token));
    }

    /**
     * Nombra o retira a un supervisor. {@code 403 ROL_NO_PERMITIDO}; {@code 404 PERSONAL_NO_ENCONTRADO} si no es
     * de su tienda; {@code 409 PERFIL_PROPIO} si intenta cambiar el suyo.
     */
    @PutMapping("/{personalId}/perfil")
    public PersonalResponse cambiarPerfil(@AuthenticationPrincipal Jwt token, @PathVariable UUID personalId,
                                          @Valid @RequestBody CambioPerfilRequest peticion) {
        return servicio.cambiarPerfil(usuarioDelToken(token), personalId, peticion.perfilTienda());
    }

    private UUID usuarioDelToken(Jwt token) {
        try {
            return UUID.fromString(token.getSubject());
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new AccesoDenegadoException("TOKEN_SIN_USUARIO_VALIDO", "El token no identifica a un usuario valido");
        }
    }
}
