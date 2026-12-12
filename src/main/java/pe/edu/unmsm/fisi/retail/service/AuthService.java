package pe.edu.unmsm.fisi.retail.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.unmsm.fisi.retail.dto.PerfilResponse;
import pe.edu.unmsm.fisi.retail.exception.AccesoDenegadoException;
import pe.edu.unmsm.fisi.retail.model.PerfilTienda;
import pe.edu.unmsm.fisi.retail.model.PersonalTienda;
import pe.edu.unmsm.fisi.retail.repository.PersonalTiendaRepository;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Autenticacion y perfil del personal de mostrador (F1).
 *
 * <p>Retail no es duenio de las identidades: el usuario vive en Seguridad (G7) y aqui solo se
 * resuelve <strong>que puede hacer esa persona en esta tienda</strong>, leyendo
 * {@code RET_PERSONAL_TIENDA}. Por eso el perfil no viaja en el token: se consulta.</p>
 *
 * <p>Limite de la funcionalidad: esta clase no abre ni cierra turnos de caja y no toca montos de
 * dinero; eso es F8.</p>
 */
@Slf4j
@Service
public class AuthService {

    private final PersonalTiendaRepository personalTiendaRepository;
    /** Tienda donde queda quien entra por primera vez con rol {@code VENDEDOR}. Vacia: sin alta automatica. */
    private final String tiendaAlta;
    /** Primer supervisor de la tienda, definido al instalar el sistema (RF-02). Los demas se nombran en el POS. */
    private final UUID supervisorInicial;

    public AuthService(PersonalTiendaRepository personalTiendaRepository,
                       @Value("${retail.personal.tienda-alta:}") String tiendaAlta,
                       @Value("${retail.personal.supervisor-inicial:}") String supervisorInicial) {
        this.personalTiendaRepository = personalTiendaRepository;
        this.tiendaAlta = tiendaAlta == null ? "" : tiendaAlta.trim();
        this.supervisorInicial = leerUsuario(supervisorInicial);
    }

    /**
     * Perfil operativo del usuario autenticado.
     *
     * @param usuarioId el {@code sub} del token, que identifica a la persona en Seguridad
     * @throws AccesoDenegadoException si no tiene un perfil activo en la tienda
     */
    @Transactional(readOnly = true)
    public PerfilResponse obtenerPerfil(UUID usuarioId) {
        PersonalTienda personal = personalTiendaRepository.findByUsuarioIdAndActivoTrue(usuarioId)
                .orElseThrow(AuthService::sinTienda);

        return PerfilResponse.desde(personal);
    }

    /**
     * Perfil al iniciar sesion (RF-01). Un {@code VENDEDOR} de Seguridad (G7) que aun no esta en la
     * tienda queda registrado en ese momento; quien fue dado de baja aqui sigue sin poder entrar.
     *
     * <p>No abre una transaccion propia: si dos peticiones registran a la misma persona a la vez, la que
     * pierde choca con el {@code UNIQUE} de {@code usuario_id} y lee la fila que guardo la otra.</p>
     *
     * @param esVendedorG7 si el token trae el rol {@code VENDEDOR}
     */
    public PerfilResponse obtenerPerfilAlIngresar(UUID usuarioId, boolean esVendedorG7) {
        Optional<PersonalTienda> activo = personalTiendaRepository.findByUsuarioIdAndActivoTrue(usuarioId);
        if (activo.isPresent()) {
            return PerfilResponse.desde(conPerfilInicial(activo.get()));
        }
        if (!esVendedorG7 || tiendaAlta.isEmpty() || personalTiendaRepository.existsByUsuarioId(usuarioId)) {
            throw sinTienda();
        }
        try {
            PersonalTienda nuevo = personalTiendaRepository.saveAndFlush(PersonalTienda.builder()
                    .usuarioId(usuarioId)
                    .tiendaId(tiendaAlta)
                    .codigoVendedor(codigoPara(usuarioId))
                    .perfilTienda(usuarioId.equals(supervisorInicial) ? PerfilTienda.SUPERVISOR : PerfilTienda.VENDEDOR)
                    .activo(true)
                    .build());
            log.info("Vendedor de Seguridad (G7) registrado en la tienda: usuario={} codigo={}",
                    usuarioId, nuevo.getCodigoVendedor());
            return PerfilResponse.desde(nuevo);
        } catch (DataIntegrityViolationException e) {
            return PerfilResponse.desde(personalTiendaRepository.findByUsuarioIdAndActivoTrue(usuarioId)
                    .orElseThrow(AuthService::sinTienda));
        }
    }

    private PersonalTienda conPerfilInicial(PersonalTienda personal) {
        if (!personal.getUsuarioId().equals(supervisorInicial) || personal.getPerfilTienda() == PerfilTienda.SUPERVISOR) {
            return personal;
        }
        personal.setPerfilTienda(PerfilTienda.SUPERVISOR);
        log.info("Supervisor inicial de la tienda habilitado: codigo={}", personal.getCodigoVendedor());
        return personalTiendaRepository.saveAndFlush(personal);
    }

    private static UUID leerUsuario(String valor) {
        if (valor == null || valor.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(valor.trim());
        } catch (IllegalArgumentException e) {
            log.warn("RETAIL_PERSONAL_SUPERVISOR_INICIAL no es un UUID: se ignora");
            return null;
        }
    }

    /** Codigo visible y estable, derivado del usuario: {@code VEN-B9E222}. */
    private static String codigoPara(UUID usuarioId) {
        return "VEN-" + usuarioId.toString().substring(0, 6).toUpperCase(Locale.ROOT);
    }

    private static AccesoDenegadoException sinTienda() {
        return new AccesoDenegadoException("FORBIDDEN_USUARIO_SIN_TIENDA",
                "El usuario autenticado no tiene un perfil activo en la tienda");
    }
}
