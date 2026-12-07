# oap-remote

Remoting calls a service of another Kernel through a Java interface proxy over HTTP.
The wire format is chosen per client by a **codec**:

| codec         | module (dependency)                     | Content-Type                           | other languages |
|---------------|-----------------------------------------|----------------------------------------|-----------------|
| `java`        | built into `oap-application` (default)  | `application/octet-stream`             | no              |
| `capnproto`   | `oap:oap-application-remote-capnproto`  | `application/x-oap-remote-capnproto`   | yes             |
| `flatbuffers` | `oap:oap-application-remote-flatbuffers`| `application/x-oap-remote-flatbuffers` | yes             |

`capnproto` and `flatbuffers` are language independent: a client (or a server) in another language
needs only the schema files (`remote.capnp` / `remote.fbs`) and this document.
The schemas are shipped in the codec jars:
`oap/application/remote/capnproto/remote.capnp`, `oap/application/remote/flatbuffers/remote.fbs`.

Codec modules are optional: add the dependency to both the client and the server application.
Codecs are discovered with `java.util.ServiceLoader` (`META-INF/services/oap.application.remote.RemoteCodec`).

## Configuration

### Server

The `oap-remote` module (`oap-application`) serves every Kernel service at:

```hocon
services {
  oap-remote.remoting.parameters {
    context = /remote/      # default
    port = httpprivate      # default
  }
}
```

The server picks the codec by the request `Content-Type`; all available codecs are served at the same context.

### Client

A service implemented by a remote interface:

```hocon
services {
  point-client {
    implementation = com.example.PointService   # the remote interface
    remote {
      url = "http://host:8081/remote/"
      name = <modules.points.point-service>      # the remote service
      timeout = 5000                              # ms, default 5000
      codec = capnproto                           # java (default) | capnproto | flatbuffers
    }
  }
}
```

The Kernel validates the client at start:

* the codec must be available, otherwise
  `remote codec 'capnproto' not found, add dependency oap:oap-application-remote-capnproto`;
