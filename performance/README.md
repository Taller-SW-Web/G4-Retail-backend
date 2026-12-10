# Pruebas de rendimiento con k6 (Hito 6)

Tres pruebas de TEO_11 sobre las rutas propias de Retail (perfil, catálogo, escaneo y cálculo del
carrito). Ninguna crea ventas, pedidos ni incidencias en otros módulos.

| Prueba | Archivo | Qué responde | Objetivo |
| --- | --- | --- | --- |
| Carga | `k6/carga.js` | ¿Aguanta 100 cajas a la vez durante 4 minutos? | p95 < 500 ms, errores < 1 % |
| Estrés | `k6/estres.js` | ¿Dónde se rompe? Tasa creciente de 10 a 600 peticiones/s | Punto de quiebre |
| Pico | `k6/pico.js` | ¿Se recupera de un salto de 5 a 150 usuarios en 10 s? | Errores < 1 %, p95 < 1 s |

Los objetivos salen de `specs/generales/observabilidad.md` §4.

## En local (backend + PostgreSQL en Docker)

```bash
bash performance/ejecutar-local.sh carga
bash performance/ejecutar-local.sh estres
bash performance/ejecutar-local.sh pico
```

El backend corre con el perfil `local,mock` (G5, G6 y G7 simulados), 1 CPU y 1 GB, como en Railway.
Los resúmenes quedan en `performance/resultados/`.

## En la nube (Railway o el APIM)

Necesita el JWT de un vendedor real de G7 (copiarlo del `localStorage` del POS tras iniciar sesión).
**Avisar antes a G5 y G6**: el catálogo y el carrito consultan sus APIs. En la nube se corre solo
la prueba de carga y con menos usuarios.

```bash
docker run --rm -v "$PWD/performance/k6:/scripts:ro" -v "$PWD/performance/resultados:/resultados" \
  -e MODO=nube -e BASE_URL=https://g4-retail-backend-production.up.railway.app -e TOKEN="$TOKEN" \
  grafana/k6:latest run --quiet --vus 20 --duration 3m /scripts/carga.js
```

A través del APIM se agrega `-e APIM_KEY=<clave>` y `BASE_URL` pasa a ser el gateway. Así se comprueba
también el límite de 300 peticiones por minuto (las que sobran reciben 429).
