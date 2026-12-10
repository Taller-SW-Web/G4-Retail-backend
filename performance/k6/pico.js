// Prueba de PICO (TEO_11): de 5 a 150 usuarios en 10 s (apertura de tienda o campaña) y vuelta a 5.
// Interesa que no haya errores y que la latencia se recupere al bajar la carga.
import http from 'k6/http';
import { check, sleep } from 'k6';
import { BASE, LECTURAS, cabeceras, resumen } from './comun.js';

export const options = {
  summaryTrendStats: ['avg', 'min', 'med', 'max', 'p(90)', 'p(95)', 'p(99)'],
  stages: [
    { duration: '30s', target: 5 },
    { duration: '10s', target: 150 },
    { duration: '1m', target: 150 },
    { duration: '10s', target: 5 },
    { duration: '1m', target: 5 },
  ],
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<1000'],
  },
};

export function setup() {
  return { h: cabeceras() };
}

export default function (datos) {
  const e = LECTURAS[Math.floor(Math.random() * LECTURAS.length)];
  const r = http.request(e.metodo, BASE + e.ruta, e.cuerpo || null, { headers: datos.h, tags: { nombre: e.nombre } });
  check(r, { '2xx': (x) => x.status >= 200 && x.status < 300 });
  sleep(0.5);
}

export function handleSummary(datos) {
  return resumen('pico', datos);
}
