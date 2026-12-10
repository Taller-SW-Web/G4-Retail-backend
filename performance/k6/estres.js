// Prueba de ESTRÉS (TEO_11): ¿dónde se rompe? Tasa de llegada creciente (peticiones por segundo),
// independiente de cuánto tarde el servidor, hasta superar la capacidad. El umbral no detiene la prueba:
// se busca el punto en que p95 pasa de 500 ms o los errores pasan de 1 %.
import http from 'k6/http';
import { check } from 'k6';
import { BASE, LECTURAS, cabeceras, resumen } from './comun.js';

// Techo de la rampa (peticiones por segundo). MAX_RPS=2000 para buscar el quiebre en local.
const MAX = Number(__ENV.MAX_RPS || 600);
const etapa = (fraccion) => Math.max(1, Math.round(MAX * fraccion));

export const options = {
  summaryTrendStats: ['avg', 'min', 'med', 'max', 'p(90)', 'p(95)', 'p(99)'],
  scenarios: {
    estres: {
      executor: 'ramping-arrival-rate',
      startRate: 10,
      timeUnit: '1s',
      preAllocatedVUs: 50,
      maxVUs: Math.max(600, MAX),
      stages: [
        { duration: '1m', target: etapa(1 / 12) },
        { duration: '1m', target: etapa(1 / 6) },
        { duration: '1m', target: etapa(1 / 3) },
        { duration: '1m', target: etapa(2 / 3) },
        { duration: '1m', target: MAX },
        { duration: '30s', target: 0 },
      ],
    },
  },
  thresholds: {
    http_req_duration: [{ threshold: 'p(95)<500', abortOnFail: false }],
    http_req_failed: [{ threshold: 'rate<0.01', abortOnFail: false }],
  },
};

export function setup() {
  return { h: cabeceras() };
}

export default function (datos) {
  const e = LECTURAS[Math.floor(Math.random() * LECTURAS.length)];
  const r = http.request(e.metodo, BASE + e.ruta, e.cuerpo || null,
    { headers: datos.h, tags: { nombre: e.nombre }, timeout: '10s' });
  check(r, { '2xx': (x) => x.status >= 200 && x.status < 300 });
}

export function handleSummary(datos) {
  return resumen('estres', datos);
}
