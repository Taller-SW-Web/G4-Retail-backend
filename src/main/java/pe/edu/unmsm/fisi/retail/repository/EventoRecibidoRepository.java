package pe.edu.unmsm.fisi.retail.repository;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import pe.edu.unmsm.fisi.retail.model.EventoRecibido;

import java.time.OffsetDateTime;
import java.util.List;

/** Acceso a {@code RET_EVENTO_RECIBIDO} ({@code eventos-asincronos.md}). */
public interface EventoRecibidoRepository extends JpaRepository<EventoRecibido, String> {

    List<EventoRecibido> findByOrigenAndTipoAndEstadoAndRecibidoEnAfterOrderByRecibidoEnDesc(
            String origen, String tipo, String estado, OffsetDateTime desde, Pageable pagina);
}
