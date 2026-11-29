#!/bin/sh
# Builds the desktop app and runs its model tests against a local server.
#   sh scripts/desktop_test.sh
set -eu
# Respects CARGO_TARGET_DIR (a shared build directory).
BIN=${BIN:-${CARGO_TARGET_DIR:-target}/debug}
export CARGO_PROFILE_DEV_DEBUG=0
cargo build -q -p tree-server -p tree-ffi
DIR=$(mktemp -d)
PORT=${PORT:-18200}
trap 'kill $SERVER 2>/dev/null || true; rm -rf "$DIR"' EXIT
# A one-run operator token (random, never stored): the model tests' accounts
# are all new, so the new-account limits (tested in tree-server) are
# released, as in the Rust tests.
TOKEN=$(head -c 16 /dev/urandom | od -An -tx1 | tr -d ' \n')
TOKEN_SHA=$(printf '%s' "$TOKEN" | sha256sum | cut -d' ' -f1)
# Every model test signs up its own accounts: more than the default per-IP burst.
ADMIN_TOKEN_SHA256="$TOKEN_SHA" DATABASE_URL="sqlite://$DIR/server.db" BIND_ADDR="127.0.0.1:$PORT" POW_BITS=8 RUST_LOG=warn SIGNUP_BURST=1000 SIGNUP_PER_HOUR=100000 \
  ATTACHMENT_DIR="$DIR/att" "$BIN/tree-server" &
SERVER=$!
# Wait for the server (up to 30 s; a busy machine starts it slowly).
i=0
until curl -s -o /dev/null "http://127.0.0.1:$PORT/"; do
  i=$((i + 1)); [ "$i" -lt 60 ] || { echo "server did not start"; exit 1; }
  sleep 0.5
done
curl -fsS -X POST -H "X-Tree-Admin: $TOKEN" "http://127.0.0.1:$PORT/v1/features/server.new_account_limits/release" >/dev/null
# The bot platform starts released on a new server; the bot tests need it.
curl -fsS -X POST -H "X-Tree-Admin: $TOKEN" "http://127.0.0.1:$PORT/v1/features/server.bot_platform/apply" >/dev/null
cd apps/desktop
TREE_URL="http://127.0.0.1:$PORT" TREE_ADMIN="$TOKEN" gradle -q --no-daemon test
echo "desktop model tests passed"
