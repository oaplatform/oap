# oap-ws-openapi-ws

Serves a generated OpenAPI 3.x specification over HTTP at runtime. No Swagger annotations required — the spec is derived from `@WsMethod`, `@WsParam`, `@WsSecurity`, and `@OpenApiIgnore` annotations, the `ValidationErrors` and `Response` error codes in the code, and the interceptors of each service, all via reflection and bytecode.

Depends on: `oap-ws`, `oap-ws-api-ws`

## Endpoint

```
GET /system/openapi
```

Returns the OpenAPI 3.x YAML document describing the web services bound to the **same port** as this endpoint (except those marked `@OpenApiIgnore`). `OpenapiWS` only documents services reachable on its own port — it does not aggregate services from other ports.

```bash
curl http://localhost:8080/system/openapi
```

### Private (`httpprivate`) services

To document services bound to `httpprivate` (e.g. admin/internal endpoints), declare a second `OpenapiWS` instance with `port = httpprivate`:

```hocon
services {
  openapi-ws-private {
    implementation = oap.ws.openapi.OpenapiWS
    parameters {
      openapi = <modules.this.openapi>
      port = httpprivate
    }
    ws-service {
      path = system/admin/openapi
      port = httpprivate
    }
  }
}
```

```bash
curl http://localhost:8081/system/admin/openapi
```

## OAP Module Integration

```hocon
name = my-app
dependsOn = [oap-ws-openapi-ws]
```

Configure the API info block in `application.conf`:

```hocon
services {
  oap-ws-openapi-ws {
    openapi-info.parameters {
      title       = "My Service API"
      description = "Public API for My Service"
      version     = "1.0.0"
    }
  }
}
```

To let the error-response scanner follow a static call into your own shared validation helpers (see [`oap-ws-openapi`](../oap-ws-openapi/README.md#error-responses)), list their package prefixes — empty by default, so none are followed:

```hocon
services {
  oap-ws-openapi-ws {
    openapi.parameters.allowedStaticPackagePrefixes = [ "com.myapp." ]
  }
}
```

## Annotating endpoints

**Document a method:**

```java
@WsMethod( path = "/items", method = HttpMethod.GET, description = "List all items" )
public List<Item> list() { … }
```

**Document a parameter:**

```java
public List<Item> list(
    @WsParam( from = From.QUERY, description = "Filter by category" ) Optional<String> category
) { … }
```

**Exclude an endpoint from the spec:**

```java
@WsMethod( path = "/probe", method = HttpMethod.GET )
@OpenApiIgnore
public String healthProbe() { return "ok"; }
```

**Optional parameters** are automatically marked as not required in the spec; all other parameters are treated as required.

## Error responses

Each operation lists the error responses it can return, such as `400` from a `ValidationErrors` validator, `401` from `Response.build401()`, or `403` from an interceptor. The rules and sources are described in [`oap-ws-openapi`](../oap-ws-openapi/README.md#error-responses). Interceptor codes apply to every operation of the service that lists the interceptor in `ws-service.interceptors`.

## Comparison with oap-ws-api-ws

| | `oap-ws-openapi-ws` | `oap-ws-api-ws` |
|---|---|---|
| Format | OpenAPI 3.x (OAS) | OAP-native JSON |
| Tooling | Swagger UI, code generators | Internal only |
| Inclusion control | `@OpenApiIgnore` per method | All services |
| Schema | OAS `$ref` components | Simple type names |

Use `oap-ws-openapi-ws` for public APIs; use `oap-ws-api-ws` for lightweight internal introspection.

For **build-time** spec generation, use the `oap-ws-openapi` generator from a build task.
