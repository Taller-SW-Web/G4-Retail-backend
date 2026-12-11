// Utilidades comunes de las pruebas k6 de Retail (TEO_11: carga, estrés y pico).
//
// Modos:
//   MODO=local (por defecto): backend en Docker con perfil local,mock y PostgreSQL. El token HS256 se firma
//     con la clave de desarrollo que ya está en application.properties (no es un secreto real; en la nube
//     esa clave se rechaza).
//   MODO=nube: BASE_URL del APIM y TOKEN real de un vendedor de G7 (por variable, nunca en el repo).
//
// RUTAS: nombres de LECTURAS a usar, separados por comas (por defecto, todas). En la nube se usa
//   RUTAS=catalogo,escaneo: carritos/calcular llama a las promociones de G6 en cada petición y G6 pidió
//   que la prueba no los golpee; el catálogo y el escaneo salen de nuestra caché.
import crypto from 'k6/crypto';
import encoding from 'k6/encoding';

export const MODO = __ENV.MODO || 'local';
export const BASE = (__ENV.BASE_URL || 'http://backend:8080').replace(/\/$/, '');
export const SKU = __ENV.SKU || 'ZAPVEL-38-NEG';
export const BARCODE = __ENV.BARCODE || '7750101000012';
const CLAVE_DESARROLLO = 'clave-de-desarrollo-g4-retail-solo-para-la-semana-8'; // gitleaks:allow — clave local publica
const VENDEDOR_LOCAL = 'bbbbbbbb-0000-0000-0000-000000000001';

function tokenLocal() {
  const ahora = Math.floor(Date.now() / 1000);
  const b64 = (obj) => encoding.b64encode(JSON.stringify(obj), 'rawurl');
  const cuerpo = `${b64({ alg: 'HS256', typ: 'JWT' })}.${b64({ sub: VENDEDOR_LOCAL, iat: ahora, exp: ahora + 7200 })}`;
  return `${cuerpo}.${crypto.hmac('sha256', CLAVE_DESARROLLO, cuerpo, 'base64rawurl')}`;
}

export function cabeceras() {
  const token = MODO === 'nube' ? __ENV.TOKEN : tokenLocal();
  if (!token) {
    throw new Error('MODO=nube exige TOKEN (JWT de un vendedor de G7)');
  }
  const h = { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' };
  if (__ENV.APIM_KEY) {
    h['Ocp-Apim-Subscription-Key'] = __ENV.APIM_KEY;
  }
  return h;
}

/** Rutas de lectura propias de Retail: no crean nada en G5 ni en G6. */
const TODAS = [
  { nombre: 'perfil', metodo: 'GET', ruta: '/api/v1/retail/perfil' },
  { nombre: 'catalogo', metodo: 'GET', ruta: '/api/v1/retail/catalogo?page=0&size=20' },
  { nombre: 'escaneo', metodo: 'GET', ruta: `/api/v1/retail/catalogo/codigo-barras/${BARCODE}` },
  { nombre: 'carrito', metodo: 'POST', ruta: '/api/v1/retail/carritos/calcular',
    cuerpo: JSON.stringify({ items: [{ sku: SKU, cantidad: 2 }] }) },
];

const RUTAS = (__ENV.RUTAS || '').split(',').map((r) => r.trim()).filter(Boolean);
const DESCONOCIDAS = RUTAS.filter((r) => !TODAS.some((e) => e.nombre === r));
if (DESCONOCIDAS.length) {
  throw new Error(`RUTAS desconocidas: ${DESCONOCIDAS.join(', ')}. Válidas: ${TODAS.map((e) => e.nombre).join(', ')}`);
}

/** Las rutas que recorre la prueba: todas, o solo las de RUTAS. */
export const LECTURAS = RUTAS.length ? TODAS.filter((e) => RUTAS.includes(e.nombre)) : TODAS;

/** Umbral de p95 por ruta, solo para las rutas que se prueban. */
export function umbralesPorRuta(limites) {
  return Object.fromEntries(LECTURAS.filter((e) => limites[e.nombre])
    .map((e) => [`http_req_duration{nombre:${e.nombre}}`, [`p(95)<${limites[e.nombre]}`]]));
}

/** Resumen en texto plano y JSON para el informe (performance/resultados/<prueba>-<fecha>.*). */
export function resumen(nombre, datos) {
  const m = datos.metrics;
  const v = (metrica, campo) => (m[metrica] && m[metrica].values[campo] !== undefined ? m[metrica].values[campo] : null);
  const fila = {
    prueba: nombre,
    modo: MODO,
    base: BASE,
    peticiones: v('http_reqs', 'count'),
    rps: v('http_reqs', 'rate'),
    p50_ms: v('http_req_duration', 'med'),
    p95_ms: v('http_req_duration', 'p(95)'),
    p99_ms: v('http_req_duration', 'p(99)'),
    max_ms: v('http_req_duration', 'max'),
    errores_pct: (v('http_req_failed', 'rate') || 0) * 100,
    vus_max: v('vus_max', 'max'),
    umbrales: Object.fromEntries(Object.entries(m)
      .filter(([, x]) => x.thresholds)
      .map(([k, x]) => [k, Object.fromEntries(Object.entries(x.thresholds).map(([t, r]) => [t, r.ok]))])),
  };
  const fecha = new Date().toISOString().slice(0, 16).replace(/[:T]/g, '-');
  const texto = `${nombre} (${MODO}) → ${fila.peticiones} peticiones, ${fila.rps?.toFixed(1)} rps, `
    + `p50 ${fila.p50_ms?.toFixed(0)} ms, p95 ${fila.p95_ms?.toFixed(0)} ms, p99 ${fila.p99_ms?.toFixed(0)} ms, `
    + `errores ${fila.errores_pct.toFixed(2)} %\n`;
  return {
    stdout: texto,
    [`/resultados/${nombre}-${MODO}-${fecha}.json`]: JSON.stringify(fila, null, 2),
  };
}
