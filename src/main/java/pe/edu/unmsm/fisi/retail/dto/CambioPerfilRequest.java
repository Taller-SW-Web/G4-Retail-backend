package pe.edu.unmsm.fisi.retail.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import pe.edu.unmsm.fisi.retail.model.PerfilTienda;

/** Nuevo perfil de una persona de la tienda (contrato 5.1.1). */
public record CambioPerfilRequest(@NotNull(message = "El perfil es obligatorio") PerfilTienda perfilTienda) {

    /** CAJERO es un valor historico (D-08): ya no se asigna. */
    @JsonIgnore
    @AssertTrue(message = "El perfil debe ser VENDEDOR o SUPERVISOR")
    public boolean isPerfilAsignable() {
        return perfilTienda != PerfilTienda.CAJERO;
    }
}
