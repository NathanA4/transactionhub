#!/usr/bin/env bash
# Makes one real payment through the running stack: engine -> gateway simulator -> back.
set -euo pipefail

BASE=${BASE_URL:-http://localhost:8080}
EMAIL="smoke-$(date +%s)@example.com"
PASSWORD="smoke-password-123"

post() {
  curl --fail-with-body --silent --show-error -X POST "$BASE$1" \
    -H "Content-Type: application/json" ${TOKEN:+-H "Authorization: Bearer $TOKEN"} -d "$2"
}

post /v1/merchants "{\"business_name\":\"Smoke Test Shop\",\"default_currency\":\"CAD\",
  \"full_name\":\"Smoke Tester\",\"email\":\"$EMAIL\",\"password\":\"$PASSWORD\"}" > /dev/null
TOKEN=$(post /v1/auth/login "{\"email\":\"$EMAIL\",\"password\":\"$PASSWORD\"}" | jq -r .token)

expect() {
  local got
  got=$(echo "$1" | jq -r "$2")
  if [ "$got" != "$3" ]; then
    echo "expected $2 to be $3 but got $got"
    echo "$1"
    exit 1
  fi
}

id=$(post /v1/payment-intents '{"amount":2550}' | jq -r .id)
expect "$(post "/v1/payment-intents/$id/confirm" '{"payment_method":"tok_visa"}')" .status SUCCEEDED

id=$(post /v1/payment-intents '{"amount":2550}' | jq -r .id)
expect "$(post "/v1/payment-intents/$id/confirm" '{"payment_method":"tok_insufficient_funds"}')" .decline.code insufficient_funds

id=$(post /v1/payment-intents '{"amount":2550,"capture_method":"MANUAL"}' | jq -r .id)
expect "$(post "/v1/payment-intents/$id/confirm" '{"payment_method":"tok_mastercard"}')" .status REQUIRES_CAPTURE
expect "$(post "/v1/payment-intents/$id/capture" '{"amount_to_capture":2000}')" .amount_captured 2000

echo "payment flow ok"
