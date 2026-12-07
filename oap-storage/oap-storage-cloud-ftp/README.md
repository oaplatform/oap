# oap-storage-cloud-ftp

FTP/FTPS backend for [oap-storage-cloud](../oap-storage-cloud/README.md).

Add the `oap-storage-cloud-ftp` artifact to your dependencies. The `ftp://` and `ftps://` schemes are registered automatically via `cloud-service.properties`.

Unlike `file`, FTP/FTPS **require** a container: `fs.ftp.container[.<configurationId>]` (`host[:port]`) identifies the FTP server a configurationId connects to. `getOrThrow` throws `CloudException` if no container can be resolved for the configurationId.

Each distinct configurationId gets its own pooled connection set — two configurationIds pointing at different hosts (or even the same host with different credentials) never share a connection pool.

FTP control connections (TCP connect + login) are pooled per backend instance using [Apache Commons Pool 2](https://commons.apache.org/proper/commons-pool/) — operations borrow a connection from the pool and return it when done instead of reconnecting/logging in on every call. Pooled connections are validated with an FTP `NOOP` before reuse, so idle connections dropped by the server/firewall are transparently replaced.

Required/optional configuration keys (each supports the configurationId-override / scheme-wide / `fs.default.*` fallback chain):

| Key | Description |
|---|---|
| `fs.ftp.container` | `host[:port]` of the FTP server (default port `21`) |
| `fs.ftp.identity` | FTP username (default `anonymous`) |
| `fs.ftp.credential` | FTP password |
| `fs.ftp.passive_mode` | `true`/`false` (default `true`) |
| `fs.ftp.remove_empty_folders` | `true` to delete now-empty parent directories after a blob delete (default `false`) |
| `fs.ftp.pool_max_size` | Max pooled FTP connections per backend instance (default `8`) |
| `fs.ftp.pool_max_wait_millis` | Max time to wait for a pooled connection before failing, in milliseconds (default `30000`) |
| `fs.ftp.connect_timeout_millis` | TCP connect timeout, in milliseconds (default `30000`) |
| `fs.ftp.default_timeout_millis` | Timeout applied to the socket immediately after connecting, before login, in milliseconds (default `30000`) |
| `fs.ftp.so_timeout_millis` | Timeout while waiting for control-connection responses, in milliseconds (default `30000`) |
| `fs.ftps.tls_mode` | `explicit` (default) or `implicit` |
| `fs.ftps.trust_all` | `true` to skip server certificate validation (e.g. self-signed certs in tests) |
| `fs.ftp.filesystem.basedir` | Optional remote path prefix; every path is resolved as `<basedir>/<path>` and `list()` results are returned relative to it, same as `file`'s `filesystem.basedir` |

```java
CloudURI dest = new CloudURI( "fs://my-ftp-configuration-id/reports/2024-06-01.json" );
fs.upload( dest, BlobData.builder().content( jsonBytes ).build() );
```

## Per-configurationId FTP configuration overrides

Declaring `fs.ftp.container.<configurationId>` registers `<configurationId>` and gives it its own connection target; pairing it with `fs.ftp.identity.<configurationId>`/`fs.ftp.credential.<configurationId>` gives that configurationId its own credentials too (see the [multi-configurationId example](../oap-storage-cloud/README.md#multi-configurationid-example) above). Since the lookup mechanism probes exact key strings rather than positionally splitting stored keys, configurationId names need no dot-escaping, unlike the old per-container scheme:

```
fs.ftp.container.reporting-server = ftp.server1.example.com:21
fs.ftp.identity.reporting-server  = as
```

A configurationId-specific entry overrides `fs.ftp.<property>` only for that exact configurationId; other configurationIds on the same scheme keep falling back to the scheme-wide default, and ultimately to `fs.default.<property>`.

`createContainer`/`deleteContainerIfEmpty` always return `false`, and `deleteContainer` throws `CloudException` — there's no container to create or delete. FTP also has no object-tagging concept, so tags passed to `upload`/`getOutputStream` are ignored.

## Streaming, auto-mkdir, and pool health

- `getInputStream`/`getOutputStream` wrap the raw FTP data-connection stream; on `close()` they call `completePendingCommand()` and return the borrowed connection to the pool healthy, or invalidate it, based on that result — an incomplete/broken transfer drops the connection instead of poisoning future borrows.
- `getOutputStream`, `upload`, and `copy`'s destination side all create any missing remote parent directories automatically — no separate mkdir call needed.
- `copy(source, destination)` borrows two pooled connections at once (source and destination) and streams between them — `fs.ftp.pool_max_size` must be at least 2 for `copy` to succeed without waiting on itself.

## `list()` is not server-paginated

Unlike S3, FTP has no native continuation-token listing: `list()` walks the entire directory tree recursively into memory first, sorts it, and only then applies `continuationToken`/`maxKeys` as an in-memory skip/limit. Fine for moderate directory sizes; a very large tree is read in full on every `list()` call regardless of `maxKeys`.

## `remove_empty_folders` cleanup depth

On delete, if enabled, empty parent directories are removed one level at a time, walking upward only as far as the configured `filesystem.basedir` (or the FTP root if no basedir is set) — `basedir` itself is never removed.

## Lazy modification time

`getMetadata(uri)` and each `list()` result compute `getLastModified()` lazily and only once, via a separate FTP `MDTM` command (borrowing another pooled connection) issued the first time it's actually read — not eagerly during the directory walk.
