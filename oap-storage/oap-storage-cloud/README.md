# oap-storage-cloud

Provider-agnostic cloud object storage API for the OAP platform. A single `FileSystem` facade dispatches to pluggable backends (AWS S3, Google Cloud Storage, Azure Blob, local filesystem) selected by URI scheme. Depends on: `oap-stdlib`.

## `CloudURI`

Every path is represented as a `CloudURI`, addressed by **configurationId**, not by backend/container directly:

```
fs://configurationId/path/to/object
  │         │              │
  │         │              └─ object key (no leading slash)
  │         └─ named target: resolves to a backend scheme + connection (container) via config
  └─ fixed literal scheme
```

The configurationId is the only thing the URI carries — which backend scheme it maps to (`s3`, `ftp`, `smb`, ...) and which concrete connection (bucket, host[:port], host[:port]/share, ...) it uses are both resolved from `FileSystemConfiguration` at call time (see below).

| Scheme | Backend |
|---|---|
| `s3` | AWS S3 (requires `oap-storage-cloud-aws-s3` on classpath) |
| `gcs` | Google Cloud Storage |
| `ab` | Azure Blob Storage |
| `file` | Local filesystem |
| `ftp` | FTP (requires `oap-storage-cloud-ftp` on classpath) |
| `ftps` | FTP over TLS (requires `oap-storage-cloud-ftp` on classpath) |
| `smb` | SMB/CIFS (requires `oap-storage-cloud-smb` on classpath) |

```java
CloudURI uri = new CloudURI( "fs://my-configuration-id/data/report-2024-06-01.json" );
// uri.configurationId = "my-configuration-id"
// uri.path            = "data/report-2024-06-01.json"

// equivalent, canonical constructor
CloudURI uri2 = new CloudURI( "my-configuration-id", "data/report-2024-06-01.json" );

// Builder-style copies
CloudURI other = uri.withPath( "data/report-2024-06-02.json" );
CloudURI otherConfigurationId = uri.withConfigurationId( "other-configuration-id" );
```

### Migrating a legacy `scheme://container/path` string

`FileSystem.resolve(configurationId, String)` accepts the old `scheme://container/path` shape (as used before configurationIds existed) and tags the result with the given `configurationId` directly — the URI's container doesn't need to be registered in config at all:

```java
CloudURI uri = fileSystem.resolve( "my-configuration-id", "s3://my-bucket/data/report-2024-06-01.json" );
```

Always throws for `file://...` (local paths have no container to match against — use `fs://file/<path>` or `new CloudURI("file", path)` directly). `fs://...` input passes straight through to `new CloudURI(uri)`, with its embedded alias replaced by `configurationId`.

## `FileSystemConfiguration`

Holds per-scheme, per-configurationId, and global-default credentials and settings. Keys follow the pattern:

```
fs.<scheme>.<property>[.<configurationId>]
fs.default.<property>
```

Looking up a property for a given `(scheme, configurationId)` tries, in order:
1. `fs.<scheme>.<property>.<configurationId>` — configurationId-specific override
2. `fs.<scheme>.<property>` — scheme-wide default
3. `fs.default.<property>` — global fallback, for any property, across every scheme

`fs.default.*` is entirely optional — there's no required key under it, and a config with no `fs.default.*` at all is perfectly valid.

### Key charset

Every dot-separated part of an `fs.*` key may contain only letters, digits, and single underscores as internal separators. No hyphens, no leading/trailing/double underscore.

- `fs.a_b.a_b.d` — valid
- `fs.a.b-g` — invalid (hyphen)
- `fs.a__b` — invalid (double underscore)

### Overriding via system properties and environment variables

Any `fs.*` key can also be supplied as a JVM system property or an OS environment variable, without touching the map/HOCON config — useful for ops-level overrides. Priority, highest first:

1. Environment variable
2. JVM system property
3. The `Map`/HOCON passed to the constructor

System properties are matched by literal `fs.` prefix and used as-is, no translation:

```bash
java -Dfs.s3.container=override-bucket -jar app.jar
```

Environment variables use conventional `FS_...` naming and are decoded back into a dotted key: `.` in the key becomes a single `_` in the env name, and a literal `_` already in the key becomes `__` in the env name.

| Property | Env variable |
|---|---|
| `fs.a.b.d` | `FS_A_B_D` |
| `fs.a.b.d_f` | `FS_A_B_D__F` |

```bash
export FS_S3_CONTAINER=override-bucket
```

### ConfigurationIds

A configurationId is a named target (a backend scheme + connection). It's **detected from configuration** — no separate declaration list, and every caller states the configurationId it means explicitly (`FileSystem` has no notion of "the default one"):

