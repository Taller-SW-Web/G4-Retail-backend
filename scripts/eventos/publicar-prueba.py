#!/usr/bin/env python3
"""
Publica un evento de prueba de G5 (pedido.*) o G7 (usuario.*) en un RabbitMQ, por su API HTTP de
administracion (CloudAMQP la expone). Sirve para la demo y para comprobar el consumidor de Retail sin
esperar a que el otro grupo publique (specs/generales/eventos-asincronos.md).

Solo biblioteca estandar. La URL del broker se lee de la variable RABBIT_API (nunca en el repositorio):

  RABBIT_API=https://usuario:clave@host/api/  (en CloudAMQP: "RabbitMQ Manager" -> HTTP API)
  RABBIT_VHOST=usuario                        (vhost; en CloudAMQP suele ser el mismo usuario)

Ejemplos:
  python scripts/eventos/publicar-prueba.py anulado PED-2026-00110 "Pago rechazado"
  python scripts/eventos/publicar-prueba.py bloqueado bbbbbbbb-0000-0000-0000-000000000001
  python scripts/eventos/publicar-prueba.py desbloqueado bbbbbbbb-0000-0000-0000-000000000001
  python scripts/eventos/publicar-prueba.py invalido          # mensaje roto: debe ir a la DLQ
  python scripts/eventos/publicar-prueba.py anulado PED-1 motivo --repetir 2   # mismo idEvento dos veces
"""
import argparse
import base64
import json
import os
import sys
import urllib.parse
import urllib.request
import uuid
from datetime import datetime, timezone


def ahora():
    return datetime.now(timezone.utc).isoformat().replace("+00:00", "Z")


def evento(tipo, referencia, extra):
    if tipo in ("pagado", "anulado", "entregado"):
        datos = {"canal": "RETAIL", "total": 79.90, "moneda": "PEN"}
        if tipo == "anulado":
            datos["motivo"] = extra or "Prueba de anulación"
        return "ventas.eventos", "pedido." + tipo, {
            "idEvento": str(uuid.uuid4()), "tipo": "pedido." + tipo, "pedidoId": referencia,
            "fecha": ahora(), "datos": datos}
    if tipo in ("bloqueado", "desbloqueado", "desactivado", "reactivado"):
        datos = {"bloqueado": {"automatico": False, "hasta": None},
                 "desbloqueado": {"via": "ADMINISTRADOR"}}.get(tipo, {})
        return "seguridad.usuarios", "usuario." + tipo, {
            "eventoId": str(uuid.uuid4()), "tipo": "usuario." + tipo, "version": 1,
            "fecha": ahora(), "usuarioId": referencia, "datos": datos}
    if tipo == "invalido":
        return "ventas.eventos", "pedido.pagado", None
    sys.exit(f"Tipo desconocido: {tipo}")


def publicar(api, vhost, exchange, routing_key, cuerpo):
    partes = urllib.parse.urlsplit(api)
    base = f"{partes.scheme}://{partes.hostname}{':' + str(partes.port) if partes.port else ''}{partes.path}"
    url = f"{base.rstrip('/')}/exchanges/{urllib.parse.quote(vhost, safe='')}/{exchange}/publish"
    datos = json.dumps({"properties": {"content_type": "application/json", "delivery_mode": 2},
                        "routing_key": routing_key, "payload": cuerpo, "payload_encoding": "string"}).encode()
    peticion = urllib.request.Request(url, data=datos, method="POST",
                                      headers={"Content-Type": "application/json"})
    credencial = f"{urllib.parse.unquote(partes.username or '')}:{urllib.parse.unquote(partes.password or '')}"
    peticion.add_header("Authorization", "Basic " + base64.b64encode(credencial.encode()).decode())
    with urllib.request.urlopen(peticion, timeout=20) as respuesta:
        return json.load(respuesta).get("routed", False)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("tipo")
    parser.add_argument("referencia", nargs="?", default="PED-2026-00999")
    parser.add_argument("extra", nargs="?")
    parser.add_argument("--repetir", type=int, default=1, help="envia el mismo evento N veces (duplicados)")
    args = parser.parse_args()

    api = os.environ.get("RABBIT_API")
    if not api:
        sys.exit("Defina RABBIT_API (URL de la API HTTP del broker, con usuario y clave)")
    vhost = os.environ.get("RABBIT_VHOST") or urllib.parse.urlsplit(api).username or "/"

    exchange, routing_key, cuerpo = evento(args.tipo, args.referencia, args.extra)
    texto = "esto no es json" if cuerpo is None else json.dumps(cuerpo, ensure_ascii=False)
    for _ in range(args.repetir):
        enrutado = publicar(api, vhost, exchange, routing_key, texto)
        print(f"{exchange} {routing_key} enrutado={enrutado}: {texto}")
    if not enrutado:
        print("Aviso: ninguna cola recibió el mensaje. ¿Existe la cola de Retail y su binding?")


if __name__ == "__main__":
    main()
