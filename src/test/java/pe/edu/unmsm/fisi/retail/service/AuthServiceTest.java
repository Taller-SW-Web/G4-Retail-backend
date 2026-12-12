package pe.edu.unmsm.fisi.retail.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import pe.edu.unmsm.fisi.retail.dto.PerfilResponse;
import pe.edu.unmsm.fisi.retail.exception.AccesoDenegadoException;
import pe.edu.unmsm.fisi.retail.model.PerfilTienda;
import pe.edu.unmsm.fisi.retail.model.PersonalTienda;
import pe.edu.unmsm.fisi.retail.repository.PersonalTiendaRepository;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pruebas de la resolucion del perfil de mostrador (F1).
 *
 * <p>Criterios de aceptacion verificados: el perfil se resuelve desde el identificador del usuario
 * autenticado; quien no esta dado de alta como personal de la tienda recibe un {@code 403} y no un
 * error generico; y la respuesta tiene la forma que fija la seccion 5.1 del contrato.</p>
 */
@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final UUID USUARIO = UUID.fromString("bbbbbbbb-0000-0000-0000-000000000001");
    private static final String TIENDA = "TIENDA-MIRAFLORES";

    @Mock
    private PersonalTiendaRepository personalTiendaRepository;

    private AuthService authService;

    @BeforeEach
    void crearServicio() {
        authService = new AuthService(personalTiendaRepository, TIENDA, "");
    }

    @Test
    @DisplayName("Devuelve el perfil del vendedor con la forma del contrato")
    void devuelveElPerfilDelVendedor() {
        when(personalTiendaRepository.findByUsuarioIdAndActivoTrue(USUARIO))
                .thenReturn(Optional.of(personal("VEN-001", PerfilTienda.VENDEDOR)));

        PerfilResponse perfil = authService.obtenerPerfil(USUARIO);

        assertThat(perfil.usuarioId()).isEqualTo(USUARIO.toString());
        assertThat(perfil.codigoVendedor()).isEqualTo("VEN-001");
        assertThat(perfil.perfilTienda()).isEqualTo("VENDEDOR");
        assertThat(perfil.tiendaId()).isEqualTo(TIENDA);
        assertThat(perfil.activo()).isTrue();
    }

    @Test
    @DisplayName("Distingue al supervisor, que tiene atribuciones adicionales")
    void distingueAlSupervisor() {
        when(personalTiendaRepository.findByUsuarioIdAndActivoTrue(any()))
                .thenReturn(Optional.of(personal("SUP-001", PerfilTienda.SUPERVISOR)));

        assertThat(authService.obtenerPerfil(USUARIO).perfilTienda()).isEqualTo("SUPERVISOR");
    }

    @Test
    @DisplayName("Un usuario sin perfil en la tienda recibe 403, no un error generico")
    void usuarioSinPerfilRecibe403() {
        when(personalTiendaRepository.findByUsuarioIdAndActivoTrue(any()))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.obtenerPerfil(USUARIO))
                .isInstanceOf(AccesoDenegadoException.class)
                .hasMessageContaining("no tiene un perfil activo")
                .extracting(e -> ((AccesoDenegadoException) e).getCodigo())
                .isEqualTo("FORBIDDEN_USUARIO_SIN_TIENDA");
    }

    @Test
    @DisplayName("El personal dado de baja se trata igual que uno inexistente")
    void elPersonalInactivoNoPuedeOperar() {
        // El repositorio ya filtra por activo, de modo que una baja no devuelve fila.
        when(personalTiendaRepository.findByUsuarioIdAndActivoTrue(any()))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.obtenerPerfil(USUARIO))
                .isInstanceOf(AccesoDenegadoException.class);
    }

    @Test
    @DisplayName("Un VENDEDOR de G7 sin registro queda dado de alta en la tienda al entrar (RF-01)")
    void vendedorNuevoQuedaRegistrado() {
        when(personalTiendaRepository.findByUsuarioIdAndActivoTrue(USUARIO)).thenReturn(Optional.empty());
        when(personalTiendaRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));

        PerfilResponse perfil = authService.obtenerPerfilAlIngresar(USUARIO, true);

        assertThat(perfil.codigoVendedor()).isEqualTo("VEN-BBBBBB");
        assertThat(perfil.perfilTienda()).isEqualTo("VENDEDOR");
        assertThat(perfil.tiendaId()).isEqualTo(TIENDA);
    }

    @Test
    @DisplayName("Sin el rol VENDEDOR, o dado de baja en la tienda, no se registra a nadie")
    void clienteOBajaNoEntran() {
        when(personalTiendaRepository.findByUsuarioIdAndActivoTrue(USUARIO)).thenReturn(Optional.empty());
        when(personalTiendaRepository.existsByUsuarioId(USUARIO)).thenReturn(true);

        assertThatThrownBy(() -> authService.obtenerPerfilAlIngresar(USUARIO, false))
                .isInstanceOf(AccesoDenegadoException.class);
        assertThatThrownBy(() -> authService.obtenerPerfilAlIngresar(USUARIO, true))
                .isInstanceOf(AccesoDenegadoException.class);
        verify(personalTiendaRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Con la tienda de alta vacia no hay alta automatica")
    void altaApagada() {
        when(personalTiendaRepository.findByUsuarioIdAndActivoTrue(USUARIO)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> new AuthService(personalTiendaRepository, "", "")
                .obtenerPerfilAlIngresar(USUARIO, true)).isInstanceOf(AccesoDenegadoException.class);
        verify(personalTiendaRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Dos ingresos a la vez dejan un solo registro")
    void dosIngresosALaVez() {
        when(personalTiendaRepository.findByUsuarioIdAndActivoTrue(USUARIO)).thenReturn(Optional.empty(),
                Optional.of(personal("VEN-BBBBBB", PerfilTienda.VENDEDOR)));
        when(personalTiendaRepository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("usuario_id"));

        assertThat(authService.obtenerPerfilAlIngresar(USUARIO, true).codigoVendedor()).isEqualTo("VEN-BBBBBB");
    }

    @Test
    @DisplayName("El supervisor inicial de la instalacion entra como SUPERVISOR, sea nuevo o ya registrado (RF-02)")
    void supervisorInicial() {
        AuthService conInicial = new AuthService(personalTiendaRepository, TIENDA, " " + USUARIO + " ");
        when(personalTiendaRepository.findByUsuarioIdAndActivoTrue(USUARIO))
                .thenReturn(Optional.of(personal("VEN-002", PerfilTienda.VENDEDOR)), Optional.empty());
        when(personalTiendaRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));

        PerfilResponse registrado = conInicial.obtenerPerfilAlIngresar(USUARIO, true);
        PerfilResponse nuevo = conInicial.obtenerPerfilAlIngresar(USUARIO, true);

        assertThat(registrado.perfilTienda()).isEqualTo("SUPERVISOR");
        assertThat(registrado.codigoVendedor()).isEqualTo("VEN-002");
        assertThat(nuevo.perfilTienda()).isEqualTo("SUPERVISOR");
    }

    @Test
    @DisplayName("El supervisor inicial no cambia el perfil de los demas, y un valor invalido se ignora")
    void supervisorInicialNoAfectaAOtros() {
        when(personalTiendaRepository.findByUsuarioIdAndActivoTrue(USUARIO))
                .thenReturn(Optional.of(personal("VEN-001", PerfilTienda.VENDEDOR)));

        assertThat(new AuthService(personalTiendaRepository, TIENDA, UUID.randomUUID().toString())
                .obtenerPerfilAlIngresar(USUARIO, true).perfilTienda()).isEqualTo("VENDEDOR");
        assertThat(new AuthService(personalTiendaRepository, TIENDA, "no-es-uuid")
                .obtenerPerfilAlIngresar(USUARIO, true).perfilTienda()).isEqualTo("VENDEDOR");
        verify(personalTiendaRepository, never()).saveAndFlush(any());
    }

    private PersonalTienda personal(String codigo, PerfilTienda perfil) {
        return PersonalTienda.builder()
                .idPersonal(UUID.randomUUID())
                .usuarioId(USUARIO)
                .tiendaId(TIENDA)
                .codigoVendedor(codigo)
                .perfilTienda(perfil)
                .activo(true)
                .build();
    }
}
