# Azure API Management de Retail

Cumple el criterio "API Management (publicar, asegurar, limitar, monitorear)" del Hito 6
(contrato v0.6.0 §2.8, `specs/generales/seguridad.md` SEG-7).

| Pilar | Cómo |
| --- | --- |
| Publicar | API `retail` importada del OpenAPI del backend (`/v3/api-docs`), productos `retail-pos` y `retail-modulos` |
| Asegurar | Clave de suscripción obligatoria (401 sin ella) + JWT de G7 en el backend + secreto de pasarela (`X-Retail-Pasarela`) |
| Limitar | `rate-limit` de 300 peticiones/min por suscripción → 429 con `Retry-After` |
| Monitorear | Analytics del APIM por suscripción + métricas del backend en Grafana Cloud |

## Pasos (unos 20 minutos)

1. Activar **Azure for Students** con el correo de la UNMSM: <https://azure.microsoft.com/free/students>.
2. En el portal, abrir **Cloud Shell** (icono `>_`), elegir **Bash** y subir `desplegar.sh` y `politica-api.xml`.
3. Ejecutar:
   ```bash
   CORREO=correo-del-grupo@unmsm.edu.pe bash desplegar.sh
   ```
   Por defecto usa `centralus`. Azure for Students solo permite `chilecentral`, `canadacentral`, `westus`,
   `mexicocentral` y `centralus` (se ve con `az policy assignment list`); otra región falla con `RequestDisallowedByAzure`.
   Si el nombre está tomado, pasar otro en la variable `APIM` (por ejemplo, el mismo nombre con el sufijo `-unmsm`).
4. El script imprime el gateway, la clave del POS y el secreto de la pasarela. **No subirlos al repositorio.**
5. Comprobar:
   ```bash
   python3 probar-apim.py <gateway> <clave-pos>             # 401 sin clave, 200 con clave, 401 sin JWT
   python3 probar-apim.py <gateway> <clave-pos> --limite    # 429 desde la petición 301
   ```
6. En Vercel: `VITE_API_URL=<gateway>` y `VITE_APIM_KEY=<clave-pos>`. Volver a desplegar el frontend
   y comprobar que el POS funciona.
7. Solo entonces, en Railway: `RETAIL_PASARELA_SECRETO=<secreto>`. Desde ese momento, lo que llame a
   Railway sin pasar por el APIM recibe `403 PASARELA_REQUERIDA` (salvo los health).

## Volver atrás

Borrar `RETAIL_PASARELA_SECRETO` en Railway y devolver `VITE_API_URL` a la URL de Railway en Vercel.

## Evidencia para la exposición

- Salida de `probar-apim.py` con y sin `--limite`.
- Captura del portal: API, productos, suscripciones y **Analytics** con las peticiones de la demo.
- Captura de la política (`politica-api.xml`).
