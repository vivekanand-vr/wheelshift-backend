#!/usr/bin/env bash
# =============================================================
# export-openapi.sh
# Downloads the OpenAPI spec from a running WheelShift API and writes it to
# docs/api/openapi.json (pretty-printed when jq or python is available).
#
# Usage (from repo root):
#   bash scripts/export-openapi.sh                         # http://localhost:8080
#   API_BASE_URL=https://staging.example.com bash scripts/export-openapi.sh
#   bash scripts/export-openapi.sh path/to/output.json
#
# The spec endpoint (/api-docs) is public; no token is needed.
# Frontend type generation:
#   npx openapi-typescript docs/api/openapi.json -o src/api/schema.d.ts
# =============================================================
set -euo pipefail

API_BASE_URL="${API_BASE_URL:-http://localhost:8080}"
OUTPUT="${1:-docs/api/openapi.json}"
SPEC_URL="${API_BASE_URL%/}/api-docs"

mkdir -p "$(dirname "$OUTPUT")"
TMP="$(mktemp)"
trap 'rm -f "$TMP"' EXIT

echo "Fetching ${SPEC_URL} ..."
if ! curl --fail --silent --show-error --max-time 30 "$SPEC_URL" -o "$TMP"; then
  echo "ERROR: could not download the spec. Is the API running at ${API_BASE_URL}?" >&2
  exit 1
fi

if command -v jq >/dev/null 2>&1; then
  jq --sort-keys . "$TMP" > "$OUTPUT"
elif command -v python3 >/dev/null 2>&1; then
  python3 -m json.tool --sort-keys "$TMP" > "$OUTPUT"
else
  cp "$TMP" "$OUTPUT"
fi

echo "Wrote ${OUTPUT} ($(wc -c < "$OUTPUT") bytes)"
