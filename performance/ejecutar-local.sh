#!/usr/bin/env bash
# Corre una prueba k6 contra el backend en Docker con PostgreSQL real (perfil local,mock: G5, G6 y G7
# simulados). Uso: bash performance/ejecutar-local.sh carga|estres|pico
# Requisitos: Docker. Los resultados quedan en performance/resultados/.
set -euo pipefail
PRUEBA="${1:-carga}"
RAIZ="$(cd "$(dirname "$0")/.." && pwd)"
RED=retail-perf
export MSYS_NO_PATHCONV=1

docker network create "$RED" >/dev/null 2>&1 || true
docker rm -f retail-perf-db retail-perf-app >/dev/null 2>&1 || true
docker run -d --name retail-perf-db --network "$RED" -e POSTGRES_DB=retail -e POSTGRES_USER=retail \
  -e POSTGRES_PASSWORD=retail-local postgres:16-alpine >/dev/null
sleep 5
[ -n "${SIN_BUILD:-}" ] || docker build -q -t g4-retail-backend:perf "$RAIZ" >/dev/null
docker run -d --name retail-perf-app --network "$RED" -p 18080:8080 --cpus="${CPUS:-1}" --memory="${MEMORIA:-1g}" \
  -e SPRING_PROFILES_ACTIVE=local,mock \
  -e SPRING_DATASOURCE_URL=jdbc:postgresql://retail-perf-db:5432/retail \
  -e SPRING_DATASOURCE_USERNAME=retail -e SPRING_DATASOURCE_PASSWORD=retail-local \
  -e SPRING_DATASOURCE_DRIVER_CLASS_NAME=org.postgresql.Driver \
  -e SPRING_JPA_SHOW_SQL=false -e LOGGING_LEVEL_ROOT=WARN \
  -e RETAIL_OUTBOX_HABILITADO=false \
  g4-retail-backend:perf >/dev/null
echo "Esperando al backend…"
for _ in $(seq 1 90); do
  curl -sf http://localhost:18080/actuator/health >/dev/null && break
  sleep 2
done
curl -sf http://localhost:18080/actuator/health && echo
mkdir -p "$RAIZ/performance/resultados"
docker run --rm --network "$RED" -v "$RAIZ/performance/k6:/scripts:ro" -v "$RAIZ/performance/resultados:/resultados" \
  -e BASE_URL=http://retail-perf-app:8080 grafana/k6:latest run --quiet "/scripts/$PRUEBA.js" || true
docker stats --no-stream retail-perf-app retail-perf-db --format '{{.Name}} cpu={{.CPUPerc}} mem={{.MemUsage}}'
[ -n "${CONSERVAR:-}" ] || docker rm -f retail-perf-app retail-perf-db >/dev/null