- Any configurationId is registered the moment it appears in a `fs.<scheme>.container.<configurationId>` key — `container` is the anchor property every configurationId needs to actually connect to something, so declaring it is what makes the configurationId exist.
- A bare configurationId equal to an installed backend's scheme name (`fs://ftp/...`, `fs://file/...`) resolves implicitly with **zero** configurationId-related config, so single-target setups need nothing beyond the scheme-wide properties.
- `FileSystemConfiguration.required(String configurationId)` validates up front that a configurationId is registered to some scheme, throwing `CloudException` immediately if not.

```java
FileSystemConfiguration config = new FileSystemConfiguration( Map.of(
    // S3 credentials (apply to every configurationId on this scheme unless overridden per-configurationId)
    "fs.s3.identity",   "AKIAIOSFODNN7EXAMPLE",
    "fs.s3.credential", "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY",
    "fs.s3.region",     "us-east-1",
    "fs.s3.container",  "my-bucket"
    // "s3" is both the scheme and the configurationId here (self-name convention) — no further registration needed
) );
```

Values support `${env.VAR_NAME}` and `${system.property}` substitution.

### Multi-configurationId example

```
fs.ftp.container   = ftp.example.com:21
fs.ftp.identity    = shared-user
fs.ftp.credential  = shared-pass

# the primary account: container is repeated so this configurationId gets registered
fs.ftp.container.primary    = ftp.example.com:21

# a second account on the same server: only identity/credential differ,
# container is repeated so this configurationId gets registered
fs.ftp.container.secondary  = ftp.example.com:21
fs.ftp.identity.secondary   = other-user
fs.ftp.credential.secondary = other-pass
```

`fs://primary/...` connects as `shared-user`; `fs://secondary/...` connects to the same host as `other-user`.

### OAP module configuration

```hocon
name = my-app
dependsOn = [oap-storage-cloud]

services {
  oap-storage-cloud.oap-cloud-configuration.parameters {
    configuration {
      fs.s3.identity   = ${?AWS_ACCESS_KEY_ID}
      fs.s3.credential = ${?AWS_SECRET_ACCESS_KEY}
      fs.s3.region     = us-east-1
      fs.s3.container  = my-bucket
    }
  }
}
```

## `FileSystem`

Stateless facade that routes calls to the right backend by resolving the URI's configurationId to a scheme (via `FileSystemConfiguration`, falling back to an installed backend's scheme name for a bare self-named configurationId). Backend instances are cached and closed with `FileSystem.close()`, keyed by `scheme://configurationId` — every backend is configurationId-scoped, since configurationId is the stable per-connection identity (this also means two configurationIds on the same S3 bucket with different credentials get independent cached clients, not a shared one).

```java
FileSystem fs = new FileSystem( config );

// Upload
CloudURI dest = new CloudURI( "fs://my-configuration-id/reports/2024-06-01.json" );
fs.upload( dest, BlobData.builder()
    .content( jsonBytes )
    .tags( Map.of( "env", "prod" ) )
    .build() );

// Download to local path
fs.downloadFile( dest, Path.of( "/tmp/report.json" ) );

// Stream read
try( InputStream in = fs.getInputStream( dest ) ) { ... }

// Stream write
try( OutputStream out = fs.getOutputStream( dest, Map.of() ) ) { ... }

// Copy between URIs (may cross backends)
fs.copy( src, dest, Map.of( "copied", "true" ) );

// List objects
PageSet<? extends FileSystem.StorageItem> page = fs.list(
    new CloudURI( "my-configuration-id", "reports/" ),
    ListOptions.builder().maxResults( 100 ).build()
);

// Metadata only (no download)
FileSystem.StorageItem meta = fs.getMetadata( dest );
// meta.getName(), meta.getSize(), meta.getLastModified(), meta.getETag(), meta.getContentType()

// Build a CloudURI for a given configurationId
CloudURI defaultUri = fs.getDefaultURL( "my-configuration-id", "reports/today.json" );

// Migrate a legacy scheme://container/path string to a configurationId-based CloudURI
CloudURI legacyResolved = fs.resolve( "my-configuration-id", "s3://my-bucket/reports/today.json" );
```

### Operations reference

All methods are synchronous/blocking.

