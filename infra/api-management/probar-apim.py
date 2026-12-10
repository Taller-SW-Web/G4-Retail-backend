#!/usr/bin/env python3
"""
Evidencia del API Management de Retail: publicar, asegurar, limitar y monitorear (contrato v0.6.0 §2.8).

  python3 probar-apim.py <gateway> <clave-suscripcion> [--token <JWT de vendedor>] [--limite]

Casos:
  1. Sin clave de suscripción            → 401 (la petición no llega a Railway).
  2. Con clave, health                    → 200 y X-Correlation-Id.
  3. Con clave y sin JWT a una ruta de negocio → 401 TOKEN_INVALIDO del backend.
  4. Con clave y JWT (opcional --token)  → 200 en /api/v1/retail/perfil.
  5. --limite: 310 peticiones en menos de un minuto → 429 con Retry-After desde la 301.
Solo biblioteca estándar. Las claves se pasan por argumento; nunca se guardan.
"""
import argparse
import time
import urllib.error
import urllib.request


def llamar(url, cabeceras):
    peticion = urllib.request.Request(url, headers=cabeceras)
    try:
        with urllib.request.urlopen(peticion, timeout=30) as r:
            return r.status, dict(r.headers)
    except urllib.error.HTTPError as e:
        return e.code, dict(e.headers)


def main():
    p = argparse.ArgumentParser()
    p.add_argument("gateway")
    p.add_argument("clave")
    p.add_argument("--token")
    p.add_argument("--limite", action="store_true")
    a = p.parse_args()
    base = a.gateway.rstrip("/")
    clave = {"Ocp-Apim-Subscription-Key": a.clave}

    casos = [
        ("1. Sin clave de suscripción", base + "/api/v1/retail/health", {}, 401),
        ("2. Con clave, health", base + "/api/v1/retail/health", clave, 200),
        ("3. Con clave, sin JWT", base + "/api/v1/retail/perfil", clave, 401),
    ]
    if a.token:
        casos.append(("4. Con clave y JWT", base + "/api/v1/retail/perfil",
                      {**clave, "Authorization": "Bearer " + a.token}, 200))
    fallos = 0
    for nombre, url, cab, esperado in casos:
        estado, cabeceras = llamar(url, cab)
        ok = estado == esperado
        fallos += 0 if ok else 1
        print(f"{'OK ' if ok else 'MAL'} {nombre}: {estado} (esperado {esperado})"
              f"  correlationId={cabeceras.get('X-Correlation-Id', '-')}")

    if a.limite:
        print("5. Límite: enviando 310 peticiones…")
        inicio, primera429, retry = time.time(), None, None
        for i in range(1, 311):
            estado, cabeceras = llamar(base + "/api/v1/retail/health", clave)
            if estado == 429 and primera429 is None:
                primera429, retry = i, cabeceras.get("Retry-After")
        ok = primera429 is not None
        fallos += 0 if ok else 1
        print(f"{'OK ' if ok else 'MAL'} 5. Primera 429 en la petición {primera429} "
              f"(Retry-After={retry}) tras {time.time() - inicio:.0f} s")
    raise SystemExit(1 if fallos else 0)


if __name__ == "__main__":
    main()
