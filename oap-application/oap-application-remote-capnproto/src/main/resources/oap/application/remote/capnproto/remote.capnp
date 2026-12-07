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