| Method | Description |
|---|---|
| `getInputStream(uri)` | Open object for reading |
| `getOutputStream(uri, tags)` | Open object for writing |
| `upload(uri, blobData)` | Write bytes / stream with optional tags |
| `downloadFile(uri, localPath)` | Save object to a local file |
| `copy(src, dest, tags)` | Cross-backend copy via stream |
| `list(uri, options)` | List objects under a prefix; returns `PageSet` |
| `getMetadata(uri)` | Fetch object metadata without body |
| `blobExists(uri)` | Check whether an object exists |
| `deleteBlob(uri)` | Delete a single object |
| `containerExists(uri)` | Check whether a bucket/container exists |
| `createContainer(uri)` | Create a bucket/container |
| `deleteContainer(uri)` | Delete an empty bucket/container |
| `deleteContainerIfEmpty(uri)` | Delete only if empty; returns `boolean` |
| `getDefaultURL(configurationId, path)` | Build a `CloudURI` for the given configurationId, normalizing path separators |
| `resolve(configurationId, legacyUri)` | Map a legacy `scheme://container/path` string onto the given configurationId |
| `toLocalFileURI(configurationId, path)` | Convert a `java.nio.Path` or `String` to a `fs://<configurationId>/...` `CloudURI` for the given `file` configurationId |

## Caching

A configurationId can be declared as a read-through/write-back cache for another configurationId:

```
fs.<cacheScheme>.cache.get.<cacheConfigurationId> = <targetConfigurationId>[,<targetConfigurationId>...]
```

Declared under the **cache configurationId's own scheme** — same place `filesystem.basedir.<id>`/`container.<id>` live for that configurationId.

```
fs.file.container.fs: ""
fs.file.filesystem.basedir.fs: "/tmp"

fs.file.container.cachefs: ""
fs.file.filesystem.basedir.cachefs: "/cache"
fs.file.cache.get.cachefs: "fs"
```

Here `cachefs` (basedir `/cache`) is the cache for `fs` (basedir `/tmp`). The cache configurationId can be any scheme, independent of the target's scheme — a typical setup caches a remote configurationId (`s3`/`ftp`/`smb`) behind a local `file` one; the example above just uses `file` on both sides.

The cache-side path is namespaced by the source configurationId: `fs://fs/a/b/c/file.txt` caches to `fs://cachefs/fs/a/b/c/file.txt` (not `fs://cachefs/a/b/c/file.txt`), so one cache configurationId can safely back multiple distinct source configurationIds without their paths colliding.

`cache.get.<cacheConfigurationId>`'s value can list several target configurationIds separated by commas — `fs.file.cache.get.cachefs = "fs1,fs2,fs3"` makes `cachefs` the cache for `fs1`, `fs2`, and `fs3` all at once, each still isolated under its own namespaced subpath (`fs://cachefs/fs1/...`, `fs://cachefs/fs2/...`, `fs://cachefs/fs3/...`).

### Cache-aware operations

Only read paths that resolve a source `CloudURI`, plus delete, consult the cache — everything else (`upload`, `getOutputStream`, `list`, `getMetadata`, `blobExists`, container operations, ...) is unaffected:

| Method | Behavior |
|---|---|
| `getInputStream(uri)` | Reads through the cache configurationId if one is configured for `uri`'s configurationId |
| `downloadFile(uri, path)` | Same |
| `copy(source, dest, tags)` | Same, when `source` is a `CloudURI` (not a local `Path`/`File`) |
| `deleteBlob(uri)` | Deletes from `uri`'s configurationId, then also deletes the cached copy if one exists |

### Read-through / refresh behavior

Every cache-aware read compares metadata (`getMetadata(...).getLastModified()`) on the target against the cached copy:

- No cache configured for the configurationId → behaves exactly as without caching.
- Cache copy missing → populated by streaming from the target into the cache configurationId, then served from there.
- Cache copy present and the target's `lastModified` is **not** newer → served straight from the cache, without touching the target's data (only its lightweight metadata was fetched).
- Cache copy present but the target has been modified since → the cache is refreshed (re-streamed from the target) before being served.
- Target no longer exists but a cache copy does → the (now stale, but only source-of-truth's) cached copy is served as-is rather than erroring.

### Delete propagation

`deleteBlob(uri)` also deletes the cached copy (if any) after deleting `uri` itself, so a deleted file doesn't linger in the cache.

## `FileSystemCloudApi`

Interface implemented by each backend. Register a new implementation by placing a `cloud-service.properties` file on the classpath:

```properties
# cloud-service.properties
s3=com.example.MyS3CloudApi
```

The class must have a constructor `(FileSystemConfiguration, String configurationId)` — each backend resolves its own connection details (bucket, host[:port], ...) from config via `fileSystemConfiguration.getOrThrow(scheme, configurationId, "container")`, rather than receiving them pre-parsed.

Every method is a required synchronous, blocking method.

## Backends

| Scheme | Module |
|---|---|
| `s3://` | [oap-storage-cloud-aws-s3](../oap-storage-cloud-aws-s3/README.md) |
| `ftp://`, `ftps://` | [oap-storage-cloud-ftp](../oap-storage-cloud-ftp/README.md) |
| `smb://` | [oap-storage-cloud-smb](../oap-storage-cloud-smb/README.md) |
