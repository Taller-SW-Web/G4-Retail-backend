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

Necesita el JWT de un vendedor real de G7 (copiarlo del `localStorage` del POS tras iniciar sesión) y la
clave de suscripción del APIM. Desde el 10/12 Railway directo responde 403 `PASARELA_REQUERIDA`, así que
la prueba va por el gateway del APIM.

Solo se prueban el catálogo y el escaneo (`RUTAS=catalogo,escaneo`), que salen de nuestra caché.
`carritos/calcular` queda fuera porque llama a las promociones de G6 en cada petición, y G6 pidió que la
prueba no los golpee.

```bash
docker run --rm -v "$PWD/performance/k6:/scripts:ro" -v "$PWD/performance/resultados:/resultados" \
  -e MODO=nube -e BASE_URL=https://g4-retail-apim.azure-api.net -e TOKEN="$TOKEN" -e APIM_KEY="$APIM_KEY" \
  -e RUTAS=catalogo,escaneo \
  grafana/k6:latest run --quiet --vus 2 --duration 3m /scripts/carga.js
```

El APIM permite 300 peticiones por minuto por suscripción. Con 2 usuarios (unas 4 peticiones por segundo)
se mide la latencia real sin tocar el límite. Con `--vus 10` se supera y las que sobran reciben 429: eso
demuestra la protección del APIM, pero esa corrida no sirve para medir latencia.
