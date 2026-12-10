// Prueba de CARGA (TEO_11): ¿el POS aguanta el uso esperado de varias cajas a la vez?
// Rampa 20 → 50 → 100 usuarios virtuales; cada uno recorre perfil, catálogo, escaneo y carrito.
// Objetivo (specs/generales/observabilidad.md §4): p95 < 500 ms y errores < 1 %.
import http from 'k6/http';
import { check, sleep, group } from 'k6';
import { BASE, LECTURAS, cabeceras, resumen } from './comun.js';

export const options = {
  summaryTrendStats: ['avg', 'min', 'med', 'max', 'p(90)', 'p(95)', 'p(99)'],
  stages: [
    { duration: '30s', target: 20 },
    { duration: '1m', target: 50 },
    { duration: '1m', target: 100 },
    { duration: '1m', target: 100 },
    { duration: '30s', target: 0 },
  ],
  thresholds: {
    http_req_duration: ['p(95)<500'],
    http_req_failed: ['rate<0.01'],
    'http_req_duration{nombre:carrito}': ['p(95)<500'],
    'http_req_duration{nombre:catalogo}': ['p(95)<800'],
  },
};

export function setup() {
  return { h: cabeceras() };
}

export default function (datos) {
  for (const e of LECTURAS) {
    group(e.nombre, () => {
      const r = http.request(e.metodo, BASE + e.ruta, e.cuerpo || null, { headers: datos.h, tags: { nombre: e.nombre } });
      check(r, { [`${e.nombre} 2xx`]: (x) => x.status >= 200 && x.status < 300 });
    });
  }
  sleep(1);
}

export function handleSummary(datos) {
  return resumen('carga', datos);
}
