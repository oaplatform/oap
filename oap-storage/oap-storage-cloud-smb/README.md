# oap-storage-cloud-smb

SMB/CIFS backend for [oap-storage-cloud](../oap-storage-cloud/README.md).

Add the `oap-storage-cloud-smb` artifact to your dependencies. The `smb://` scheme (backed by [jcifs-ng](https://github.com/codelibs/jcifs)) is registered automatically via `cloud-service.properties`.

Like FTP, SMB **requires** a container, but `fs.smb.container[.<configurationId>]` is `host[:port]/share` (default port `445`) — the share is part of the container, not the path. `fs.smb.container = fileserver:445/reports` addresses share `reports` on `fileserver:445`; the object path is relative to that share. `getOrThrow` throws `CloudException` if no container (or no share segment within it) can be resolved for the configurationId.

Each configurationId gets its own backend instance holding one `CIFSContext` — jcifs-ng manages the underlying SMB session/connection reuse internally, so (unlike FTP) there's no separate connection-pool configuration. Two configurationIds never share a session, even if they point at the same share.

Required/optional configuration keys (each supports the configurationId-override / scheme-wide / `fs.default.*` fallback chain):

| Key | Description |
|---|---|
| `fs.smb.container` | `host[:port]/share` |
| `fs.smb.identity` | SMB username (default `guest`) |
| `fs.smb.credential` | SMB password |
| `fs.smb.domain` | NTLM domain/workgroup (default empty) |
| `fs.smb.filesystem.basedir` | Optional path prefix within the share; every path is resolved as `<basedir>/<path>` and `list()` results are returned relative to it, same as `file`'s `filesystem.basedir` |

```java
CloudURI dest = new CloudURI( "fs://my-smb-configuration-id/reports/2024-06-01.json" );
fs.upload( dest, BlobData.builder().content( jsonBytes ).build() );
```

`createContainer`/`deleteContainerIfEmpty` always return `false`, and `deleteContainer` throws `CloudException` — SMB shares aren't created/deleted through this client. SMB has no object-tagging concept, so tags passed to `upload`/`getOutputStream` are ignored.
