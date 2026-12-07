# oap-storage-cloud-aws-s3

AWS S3 backend for [oap-storage-cloud](../oap-storage-cloud/README.md).

Add the `oap-storage-cloud-aws-s3` artifact to your dependencies. The `s3://` scheme is registered automatically via `cloud-service.properties` — no additional wiring is needed.

Required configuration keys for S3 (each supports the configurationId-override / scheme-wide / `fs.default.*` fallback chain):

| Key | Description |
|---|---|
| `fs.s3.container` | Bucket name |
| `fs.s3.identity` | AWS access key ID |
| `fs.s3.credential` | AWS secret access key |
| `fs.s3.region` | AWS region (e.g. `us-east-1`) |
| `fs.s3.endpoint` | Override endpoint URL (e.g. for LocalStack); when set, path-style access is forced automatically |
| `fs.s3.filesystem.basedir` | Optional key prefix within the bucket; every object key is resolved as `<basedir>/<path>` and `list()` results are returned relative to it, same as `file`'s `filesystem.basedir` |

Backed by the AWS SDK v2 `S3Client`, built with `Apache5HttpClient`.

## Credentials and region

- `fs.s3.identity`/`fs.s3.credential` are optional — when either is missing, the client falls back to the AWS SDK's default credential provider chain (environment variables, `~/.aws/credentials`, EC2/ECS instance profile, ...) instead of static credentials.
- Region resolution order: `fs.s3.region` → the `AWS_REGION` environment variable → `Region.AWS_GLOBAL` if neither is set.

## `toUri()`

Renders a real, fetchable HTTP(S) URL rather than an `s3://bucket/key`-style pseudo-URI:
- `fs.s3.endpoint` set (e.g. LocalStack/MinIO) → `<endpoint>/<bucket>/<path>` (path-style, matching the `forcePathStyle(true)` the client itself uses when an endpoint override is configured).
- No endpoint → `https://s3.<region>.amazonaws.com/<bucket>/<path>`, or `https://s3.amazonaws.com/<bucket>/<path>` when no region resolved either.

## Multipart upload

`getOutputStream(uri, tags)` and streamed `upload(uri, blobData)` (an `InputStream` `BlobData`) both write through an internal `MultipartUploadOutputStream`, buffering up to 5 MB (`PART_SIZE`) per part:
- Content that never exceeds one 5 MB buffer is sent as a single `PutObject` on `close()` — no multipart upload is started for small objects.
- Once a second part is needed, a multipart upload is created lazily on the first buffer flush, and `close()` completes it with all uploaded parts.
- Any SDK failure mid-upload aborts the in-progress multipart upload (`AbortMultipartUploadRequest`) before the `CloudException` propagates.

## Other S3-specific notes

- Unlike FTP/SMB, S3 supports object tagging — `BlobData.tags` (or `getOutputStream`'s `tags` parameter) are attached to the object via `PutObject`/`CreateMultipartUpload` tagging, for every upload path.
- `deleteContainer(uri)` lists and deletes **every** object in the bucket (not scoped to `filesystem.basedir`) before deleting the bucket itself — it ignores `uri`'s path entirely.
- `deleteContainerIfEmpty(uri)` distinguishes "bucket not empty" from other failures by matching the AWS error message text, returning `false` only for that case; anything else throws `CloudException`.
