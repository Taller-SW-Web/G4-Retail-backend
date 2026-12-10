#!/bin/sh
# Arranque del contenedor de ms-retail (specs/generales/observabilidad.md, criterio "Exportacion opcional").
# Con OTEL_EXPORTER_OTLP_ENDPOINT definido se carga el agente de OpenTelemetry; si no, arranca como siempre.
set -e
if [ -n "${OTEL_EXPORTER_OTLP_ENDPOINT:-}" ]; then
  : "${OTEL_SERVICE_NAME:=g4-retail-backend}"
  export OTEL_SERVICE_NAME
  echo "Observabilidad: agente OpenTelemetry activo (servicio ${OTEL_SERVICE_NAME})"
  exec java -javaagent:/app/opentelemetry-javaagent.jar -jar /app/app.jar "$@"
fi
echo "Observabilidad: OTEL_EXPORTER_OTLP_ENDPOINT no definido, se arranca sin agente"
exec java -jar /app/app.jar "$@"
