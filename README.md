# <img src="oap_logo.png" width="165" height="90"> Open Application Platform

A light-weight application framework to build high performant and distributed java applications.

## Modules

| Module | Description                \                                                                                 |
|---|-------------------------------------------------------------------------------------------------------------|
| [oap-application](oap-application/oap-application/README.md) | IoC/DI Kernel — discovers services from HOCON descriptors, wires dependencies, manages start/stop lifecycle |
| [oap-stdlib](oap-stdlib/README.md) | Core utilities — `Binder` (JSON/HOCON/YAML/XML), `Files`, `IoStreams`, `Cuid`, `Dates`, `Stream`, `Result`  |
| [oap-http](oap-http/README.md) | Undertow-based HTTP server with named ports, PNIO high-performance pipeline, and HTTP client                |
| [oap-ws](oap-ws/README.md) | Annotation-driven web services (`@WsMethod`, `@WsParam`) with session and interceptor support               |
| [oap-jpath](oap-jpath/README.md) | JPath expression language for navigating object graphs: `${var.field.method().array[n]}`                    |
| [oap-formats](oap-formats/README.md) | Template engine, TSV/CSV parsing, JSON schema validation, and log streaming                                 |
| [oap-statsdb](oap-statsdb/README.md) | Distributed in-memory statistics tree with hierarchical rollup and MongoDB persistence                      |
| [oap-message](oap-message/README.md) | Reliable binary message delivery with disk spill, retry, and MD5-based deduplication                        |
| [oap-storage](oap-storage/README.md) | In-memory object store (`MemoryStorage`) with MongoDB sync and cloud object storage                         |
| [oap-highload](oap-highload/README.md) | CPU affinity utility for pinning threads to specific CPU cores                                              |
| [oap-mail](oap-mail/README.md) | Email sending via SMTP and SendGrid with a persistent delivery queue                                        |
| [oap-notification](oap-notification/README.md) | Pub/sub notification delivery via a pluggable `NotificationTransport` (MQTT provided)                       |

## Guides

| Guide | Description |
|---|---|
| [Ext — Pluggable Field Extensions](oap-stdlib/README-extension.md) | Attach pluggable typed sub-objects to bean fields via `oap.json.ext.Ext`; covers JSON deserialization and template engine integration |
| [Testing](docs/testing.md) | Fixture lifecycle, `KernelFixture`, assertion helpers, MongoDB/S3 mocks, and benchmark harness |

## Related Projects

| Project | Description |
|---|---|
| [oap-config](https://github.com/oaplatform/config) | HOCON-based configuration library used by the Kernel to parse `oap-module.oap` / `application.conf` |
| [oap-config-plugin](https://github.com/oaplatform/intellij-hocon) | IntelliJ IDEA plugin: HOCON language support (syntax highlighting, references) |
| [oap-application-plugin](https://github.com/oaplatform/oap-application-plugin) | IntelliJ IDEA plugin: navigation/completion for OAP Kernel service definitions |

---

## Dictionary enum generation

The Maven plugins (`oap:generate`, `oap:startup-scripts`, `oap:copy`, `oap-ws-openapi:openapi`) were removed
with the move to Gradle; the last release that contains them is 25.16.0.
The dictionary → Java enum algorithm of `oap:generate` is specified in
[oap-stdlib/README-dictionary.md](oap-stdlib/README-dictionary.md)
(packed into the `oap-stdlib` jar as `META-INF/ai/oap-stdlib-dictionary.md`).