* every method of the remote interface must follow the [validation rules](#validation-rules) of the codec.

## Transport

* `POST {context}` (`/remote/` by default), request and response `Content-Type` is the codec media type.
  A missing `Content-Type` or `application/octet-stream` selects the `java` codec.
* HTTP status:

| status | when                                                      | body                                                 |
|--------|-----------------------------------------------------------|------------------------------------------------------|
| 200    | result value, application error or stream                 | codec response                                       |
| 404    | unknown service or method                                 | codec response with an error (`java`: `text/plain` for an unknown service) |
| 400    | malformed request, unsupported protocol version           | `text/plain`                                         |
| 415    | unknown `Content-Type` (codec not installed on the server)| `text/plain`                                         |

## Java protocol (`java`, v3)

Java only: Java serialization of `oap.application.remote.RemoteInvocation`
(service, method, arguments with Java parameter types and values).
Integers are big-endian (`java.io.DataOutputStream`).

```text
request:  int32 version = 3
          int32 size, byte[size] RemoteInvocation
response: bool success
          success = true:  bool stream
                           stream = false: int32 size, byte[size] value
                           stream = true:  (bool true, int32 size, byte[size] item)* bool false
          success = false: int32 size, byte[size] Throwable
```

## Language independent protocols (`capnproto`, `flatbuffers`)

Both codecs share the semantics, only the encoding differs.

### Messages

```text
Request  { version = 1, service, method, arguments: [ { name, value } ] }
Response { kind: value | item | end | error, value, error: { type, message } }
```

* `version` must be `1`, otherwise `400`.
* `service` is `{module}.{service}`, e.g. `points.point-service`
  (the `<modules.points.point-service>` reference without the brackets and the `modules.` prefix).
* `method` is the method name. Methods are resolved by **name and number of arguments**;
  remote interfaces of these codecs have no overloaded methods.
* `arguments` are in the order of the method parameters. `name` is informational (Java fills the parameter name).
  The server decodes `value` by the parameter type of the resolved method: no type names on the wire.
* A null argument or result is an absent value.

### Response sequence

The request body is one `Request` message. The response body is a sequence of `Response` messages:

```text
value result (incl. void, CompletableFuture):  Response(value)            | Response(error)
stream result (java.util.stream.Stream):       Response(item)* Response(end) | Response(item)* Response(error)
```

* `void` and `CompletableFuture<Void>` results are `Response(value)` without a value.
* `CompletableFuture<T>` is transparent: the server waits for the future and sends its value or error.
* An error in the middle of a stream (the producer threw) ends the stream with `Response(error)`.
* `error.type` is a free string: Java servers write the exception class name, Java clients recreate the exception
  if the class is a concrete `RuntimeException` with a public `(String)` constructor, otherwise they throw
  `RemoteInvocationException("type: message")`. `error.message` may be absent.

### Schema evolution

The protocol version changes only on incompatible changes. Compatible changes follow the format rules:
add fields at the end with new ordinals/ids, never change or reuse existing ordinals/ids or types.
The same applies to the value types of remote interfaces.

## Cap'n Proto (`capnproto`)

* Content-Type `application/x-oap-remote-capnproto`.
* Framing: the standard Cap'n Proto stream serialization (segment table + segments, unpacked), one after another.
  The receiver reads messages until `end`/`error` (or, for a value result, the first message).
* Values are stored in `AnyPointer`: the struct of the parameter/result type, without a second serialization.
  Java values are capnpc-java generated `Foo.Reader` or `Foo.Builder`.
* Readers use the default limits: traversal limit 8 Mi words (64 MiB), nesting limit 64.

`remote.capnp`:

```capnp
# oap-remote Cap'n Proto protocol v1.
#
# Normative description: oap-application/oap-application/README-remote.md
#
# Transport: HTTP POST to the remoting context (default "/remote/" on the "httpprivate" port),
#   Content-Type: application/x-oap-remote-capnproto (request and response).
# Framing: every message uses the standard Cap'n Proto stream serialization (segment table + segments),
#   unpacked. The request body is one Request message. The response body is a sequence of Response messages:
#     value result:  Response(kind = value) | Response(kind = error)
#     stream result: Response(kind = item)* Response(kind = end)
#                    | Response(kind = item)* Response(kind = error)
# HTTP status:
#   200 - value, application error or stream
#   404 - unknown service or method, body: Response(kind = error)
#   400 - malformed request or unsupported version, body: text/plain
#   415 - the server has no Cap'n Proto codec, body: text/plain
# Method resolution: by name and number of arguments (remote interfaces have no overloaded methods).
# Values: argument and result values are the structs of the remote interface signature, stored in AnyPointer.
#   A null pointer is a null value. void results are Response(kind = value) with a null value.

@0xd2a4f3b1c6e8a907;

struct Request {
  version @0 :UInt16;            # protocol version, must be 1
  service @1 :Text;              # "module.service", e.g. "my-module.my-service"
  method @2 :Text;               # method name
  arguments @3 :List(Argument);  # in the order of the method parameters
}

struct Argument {
  name @0 :Text;                 # parameter name, informational only
  value @1 :AnyPointer;          # struct of the parameter type, null pointer = null
}

enum Kind {
  value @0;                      # single result in "value"
  item @1;                       # stream element in "value"
  end @2;                        # end of stream
  error @3;                      # failure in "error"
}

struct Response {
  kind @0 :Kind;
  value @1 :AnyPointer;          # kind = value | item
  error @2 :Error;               # kind = error
}

struct Error {
  type @0 :Text;                 # error type, the exception class name for Java servers
  message @1 :Text;
}
```

## FlatBuffers (`flatbuffers`)

* Content-Type `application/x-oap-remote-flatbuffers`.
* Framing: every message is a size-prefixed buffer: `uint32` little-endian length, then the buffer
  (`FlatBufferBuilder.finishSizePrefixed`). At most 64 MiB per message. No file identifier.
* Values are `[ubyte]` vectors holding a complete (not size-prefixed) flatbuffer whose root table is
  the value (`flatbuffers::root::<T>(bytes)`). Senders align the vector to 8 bytes.
  Java values are flatc generated tables; a Java value must be the root table of its buffer
  (plain or size-prefixed), a nested table is rejected.
* An absent `value` field is null; `kind` defaults to `Value`.

`remote.fbs`:

```fbs
// oap-remote FlatBuffers protocol v1.
//
// Normative description: oap-application/oap-application/README-remote.md
//
// Transport: HTTP POST to the remoting context (default "/remote/" on the "httpprivate" port),
//   Content-Type: application/x-oap-remote-flatbuffers (request and response).
// Framing: every message is a size-prefixed buffer (uint32 little-endian length, then the buffer;
//   FlatBufferBuilder.finishSizePrefixed), at most 64 MiB. No file identifier.
//   The request body is one Request message. The response body is a sequence of Response messages:
//     value result:  Response(kind = Value) | Response(kind = Error)
//     stream result: Response(kind = Item)* Response(kind = End)
//                    | Response(kind = Item)* Response(kind = Error)
// HTTP status:
//   200 - value, application error or stream
//   404 - unknown service or method, body: Response(kind = Error)
//   400 - malformed request or unsupported version, body: text/plain
//   415 - the server has no FlatBuffers codec, body: text/plain
// Method resolution: by name and number of arguments (remote interfaces have no overloaded methods).
// Values: argument and result values are complete (not size-prefixed) flatbuffers whose root table is
//   the type of the remote interface signature. An absent field is a null value.
//   void results are Response(kind = Value) without a value.

namespace oap.remote;

enum Kind : ushort {
  Value = 0,   // single result in "value"
  Item = 1,    // stream element in "value"
  End = 2,     // end of stream
  Error = 3    // failure in "error"
}

table Request {
  version: ushort;          // protocol version, must be 1
  service: string;          // "module.service", e.g. "my-module.my-service"
  method: string;           // method name
  arguments: [Argument];    // in the order of the method parameters
}

table Argument {
  name: string;             // parameter name, informational only
  value: [ubyte];           // flatbuffer of the parameter type, absent = null
}

table Response {
  kind: Kind;
  value: [ubyte];           // kind = Value | Item
  error: Error;             // kind = Error
}

table Error {
  type: string;             // error type, the exception class name for Java servers
  message: string;
}

root_type Request;
```

## Validation rules

For `capnproto` and `flatbuffers` every method of the remote interface (except `Object`, `default` and `static`
methods, which run locally) must satisfy:

* no other method with the same name;
* each parameter is a native type: Cap'n Proto `Foo.Reader`/`Foo.Builder`, FlatBuffers generated table;
* the result is `void`, a native type, `Stream<native>`, `CompletableFuture<native>` or `CompletableFuture<Void>`.

Primitive types, `String`, collections, `Optional` and POJOs are not supported: wrap them in a schema type.
The `java` codec has no restrictions (values must be `Serializable`).

## Writing a client in another language

The examples are illustrative and are not compiled by the build.

### Rust, Cap'n Proto

`Cargo.toml`: `capnp`, `reqwest` (`blocking`), `anyhow`; `build-dependencies`: `capnpc`.
`points.capnp` holds the value types of the remote interface, e.g. `struct Point { x @0 :Int32; y @1 :Int32; }`.

```rust
// build.rs
fn main() {
    capnpc::CompilerCommand::new().file("remote.capnp").file("points.capnp").run().unwrap();
}
```

```rust
use capnp::message::{Builder, ReaderOptions};
use capnp::serialize;

mod remote_capnp { include!(concat!(env!("OUT_DIR"), "/remote_capnp.rs")); }
mod points_capnp { include!(concat!(env!("OUT_DIR"), "/points_capnp.rs")); }

use remote_capnp::{response, Kind};

const CONTENT_TYPE: &str = "application/x-oap-remote-capnproto";

/// PointService.move( Point point, Point delta ) -> Point
fn move_point(http: &reqwest::blocking::Client, url: &str) -> anyhow::Result<(i32, i32)> {
    let mut message = Builder::new_default();
    {
        let mut request = message.init_root::<remote_capnp::request::Builder>();
        request.set_version(1);
        request.set_service("points.point-service");
        request.set_method("move");
        let mut arguments = request.init_arguments(2);
        for (i, (x, y)) in [(1, 2), (10, 20)].into_iter().enumerate() {
            let mut point = arguments.reborrow().get(i as u32)
                .init_value()
                .init_as::<points_capnp::point::Builder>();
            point.set_x(x);
            point.set_y(y);
        }
    }

    let response = http.post(url)
        .header("Content-Type", CONTENT_TYPE)
        .body(serialize::write_message_to_words(&message))
        .send()?;
    let status = response.status().as_u16();
    let body = response.bytes()?;
    if status != 200 && status != 404 {
        anyhow::bail!("{status}: {}", String::from_utf8_lossy(&body));
    }

    let mut input: &[u8] = &body;
    let message = serialize::read_message(&mut input, ReaderOptions::new())?;
    let response = message.get_root::<response::Reader>()?;
    match response.get_kind()? {
        Kind::Value => {
            let point = response.get_value().get_as::<points_capnp::point::Reader>()?;
            Ok((point.get_x(), point.get_y()))
        }
        Kind::Error => {
            let error = response.get_error()?;
            anyhow::bail!("{}: {}", error.get_type()?.to_str()?, error.get_message()?.to_str()?)
        }
        other => anyhow::bail!("unexpected {other:?}"),
    }
}

/// PointService.line( Point count ) -> Stream<Point>: read messages until `end` or `error`.
fn read_stream(body: &[u8]) -> anyhow::Result<Vec<(i32, i32)>> {
    let mut input = body;
    let mut points = Vec::new();
    loop {
        let message = serialize::read_message(&mut input, ReaderOptions::new())?;
        let response = message.get_root::<response::Reader>()?;
        match response.get_kind()? {
            Kind::Item => {
                let point = response.get_value().get_as::<points_capnp::point::Reader>()?;
                points.push((point.get_x(), point.get_y()));
            }
            Kind::End => return Ok(points),
            Kind::Error => anyhow::bail!("{}", response.get_error()?.get_message()?.to_str()?),
            Kind::Value => anyhow::bail!("unexpected value"),
        }
    }
}
```

### Rust, FlatBuffers

Generate the code with `flatc --rust remote.fbs points.fbs`, then:

* request: build each value in its own `FlatBufferBuilder`, `finish` it and copy `finished_data()` into the
  `Argument.value` vector; build the `Request`, `finish_size_prefixed` it and send `finished_data()`;
* response: split the body by the `u32` little-endian size prefixes, read each message with
  `flatbuffers::root::<Response>(message)` and the value with `flatbuffers::root::<Point>(response.value().unwrap().bytes())`.

## Compatibility

* `java` stays the default codec and its wire format (v3) is unchanged.
* Clients and servers without a codec module keep working; a client configured with a missing codec fails at Kernel start,
  a server without the codec answers `415`.
