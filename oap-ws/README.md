# oap-ws

HTTP web service framework for the OAP platform. Provides annotation-driven endpoint declaration, session management, interceptors, validation, OpenAPI generation, SSO/JWT security, and file upload/download — all wired through the OAP Kernel with zero servlet-container boilerplate.

## Sub-modules

| Module | Description | Depends on |
|---|---|---|
| [oap-ws](oap-ws/README.md) | Core framework: `@WsMethod`, `@WsParam`, `WebServices`, `SessionManager`, validation | `oap-http` |
| [oap-ws-admin-ws](oap-ws-admin-ws/README.md) | Built-in admin endpoints: log level control, JPath queries, JSON schema lookup | `oap-ws` |
| [oap-ws-api-api](oap-ws-api-api/README.md) | Shared API descriptor contracts (`Info`, `@OpenApiIgnore`) | `oap-ws` |
| [oap-ws-api-ws](oap-ws-api-ws/README.md) | HTTP endpoint that exposes the service registry as JSON (`GET /system/api`) | `oap-ws` |
| [oap-ws-file-ws](oap-ws-file-ws/README.md) | File upload and download over HTTP with multi-bucket storage | `oap-ws` |
| [oap-ws-openapi-annotations](oap-ws-openapi-annotations) | `@OpenApiIgnore` annotation (classes, methods, fields, getters) excluded from OpenAPI output | — |
| [oap-ws-openapi](oap-ws-openapi/README.md) | Core OpenAPI 3.x generation library (`OpenapiGenerator`, `WebServicesWalker`), with error responses and interceptor codes read from bytecode | `oap-ws`, `oap-ws-openapi-annotations` |
| [oap-ws-openapi-ws](oap-ws-openapi-ws/README.md) | HTTP endpoint that serves the generated OpenAPI spec (`GET /system/openapi`) | `oap-ws`, `oap-ws-api-ws` |
| [oap-ws-sso-api](oap-ws-sso-api/README.md) | SSO contracts + interceptors: `@WsSecurity`, JWT, API key, throttle-login | — |
| [oap-ws-sso](oap-ws-sso/README.md) | `AbstractSecureWS` base class for secured web services | `oap-ws-sso-api` |
| [oap-ws-test](oap-ws-test/README.md) | TestNG assertion helpers for validation errors | `oap-ws` |

## Quick start

Add `oap-ws` to the module's `dependsOn`, annotate the class with `@WsMethod`/`@WsParam` and register it with a `ws-service` block: see [Declaring a Web Service](oap-ws/README.md#declaring-a-web-service).

## Optional add-ons

| Need | Add module |
|---|---|
| Runtime API introspection | `oap-ws-api-ws` |
| OpenAPI / Swagger spec served at runtime | `oap-ws-openapi-ws` |
| OpenAPI spec generated at build time | `oap-ws-openapi` (`OpenapiGenerator` + `WebServicesWalker`, called from a build task) |
| JWT / API-key authentication (query params or headers) | `oap-ws-sso-api` |
| File upload / download | `oap-ws-file-ws` |
| Admin (log levels, JPath) | `oap-ws-admin-ws` |
