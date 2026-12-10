package pe.edu.unmsm.fisi.retail.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import pe.edu.unmsm.fisi.retail.model.AccesoUsuario;

import java.util.UUID;

/** Acceso a {@code RET_ACCESO_USUARIO} ({@code eventos-asincronos.md} §5.2). */
public interface AccesoUsuarioRepository extends JpaRepository<AccesoUsuario, UUID> {
}
