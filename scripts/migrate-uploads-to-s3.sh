#!/usr/bin/env bash
# Copies files stored with file.storage.type=local into the S3 bucket used by file.storage.type=s3.
#
# The object key of each file is its file_metadata.storage_path (e.g. images/<uuid>.jpg), which is also its
# path relative to file.storage.base-path, so a plain sync of the uploads directory keeps every link working.
# Run it once before switching FILE_STORAGE_TYPE to s3 (and again right before the switch, for files uploaded
# in between). It never deletes anything in the bucket or locally.
#
# Usage:
#   scripts/migrate-uploads-to-s3.sh <uploads-dir> <bucket> [--endpoint-url URL] [--dryrun]
# Requires the AWS CLI (credentials from the usual AWS environment / profile).
set -euo pipefail

if [[ $# -lt 2 ]]; then
  echo "Usage: $0 <uploads-dir> <bucket> [extra aws s3 sync options, e.g. --endpoint-url URL --dryrun]" >&2
  exit 1
fi

UPLOADS_DIR="$1"
BUCKET="$2"
shift 2

if [[ ! -d "$UPLOADS_DIR" ]]; then
  echo "Uploads directory not found: $UPLOADS_DIR" >&2
  exit 1
fi

command -v aws >/dev/null 2>&1 || { echo "The AWS CLI (aws) is required" >&2; exit 1; }

echo "Syncing $UPLOADS_DIR -> s3://$BUCKET/"
aws s3 sync "$UPLOADS_DIR" "s3://$BUCKET/" --no-progress "$@"
echo "Done. Verify a few downloads, then set FILE_STORAGE_TYPE=s3."
