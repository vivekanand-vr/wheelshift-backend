# S3 Storage and Migration Guide

WheelShift stores file bytes through a `FileStorageBackend` chosen by `file.storage.type`:

| `file.storage.type` | Backend | Where the bytes live |
|---|---|---|
| `local` (default) | `LocalFileStorageBackend` | `file.storage.base-path` on the server's disk |
| `s3` | `S3FileStorageBackend` | an S3 bucket, or an S3-compatible store (MinIO, Cloudflare R2, …) |

Everything else is the same for both: metadata stays in `file_metadata`, entities keep file IDs, and every `*Url` in
API responses is still the app-signed link `/api/v1/files/public/{fileId}?exp=…&sig=…`. Downloads always stream
through the application, so objects in the bucket stay **private** and the signed-URL and permission rules do not
change. Every upload, view, download and soft delete is recorded in `file_access_logs` (see [README](./README.md)).

The object key of a file is its `file_metadata.storage_path` (e.g. `images/3f1c….jpg`), which is also its path
relative to `file.storage.base-path` in local mode.

## Configuration

```properties
file.storage.type=s3
file.storage.s3.bucket-name=${S3_BUCKET_NAME}
file.storage.s3.region=${AWS_REGION:ap-south-1}
# Both empty = the default AWS credentials chain (IAM role, environment, profile)
file.storage.s3.access-key=${AWS_ACCESS_KEY:}
file.storage.s3.secret-key=${AWS_SECRET_KEY:}
# S3-compatible stores only
file.storage.s3.endpoint=${S3_ENDPOINT:}
file.storage.s3.path-style-access=${S3_PATH_STYLE_ACCESS:false}
# HeadBucket check at startup (default true)
file.storage.s3.verify-on-startup=true
```

The `prod` profile defaults to `FILE_STORAGE_TYPE=s3`.

**Startup fails fast** (the application does not start) when:
- `file.storage.type` is neither `local` nor `s3`;
- `type=s3` and the bucket name or region is missing;
- only one of access key / secret key is set;
- the bucket is not reachable with the configured credentials (with `verify-on-startup=true`).

The credentials need `s3:PutObject`, `s3:GetObject`, `s3:DeleteObject` and `s3:ListBucket` (for HeadBucket/HeadObject)
on the bucket.

## Local storage in containers

With `type=local`, `/app/uploads` (the prod default `file.storage.base-path`) is declared a `VOLUME` in the
Dockerfile. **Mount persistent storage there**, otherwise every redeploy loses the uploads, and several instances do
not share them. Use S3 when you run more than one instance.

## Migrating existing local files to S3

1. Create the bucket and credentials.
2. Copy the files (keys = relative paths, so `file_metadata` needs no change):
   ```bash
   scripts/migrate-uploads-to-s3.sh /path/to/uploads my-bucket --dryrun   # check
   scripts/migrate-uploads-to-s3.sh /path/to/uploads my-bucket            # copy
   # S3-compatible: add --endpoint-url https://minio.example.com
   ```
3. Run the script again right before switching, for files uploaded in between.
4. Set `FILE_STORAGE_TYPE=s3` and the bucket settings, restart, and download a few files to verify.
5. Keep the local copy until you are satisfied; the script never deletes anything.

## Not implemented

- A `hybrid` mode (read from both). Migrate with the script instead.
- Redirecting downloads to S3 pre-signed URLs or a CDN (`file.storage.s3.public-url` is no longer used). Downloads
  stream through the application.
- An integration test against MinIO/LocalStack; the S3 backend is unit-tested with a mocked client.
