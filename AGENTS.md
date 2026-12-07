# AGENTS.md

This file provides guidance to AI coding agents when working with code in this repository.

## Build Commands

The build is Gradle (Kotlin DSL). On Windows use `gradlew.bat`.

```bash
# Build the entire project (compile, checkstyle, tests, jars)
./gradlew build

# Build and skip tests
./gradlew build -x test

# Build a single module (Gradle project name = artifactId)
./gradlew :oap-ws:build

# Install to ~/.m2 / publish to the repository
./gradlew publishToMavenLocal
./gradlew publish -Poap.repository.user=... -Poap.repository.password=...

# Regenerate an ANTLR parser (oap-jpath, oap-template, oap-application-cli)
./gradlew :oap-jpath:generateAntlr

# TeamCity: set the build number and the oap.project.version / oap.project.version.branch parameters
# (branch from the current git checkout; fails on detached HEAD)
./gradlew teamcityVersion -Pbuild.counter=%build.counter%

# TeamCity: publish a branch build under its branch version (-P overrides gradle.properties)
./gradlew publish -Pversion=%oap.project.version.branch%
```

Build layout:
- `settings.gradle.kts` — the module list; modules are flat Gradle projects, `projectDir` points into the nested directories.
- `gradle/libs.versions.toml` — all dependency versions (the former `oap.deps.*` properties and the `oap-dependencies` BOM).
- `build-logic/` — convention plugins `oap.java-convention` (Java 25, lombok, interp4j, TestNG, checkstyle, publishing; the former parent POM `oap.maven`) and `oap.antlr-convention`.
- A module `README.md` is packed into its jar as `META-INF/ai/<artifactId>.md`.

**Version bump:** every new PR (MR) increments the patch version of `version` in the root `gradle.properties` (e.g. `25.16.0` → `25.16.1`), once per PR, relative to the version on `master`. It is the only place to change.

Tests use **TestNG**. Failing tests do not fail the build by default (as Maven `testFailureIgnore`); use `-Poap.test.failOnError=true` to fail on red tests. The repository is `https://maven.xenoss.net/repository/oap-maven/`.

**Run tests via `intellij*` MCP tools** (e.g. `mcp__intellij__execute_run_configuration`) or `./gradlew :<module>:test --tests <class>`.

## Code Search

Use `intellij* mcp` refactoring tools for renames and moves of code symbols, for class, method, variables search

## Tech Stack

- **Language:** Java
- **Build:** Maven
- **Tests:** TestNG
- **Checkstyle:** https://raw.githubusercontent.com/oaplatform/oap-maven/master/.idea/checkstyle.xml

## Architecture Overview

OAP is a lightweight DI/IoC framework inspired by Erlang/OTP for building distributed Java applications. The core abstraction is the **Kernel** — a service container that wires components declared in `oap-module.oap` HOCON files.

### Module System

Each Maven submodule exposes services via `src/main/resources/META-INF/oap-module.oap`:

```hocon
name = my-module
dependsOn = [oap-http]

services {
  my-service {
    implementation = com.example.MyService
    parameters {
      port = 8080
      server = <modules.oap-http.oap-http-server>  # cross-module reference
      kernel = <kernel.self>                         # kernel self-reference
    }
    supervision.supervise = true  # start/stop managed by Kernel
  }
}
```

One Maven submodule can declare several oap modules: besides `META-INF/oap-module.oap`, every `META-INF/oap-module-<suffix>.oap` file is loaded as a separate module (e.g. `oap-module-services.oap` with `name = services`, `dependsOn = [my-module]`). `oap-module-ext.*` is reserved for kernel extensions.

Application startup is driven by `application.conf` (HOCON), which names the root modules:

```hocon
boot.main = my-module

services {
  my-module.my-service.parameters.port = 9090  # override per-environment
}
```

Service references use the syntax `<modules.{module-name}.{service-name}>`. Within the same module use `<modules.this.{service-name}>`. Abstract/interface services can be declared with `abstract = true` and resolved at runtime via `application.conf`.

Services implementing `Runnable` can be scheduled via `supervision.schedule = true` with `cron` or `delay` parameters. Services implementing `Closeable` are shut down by the Kernel.

### Key Modules

