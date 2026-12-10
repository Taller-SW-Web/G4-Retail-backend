# Observabilidad de Retail en Grafana Cloud

Spec: `G4-Retail-specs/specs/generales/observabilidad.md`.

## Qué hay en el código

| Pieza | Dónde |
|---|---|
| Health público sin detalles (revisa la BD) | `GET /actuator/health` |
| Métricas de negocio (`retail.ventas`, `retail.ventas.monto`, `retail.outbox.*`, `retail.eventos.recibidos`, `retail.seguridad.rechazos`) | `config/observabilidad/MetricasRetail.java` y `MetricasOutbox.java` |
| Métricas HTTP, JVM, pool de BD y llamadas a G5/G6/G7, trazas y logs con `correlationId` | Agente de OpenTelemetry v2.34.0 del `Dockerfile` |
| Arranque opcional del agente | `scripts/docker-entrypoint.sh`: sin `OTEL_EXPORTER_OTLP_ENDPOINT` arranca igual que antes |
| Dashboard (18 paneles: negocio, cuatro señales, dependencias) | `dashboard-retail.json` |
| Reglas de alerta | `alertas-retail.yaml` |

## Puesta en marcha (unos 20 minutos)

1. **Cuenta.** Crear la cuenta gratuita en <https://grafana.com> con el correo del grupo. Stack en una región de EE. UU.
2. **Conexión OTLP.** *Home → Connections → Add new connection → OpenTelemetry (OTLP)*. Generar el token y copiar el endpoint y la cabecera `Authorization`.
3. **Variables en Railway** (servicio backend → *Variables*). El token **solo** va aquí, nunca en el repositorio:

   ```text
   OTEL_EXPORTER_OTLP_ENDPOINT=https://otlp-gateway-prod-<region>.grafana.net/otlp
   OTEL_EXPORTER_OTLP_HEADERS=Authorization=Basic%20<token en base64>
   OTEL_EXPORTER_OTLP_PROTOCOL=http/protobuf
   OTEL_SERVICE_NAME=g4-retail-backend
   OTEL_RESOURCE_ATTRIBUTES=deployment.environment=production,service.version=0.2.0
   OTEL_INSTRUMENTATION_MICROMETER_ENABLED=true
   OTEL_INSTRUMENTATION_LOGBACK_APPENDER_EXPERIMENTAL_CAPTURE_MDC_ATTRIBUTES=*
   OTEL_METRIC_EXPORT_INTERVAL=30000
   ```

   - El espacio después de `Basic` va como `%20`.
   - **Memoria:** el agente usa unos 60 a 100 MB más. Si Railway reinicia el servicio, subir el límite del contenedor; no subir `-Xmx`.

4. **Comprobar.** Al redeplegar, el log de Railway debe decir `Observabilidad: agente OpenTelemetry activo`. En Grafana: *Explore → Prometheus →* `retail_ventas_total` (aparece tras la primera venta) o `http_server_request_duration_seconds_count`.
5. **Dashboard.** *Dashboards → New → Import →* subir `dashboard-retail.json` y elegir el Prometheus del stack.
6. **Contact point.** *Alerting → Contact points → +* tipo Email, nombre `retail-g4-correo`, con el correo del grupo. Probar con *Test*.
7. **Alertas.** Por cada regla de `alertas-retail.yaml`: *Alerting → Alert rules → New alert rule*.
   - Pegar el `expr` y usar el `for` como *Pending period*.
   - Etiqueta `severidad`.
   - En *Summary* y *Description*, pegar `summary` y `accion`.
   - Contact point `retail-g4-correo`.
8. **Monitoreo sintético.** *Testing & synthetics → Synthetics → Add check → HTTP*.
   - URL `https://g4-retail-backend-production.up.railway.app/actuator/health`, frecuencia 1 min, 3 sondas.
   - Alerta "POS caído" si falla 2 veces seguidas.
   - Repetir con el frontend (`https://g4-retail-frontend-gamma.vercel.app`).

## Evidencia para la exposición

1. **Dashboard con tráfico real:** hacer dos o tres ventas en el POS y capturar las filas *Negocio* y *Salud*.
2. **Una traza** POS → Retail → G5: *Explore → Tempo →* buscar por `service.name = g4-retail-backend` y abrir una de `POST /api/v1/retail/ventas`.
3. **Una alerta disparada y su recuperación**, con hora de inicio, del correo y de recuperación (MTTD y MTTR):
   - Opción segura: en la regla `RetailIncidenciasSinLlegarAG6`, bajar temporalmente el umbral a `> -1` durante 2 minutos, esperar el correo y restaurarlo.
   - Opción real: apagar unos minutos el monitoreo sintético del frontend con una URL errónea y volver a la correcta.
4. **Post-mortem de media página:** el APIM de G6 desapareció el 29/11 y nadie se enteró en 10 días. Qué alerta lo habría detectado (`RetailErrores5xx` + latencia hacia G6) y en cuánto tiempo.
