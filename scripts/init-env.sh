#!/usr/bin/env bash
set -euo pipefail
umask 077
set -o noclobber
{
  cat <<'ENV'
POSTGRES_DB=water
POSTGRES_USER=water
GATEWAY_PORT=8080
ENV
  printf 'POSTGRES_PASSWORD=%s\n' "$(od -An -N24 -tx1 /dev/urandom | tr -d ' \n')"
} > .env
chmod 600 .env
echo 'Created .env with permissions 600'