| Module                     | Role                                                                                      |
|----------------------------|-------------------------------------------------------------------------------------------|
| `oap-application`          | `Kernel` (IoC container), `ApplicationConfiguration`, service lifecycle                   |
| `oap-application-remote-capnproto` | Optional remoting codec `capnproto` (language independent, schema `remote.capnp`) |
| `oap-application-remote-flatbuffers` | Optional remoting codec `flatbuffers` (language independent, schema `remote.fbs`) |
| `oap-stdlib`               | Core utilities, JSON/HOCON binder, reflection, collections                                |
| `oap-stdlib-test`          | `KernelFixture`, `TestDirectoryFixture`, `Asserts`, `Ports` — test infrastructure         |
| `oap-http`                 | Undertow-based `NioHttpServer` (port 8080 http, 8081 httpprivate by default)              |
| `oap-http/oap-pnio-v3`     | High-performance non-blocking pipeline handler (`PnioExchange`, `PnioHttpHandler`)        |
| `oap-ws`                   | Annotation-driven web services (`@WsMethod`, `@WsParam`), `WebServices`, `SessionManager` |
| `oap-formats/oap-template` | Template engine                                                                           |
| `oap-formats`              | JSON, TSV, template engine, logstream (transactional file writing)                        |
| `oap-storage`              | Persistence: `oap-storage-mongo` (MongoDB), `oap-storage-cloud` (S3)                      |
| `oap-message`              | Binary messaging protocol (client/server)                                                 |
| `oap-statsdb`              | Statistics database                                                                       |
| `oap-mail`                 | Email via SMTP and SendGrid                                                               |
| `oap-jpath`                | JPath expression language for JSON/object navigation                                      |
| `oap-mcp`                  | `McpService` (SSE transport provider), `McpWS` (secured HTTP endpoint), `@McpTool`/`@McpPrompt`/`@McpToolParam`/`@McpPromptParam` annotations |
| `oap-mcp-admin`            | `McpLog` — MCP tools/prompts wrapping `LogWS` log-level management; `McpJPath` — MCP tools/prompts wrapping `JPathWS` for kernel service discovery and JPath queries |
| `oap-mcp-testing`          | Integration tests: `KernelFixture` + `HttpClientSseClientTransport` + API key auth        |

### Remoting (`oap-remote`)

A service implemented by an interface with a `remote { url, name, timeout, codec }` block is a proxy to a service of another Kernel (`POST /remote/` on `httpprivate`). `codec` is `java` (default, Java serialization), `capnproto` or `flatbuffers`; the last two need the `oap-application-remote-*` dependency, accept only generated Cap'n Proto/FlatBuffers types (no overloads) and are language independent: `remote.capnp`/`remote.fbs` are the contract for clients in other languages. Codecs implement `oap.application.remote.RemoteCodec` (`ServiceLoader`). Protocol: `oap-application/oap-application/README-remote.md`.

### Web Services (`oap-ws`)

Services are registered in `oap-module.oap` with a `ws-service` block:

```hocon
my-ws {
  implementation = com.example.MyWS
  ws-service {
    path = api/v1/resource
    port = httpprivate      # optional, defaults to main HTTP port
    sessionAware = true     # optional
    interceptors = [...]    # optional
  }
}
```

Endpoints are annotated Java methods:

```java
@WsMethod(path = "/items/{id}", method = HttpMethod.GET)
public Response getItem(@WsParam(from = From.PATH) String id) { /** code **/ }
```

`@WsParam` sources: `QUERY`, `PATH`, `BODY`, `HEADER`, `SESSION`, `COOKIE`.

### JPathWS (`/system/admin/jpath`)

Query parameter `query`:
- `module.service.instance.field` — JPath expression evaluated against the kernel service tree
- `*` — list all services as `["module.service", ...]` sorted alphabetically
- `*suffix` / `prefix*` / `*contains*` — glob filter applied to the full `module.service` name

### HTTP Server

`oap-http-server` (port 8080) serves public traffic. `httpprivate` (port 8081) serves admin/health endpoints (`/healtz`). Configuration in `oap-http`'s `oap-module.oap`.

### PNIO (`oap-http/oap-pnio-v3`)

`PnioExchange` is the high-performance request processing pipeline. Tasks are chained as `ComputeTask` (blocking) or `AsyncTask` (non-blocking). State flows through `ProcessState` (RUNNING → DONE/TIMEOUT/EXCEPTION/etc.).

### Testing

Integration tests use `KernelFixture` (from `oap-application-test`) to boot a real Kernel from test `application.conf` and `oap-module.oap` files:

```java
@Listeners(Fixtures.class)
public class MyTest {
    @Fixture
    private final KernelFixture kernel = new KernelFixture(
        testDirectoryFixture,
        Resources.url(MyTest.class, "application.conf").orElseThrow()
    );

    @Test
    public void test() {
        MyService svc = kernel.service("my-module", "my-service");
    }
}
```

Available test variables injected by `AbstractKernelFixture`: `TEST_HTTP_PORT`, `TEST_DIRECTORY`, `TEST_RESOURCE_PATH`, `TEST_HTTP_PREFIX`.

## checkstyle
- https://raw.githubusercontent.com/oaplatform/oap-maven/master/.idea/checkstyle.xml

