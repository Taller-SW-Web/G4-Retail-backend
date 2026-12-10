-- ---------------------------------------------------------------------------
-- Migración H6: eventos recibidos por RabbitMQ (specs/generales/eventos-asincronos.md,
-- contrato v0.6.0 §2.10). Ejecutar en Supabase ANTES de definir RETAIL_EVENTOS_VENTAS_URL o
-- RETAIL_EVENTOS_SEGURIDAD_URL en Railway. Idempotente: se puede ejecutar más de una vez.
-- ---------------------------------------------------------------------------

-- Un registro por evento: la PK (origen:eventoId) descarta los duplicados de la entrega "al menos una vez".
CREATE TABLE IF NOT EXISTS RET_EVENTO_RECIBIDO (
    id            VARCHAR(150) PRIMARY KEY,            -- 'VENTAS:<idEvento>' o 'SEGURIDAD:<eventoId>'
    origen        VARCHAR(20)  NOT NULL,
    evento_id     VARCHAR(100) NOT NULL,
    tipo          VARCHAR(60)  NOT NULL,               -- pedido.anulado, usuario.bloqueado, ...
    referencia    VARCHAR(100) NULL,                   -- pedidoId (Ventas) o usuarioId (Seguridad)
    detalle       VARCHAR(300) NULL,                   -- motivo de la anulación; sin datos personales
    estado        VARCHAR(20)  NOT NULL,
    fecha_evento  TIMESTAMPTZ  NOT NULL,
    recibido_en   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT chk_evento_origen CHECK (origen IN ('VENTAS', 'SEGURIDAD')),
    CONSTRAINT chk_evento_estado CHECK (estado IN ('PROCESADO', 'DESCARTADO'))
);
CREATE INDEX IF NOT EXISTS ix_evento_recibido_consulta ON RET_EVENTO_RECIBIDO(origen, tipo, recibido_en);

-- Estado de acceso según los eventos de Seguridad (G7). No reemplaza a RET_PERSONAL_TIENDA.
CREATE TABLE IF NOT EXISTS RET_ACCESO_USUARIO (
    usuario_id            UUID        PRIMARY KEY,
    bloqueado             BOOLEAN     NOT NULL DEFAULT false,
    bloqueado_hasta       TIMESTAMPTZ NULL,            -- NULL con bloqueado = true: indefinido
    desactivado           BOOLEAN     NOT NULL DEFAULT false,
    tokens_validos_desde  TIMESTAMPTZ NULL,            -- usuario.roles_cambiados
    ultimo_evento_en      TIMESTAMPTZ NOT NULL,        -- descarta eventos desordenados
    actualizado_en        TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Supabase expone las tablas del esquema public por su API REST: se activa RLS como en el resto de RET_*.
-- El backend se conecta con el rol dueño de las tablas, que no queda afectado.
ALTER TABLE RET_EVENTO_RECIBIDO ENABLE ROW LEVEL SECURITY;
ALTER TABLE RET_ACCESO_USUARIO ENABLE ROW LEVEL SECURITY;
