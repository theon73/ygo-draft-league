#!/bin/sh
# Dumps the database and uploads it to a private R2 bucket (YGO-93). Railway runs this on a cron schedule
# (.railway/railway.ts); the bucket's lifecycle rule deletes dumps after 30 days, which the privacy page promises.
# A non-zero exit marks the run as failed in Railway.
#
# Env: DATABASE_URL (postgresql://user:pass@host:port/db), R2_ENDPOINT (https://<account id>.r2.cloudflarestorage.com),
#      R2_BUCKET, R2_ACCESS_KEY_ID, R2_SECRET_ACCESS_KEY (a token for that bucket only).
set -eu
set -o pipefail

for v in DATABASE_URL R2_ENDPOINT R2_BUCKET R2_ACCESS_KEY_ID R2_SECRET_ACCESS_KEY; do
  eval "[ -n \"\${$v:-}\" ]" || { echo "Missing environment variable $v" >&2; exit 1; }
done

name="ygoleague-$(date -u +%Y-%m-%dT%H%MZ).dump"
file="/tmp/$name"

# Custom format: compressed, and pg_restore can restore all of it or single tables. Restore with --no-owner --no-acl
# (pg_dump ignores those for this format) so it goes into any database whatever its user is called: docs/deploy.md.
# Sign-in sessions aren't dumped, only their tables (YGO-294): a session id in a dump signs anyone in as that user,
# with no Google login. Restored, everyone signs in again.
pg_dump --format=custom --exclude-table-data='spring_session*' --file="$file" "$DATABASE_URL"
size=$(wc -c < "$file")
[ "$size" -gt 0 ] || { echo "pg_dump wrote an empty file" >&2; exit 1; }

export AWS_ACCESS_KEY_ID="$R2_ACCESS_KEY_ID" AWS_SECRET_ACCESS_KEY="$R2_SECRET_ACCESS_KEY" AWS_DEFAULT_REGION=auto
# Newer AWS CLIs add checksums R2 doesn't fully support; only where S3 requires them.
export AWS_REQUEST_CHECKSUM_CALCULATION=when_required AWS_RESPONSE_CHECKSUM_VALIDATION=when_required
# https://<endpoint>/<bucket>/<key>, like the backend's R2 client: no per-bucket DNS names needed.
aws configure set default.s3.addressing_style path
aws s3 cp "$file" "s3://$R2_BUCKET/daily/$name" --endpoint-url "$R2_ENDPOINT" --only-show-errors
rm -f "$file"

echo "Backup uploaded: daily/$name ($size bytes)"
