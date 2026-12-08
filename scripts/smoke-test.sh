#!/usr/bin/env bash
# Smoke test do ambiente do docker compose: um relatório de saúde entra pela API,
# passa pelo Kafka e pelo consumer, é gravado no PostgreSQL e aparece na consulta.
#
# Uso: ./scripts/smoke-test.sh [url-da-api]     (padrão: http://localhost:8080)
set -euo pipefail

BASE_URL="${1:-http://localhost:8080}"
DEVICE_ID="CAM-SMOKE-$RANDOM"

# Repete um comando até dar certo: 60 tentativas, 2 s entre elas.
retry() {
  for _ in $(seq 1 60); do
    if "$@"; then return 0; fi
    sleep 2
  done
  echo "Falhou depois de 60 tentativas: $*" >&2
  return 1
}

# A resposta vai para uma variável antes do grep: com pipefail, um grep -q que fecha
# o pipe no meio da resposta faria o curl falhar mesmo com o texto encontrado.
response_contains() {
  local url="$1" expected="$2" body
  body="$(curl -fsS "$url")" || return 1
  grep -qF -- "$expected" <<<"$body"
}

uuid() {
  printf '%04x%04x-%04x-4%03x-a%03x-%04x%04x%04x' \
    $RANDOM $RANDOM $RANDOM $((RANDOM % 4096)) $((RANDOM % 4096)) $RANDOM $RANDOM $RANDOM
}

echo "Esperando a aplicação ficar pronta em $BASE_URL..."
retry curl -fsS -o /dev/null "$BASE_URL/actuator/health/readiness"

echo "Enviando um relatório de saúde com o cartão SD com falha da câmera $DEVICE_ID..."
status="$(curl -sS -o /dev/null -w '%{http_code}' -X POST "$BASE_URL/api/v1/devices/$DEVICE_ID/events" \
  -H 'Content-Type: application/json' \
  -d @- <<JSON
{
  "eventId": "$(uuid)",
  "occurredAt": "$(date -u +%Y-%m-%dT%H:%M:%SZ)",
  "vehicleId": "VH-SMOKE",
  "data": {
    "type": "HEALTH",
    "sdCard": { "status": "FAILED", "usedPercent": 40 },
    "connectivity": { "network": "LTE", "signalDbm": -80 },
    "temperatureCelsius": 45.0,
    "firmwareVersion": "2.8.1"
  }
}
JSON
)"
if [[ "$status" != "202" ]]; then
  echo "A API respondeu $status ao receber o evento (esperado: 202)." >&2
  exit 1
fi

echo "Esperando o evento passar pelo Kafka e chegar ao banco..."
retry response_contains "$BASE_URL/api/v1/devices/$DEVICE_ID/health" '"status":"CRITICAL"'

echo "Conferindo as métricas no formato do Prometheus..."
response_contains "$BASE_URL/actuator/prometheus" 'iot_events_processed_total{'

echo "Smoke test OK: API -> Kafka -> consumer -> PostgreSQL -> consulta."
