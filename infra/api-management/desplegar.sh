#!/usr/bin/env bash
# Crea el Azure API Management (Consumption) de Retail y publica su API (contrato v0.6.0 §2.8).
# Pensado para Azure Cloud Shell (bash), que ya trae az y está autenticado:
#   1. Portal de Azure → icono ">_" (Cloud Shell) → Bash.
#   2. Subir este archivo y politica-api.xml (botón "Manage files" → Upload).
#   3. CORREO=correo-del-grupo@unmsm.edu.pe bash desplegar.sh
# Es idempotente: si algo ya existe, lo actualiza. Al final imprime las claves y el secreto (NO subirlos al repo).
set -euo pipefail

RG="${RG:-rg-g4-retail}"
REGION="${REGION:-centralus}"          # Azure for Students solo permite chilecentral, canadacentral, westus, mexicocentral y centralus
APIM="${APIM:-g4-retail-apim}"         # debe ser único en Azure: si está tomado, usar g4-retail-apim-<algo>
BACKEND="${BACKEND:-https://g4-retail-backend-production.up.railway.app}"
CORREO="${CORREO:?Defina CORREO=correo del grupo}"
POLITICA="${POLITICA:-$(dirname "$0")/politica-api.xml}"
API_ID="retail"
API_VERSION="2022-08-01"

echo "== Proveedor y grupo de recursos"
az provider register --namespace Microsoft.ApiManagement --wait >/dev/null
az group create -n "$RG" -l "$REGION" -o none

echo "== API Management $APIM (Consumption; tarda de 2 a 10 minutos)"
if ! az apim show -n "$APIM" -g "$RG" -o none 2>/dev/null; then
  az apim create -n "$APIM" -g "$RG" -l "$REGION" --sku-name Consumption \
    --publisher-name "Retail G4 - UNMSM" --publisher-email "$CORREO" -o none
fi
SUB_ID=$(az account show --query id -o tsv)
BASE="https://management.azure.com/subscriptions/$SUB_ID/resourceGroups/$RG/providers/Microsoft.ApiManagement/service/$APIM"

echo "== Importar la API desde el OpenAPI del backend"
az apim api import -g "$RG" --service-name "$APIM" --api-id "$API_ID" --path "" \
  --display-name "Retail G4 (POS)" --specification-format OpenApiJson \
  --specification-url "$BACKEND/v3/api-docs" --service-url "$BACKEND" \
  --protocols https --subscription-required true -o none

echo "== Secreto de la pasarela (named value secreto-pasarela)"
SECRETO="${SECRETO:-$(head -c 32 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | head -c 40)}"
az apim nv create -g "$RG" --service-name "$APIM" --named-value-id secreto-pasarela \
  --display-name secreto-pasarela --value "$SECRETO" --secret true -o none 2>/dev/null || \
az apim nv update -g "$RG" --service-name "$APIM" --named-value-id secreto-pasarela --value "$SECRETO" -o none

echo "== Política de la API"
python3 - "$POLITICA" > /tmp/politica.json <<'PY'
import json, sys
print(json.dumps({"properties": {"format": "rawxml", "value": open(sys.argv[1], encoding="utf-8").read()}}))
PY
az rest --method put --uri "$BASE/apis/$API_ID/policies/policy?api-version=$API_VERSION" --body @/tmp/politica.json -o none

echo "== Productos y suscripciones"
for PRODUCTO in retail-pos retail-modulos; do
  az apim product create -g "$RG" --service-name "$APIM" --product-id "$PRODUCTO" \
    --product-name "$PRODUCTO" --subscription-required true --approval-required false \
    --state published -o none 2>/dev/null || true
  az apim product api add -g "$RG" --service-name "$APIM" --product-id "$PRODUCTO" --api-id "$API_ID" -o none
done
az rest --method put --uri "$BASE/subscriptions/pos-web?api-version=$API_VERSION" -o none \
  --body "{\"properties\":{\"scope\":\"/products/retail-pos\",\"displayName\":\"pos-web\",\"state\":\"active\"}}"
for MODULO in modulo-g5 modulo-g6 modulo-g7; do
  az rest --method put --uri "$BASE/subscriptions/$MODULO?api-version=$API_VERSION" -o none \
    --body "{\"properties\":{\"scope\":\"/products/retail-modulos\",\"displayName\":\"$MODULO\",\"state\":\"active\"}}"
done

GATEWAY=$(az apim show -n "$APIM" -g "$RG" --query gatewayUrl -o tsv)
CLAVE_POS=$(az rest --method post --uri "$BASE/subscriptions/pos-web/listSecrets?api-version=$API_VERSION" --query primaryKey -o tsv)
echo
echo "================ LISTO ================"
echo "Gateway:                 $GATEWAY"
echo "Vercel  VITE_API_URL   = $GATEWAY"
echo "Vercel  VITE_APIM_KEY  = $CLAVE_POS"
echo "Railway RETAIL_PASARELA_SECRETO = $SECRETO   (ponerlo DESPUÉS de comprobar que el POS funciona por el APIM)"
echo "Claves de modulo-g5/g6/g7: portal → $APIM → Subscriptions → Show/hide keys"
echo "Prueba: python3 probar-apim.py $GATEWAY $CLAVE_POS"
