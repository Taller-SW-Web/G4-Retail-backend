package pe.edu.unmsm.fisi.retail.dto;

import pe.edu.unmsm.fisi.retail.model.PersonalTienda;

import java.util.UUID;

/**
 * Persona del equipo de la tienda (contrato 5.1.1).
 *
 * @param personalId     identificador del registro, se usa para cambiar su perfil
 * @param codigoVendedor codigo que la persona ve en la cabecera de su POS
 * @param perfilTienda   {@code VENDEDOR} o {@code SUPERVISOR}
 * @param registradoEn   cuando quedo registrada en la tienda
 * @param propio         si es la persona que consulta: su perfil no lo puede cambiar ella misma
 */
public record PersonalResponse(String personalId, String codigoVendedor, String perfilTienda, String registradoEn,
                               boolean propio) {

    public static PersonalResponse desde(PersonalTienda personal, UUID usuarioId) {
        return new PersonalResponse(personal.getIdPersonal().toString(), personal.getCodigoVendedor(),
                personal.getPerfilTienda().name(), personal.getCreatedAt().toInstant().toString(),
                personal.getUsuarioId().equals(usuarioId));
    }
}
