#!/bin/sh
# Creates a self-signed certificate for the MLLP test server; for tests only.
# Usage: make_test_cert.sh [host]   The host must match the channel address (default: hl7test).
set -eu
host=${1:-hl7test}
dir=$(cd "$(dirname "$0")/.." && pwd)/test-tls
if [ -e "$dir/$host.key" ] || [ -e "$dir/$host.cer" ]; then
  echo "$dir already contains files for $host; delete them first to create new ones" >&2
  exit 1
fi
umask 077
mkdir -p "$dir"
openssl req -x509 -newkey rsa:3072 -sha256 -nodes -days 90 -subj "/CN=$host" \
  -addext "subjectAltName=DNS:$host" -keyout "$dir/$host.key" -out "$dir/$host.cer" 2>/dev/null
echo "Certificate for the tenant keystore: $dir/$host.cer"
echo "Private key, stays on this computer:  $dir/$host.key"
openssl x509 -in "$dir/$host.cer" -noout -enddate -fingerprint -sha256
