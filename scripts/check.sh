#!/usr/bin/env bash
set -euo pipefail

base=${BASE_URL:-http://127.0.0.1:8080}
compose=(docker compose)
tmp=$(mktemp -d)
subscriber_id=
order_id=

request() {
  local expected=$1 method=$2 path=$3 body=${4:-}
  local options=(-sS --max-time 12 -o "$tmp/body" -D "$tmp/headers" -w '%{http_code}' -X "$method")
  if [[ -n $body ]]; then options+=(-H 'Content-Type: application/json' --data "$body"); fi
  local code
  code=$(curl "${options[@]}" "$base$path")
  printf '%s %s -> %s\n' "$method" "$path" "$code"
  if [[ $code != "$expected" ]]; then cat "$tmp/body" >&2; return 1; fi
  sleep 0.22
}
cleanup() {
  if [[ -n $order_id ]]; then curl -sS --max-time 5 -X DELETE "$base/api/water-orders/$order_id" >/dev/null || true; fi
  if [[ -n $subscriber_id ]]; then curl -sS --max-time 5 -X DELETE "$base/api/subscribers/$subscriber_id" >/dev/null || true; fi
  rm -f "$tmp/body" "$tmp/headers" "$tmp/limited"
  rmdir "$tmp"
}
trap cleanup EXIT
id_from_body() { python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["id"])' "$tmp/body"; }
header() { awk -v key="$1:" 'tolower($1)==tolower(key) {gsub(/\r/, "", $2); print $2}' "$tmp/headers"; }

request 200 GET /health
request 404 GET /unlisted
request 404 GET /actuator/health
request 400 POST /api/subscribers '{"fullName":"","phone":"invalid"}'
request 201 POST /api/subscribers '{"fullName":"Учебный подписчик","phone":"+70000000000"}'
subscriber_id=$(id_from_body)
request 200 GET /api/subscribers
request 200 GET "/api/subscribers/$subscriber_id"
request 200 PUT "/api/subscribers/$subscriber_id" '{"fullName":"Подписчик для проверки","phone":"+70000000001"}'
request 400 POST /api/water-orders '{"subscriberId":9223372036854775807,"address":"Учебный адрес","bottleSize":19,"bottles":2,"delivered":false}'
payload=$(printf '{"subscriberId":%s,"address":"Учебная улица, 1","bottleSize":19,"bottles":2,"delivered":false}' "$subscriber_id")
request 201 POST /api/water-orders "$payload"
order_id=$(id_from_body)
request 200 GET "/api/water-orders/$order_id"
request 200 GET /api/water-orders
test "$(header X-Cache)" = MISS
echo 'X-Cache: MISS'
request 200 GET /api/water-orders
test "$(header X-Cache)" = HIT
echo 'X-Cache: HIT'
request 409 DELETE "/api/subscribers/$subscriber_id"
updated=${payload/false/true}
request 200 PUT "/api/water-orders/$order_id" "$updated"
request 200 GET /api/water-orders
test "$(header X-Cache)" = MISS
echo 'X-Cache after update: MISS'
"${compose[@]}" logs --no-color notify | grep -F "WATER_ORDER_CREATED orderId=$order_id "
if [[ ${CHECK_REPLICAS:-0} == 1 ]]; then
  upstreams=$(
    for _ in {1..8}; do
      curl -fsS -D - -o /dev/null "$base/api/water-orders" |
        awk 'tolower($1)=="x-upstream:" {gsub(/\r/, "", $2); print $2}'
      sleep 0.25
    done | sort -u
  )
  printf 'X-Upstream replicas:\n%s\n' "$upstreams"
  test "$(grep -c . <<<"$upstreams")" -ge 2
fi
if [[ ${CHECK_PERSISTENCE:-0} == 1 ]]; then
  "${compose[@]}" down
  "${compose[@]}" up -d --wait --scale "water-orders=${REPLICAS:-1}"
  request 200 GET "/api/water-orders/$order_id"
  echo 'Order persisted after down/up'
fi
request 204 DELETE "/api/water-orders/$order_id"
request 404 GET "/api/water-orders/$order_id"
order_id=
request 204 DELETE "/api/subscribers/$subscriber_id"
request 404 GET "/api/subscribers/$subscriber_id"
subscriber_id=
for _ in {1..25}; do
  curl -sS --max-time 6 -o /dev/null -w '%{http_code}\n' "$base/api/water-orders"
done > "$tmp/limited"
grep -q '^429$' "$tmp/limited"
printf 'Rate limit: %s responses with status 429\n' "$(grep -c '^429$' "$tmp/limited")"
echo 'ALL CHECKS PASSED'
