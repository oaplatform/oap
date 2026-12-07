# oap-http

HTTP server and client infrastructure for the OAP platform. Provides an Undertow-based server with named ports, a high-performance non-blocking pipeline, Prometheus metrics exporters, and test utilities.

## Sub-modules

| Module | Description | Depends on |
|---|---|---|
| [oap-http](oap-http/README.md) | `NioHttpServer`, `OapHttpClient`, `HealthHttpHandler`, `HttpServerExchange` | — |
| [oap-pnio-v3](oap-pnio-v3/README.md) | High-performance non-blocking pipeline (`PnioHttpHandler`, `PnioExchange`) | `oap-http` |
| [oap-http-prometheus](oap-http-prometheus/README.md) | Prometheus scrape endpoint, JVM metrics, application info exporter | `oap-http` |
| [oap-http-test](oap-http-test/README.md) | `HttpAsserts`, `HttpServerExchangeStub`, `MockHttpContext` | `oap-http` |

## Quick start

Add `oap-http` to the module's `dependsOn`, reference `<modules.oap-http.oap-http-server>` and bind a handler: see [OAP Module Integration](oap-http/README.md#oap-module-integration).

## Optional add-ons

| Need | Add module |
|---|---|
| High-performance non-blocking pipeline | `oap-pnio-v3` |
| Prometheus metrics scrape endpoint | `oap-http-prometheus` |
| HTTP assertions in tests | `oap-http-test` |
