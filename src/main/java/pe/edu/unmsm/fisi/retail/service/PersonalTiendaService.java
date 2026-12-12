package pe.edu.unmsm.fisi.retail.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.unmsm.fisi.retail.dto.PersonalResponse;
import pe.edu.unmsm.fisi.retail.exception.AccesoDenegadoException;
import pe.edu.unmsm.fisi.retail.exception.ConflictoException;
import pe.edu.unmsm.fisi.retail.exception.RecursoNoEncontradoException;
import pe.edu.unmsm.fisi.retail.model.PerfilTienda;
import pe.edu.unmsm.fisi.retail.model.PersonalTienda;
import pe.edu.unmsm.fisi.retail.repository.PersonalTiendaRepository;

import java.util.List;
import java.util.UUID;

/**
 * Personal de la tienda (F1, RF-02, contrato 5.1.1).
 *
 * <p>Seguridad (G7) crea las cuentas; quien es supervisor lo decide la tienda. Solo un SUPERVISOR ve y
 * cambia perfiles, solo en su tienda y nunca el suyo, para que siempre quede al menos uno.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PersonalTiendaService {

    private final PersonalTiendaRepository personal;

    @Transactional(readOnly = true)
    public List<PersonalResponse> listar(UUID usuarioId) {
        PersonalTienda supervisor = supervisorActivo(usuarioId);
        return personal.findByTiendaIdAndActivoTrueOrderByCreatedAtDesc(supervisor.getTiendaId()).stream()
                .map(p -> PersonalResponse.desde(p, usuarioId)).toList();
    }

    @Transactional
    public PersonalResponse cambiarPerfil(UUID usuarioId, UUID personalId, PerfilTienda perfil) {
        PersonalTienda supervisor = supervisorActivo(usuarioId);
        PersonalTienda persona = personal.findById(personalId)
                .filter(p -> p.isActivo() && p.getTiendaId().equals(supervisor.getTiendaId()))
                .orElseThrow(() -> new RecursoNoEncontradoException("PERSONAL_NO_ENCONTRADO",
                        "Esa persona no pertenece al personal activo de la tienda"));
        if (persona.getUsuarioId().equals(usuarioId)) {
            throw new ConflictoException("PERFIL_PROPIO", "No puedes cambiar tu propio perfil. Pidelo a otro supervisor");
        }
        log.info("Perfil de tienda cambiado: codigo={} de={} a={} por={}", persona.getCodigoVendedor(),
                persona.getPerfilTienda(), perfil, supervisor.getCodigoVendedor());
        persona.setPerfilTienda(perfil);
        return PersonalResponse.desde(personal.saveAndFlush(persona), usuarioId);
    }

    private PersonalTienda supervisorActivo(UUID usuarioId) {
        PersonalTienda perfil = personal.findByUsuarioIdAndActivoTrue(usuarioId)
                .orElseThrow(() -> new AccesoDenegadoException("FORBIDDEN_USUARIO_SIN_TIENDA",
                        "El usuario autenticado no tiene un perfil activo en la tienda"));
        if (perfil.getPerfilTienda() != PerfilTienda.SUPERVISOR) {
            throw new AccesoDenegadoException("ROL_NO_PERMITIDO", "Solo un supervisor puede gestionar al personal");
        }
        return perfil;
    }
}
