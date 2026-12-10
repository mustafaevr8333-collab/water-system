#!/usr/bin/env bash
set -euo pipefail
: "${DOCKERHUB_USER:?Set DOCKERHUB_USER to the Docker Hub namespace}"
docker compose build subscribers water-orders notify
for pair in subscribers:subscribers water-orders:water-orders notify:notify; do
  service=${pair%%:*}
  image="$DOCKERHUB_USER/water-${pair#*:}:1.0"
  docker tag "water-system-$service" "$image"
  docker push "$image"
done
