# oap-notification-mqtt

MQTT 5 transport for [oap-notification](../README.md): `HivemqNotificationTransport`.

Depends on: `oap-notification-client`

An `oap.notification.NotificationTransport` implementation backed by [HiveMQ MQTT Client](https://github.com/hivemq/hivemq-mqtt-client) (MQTT 5). Publishes/subscribes `Notification` messages as JSON over MQTT topics.

Wired via `oap-module.oap`:

```hocon
name = oap-notification-mqtt
dependsOn = oap-notification

services {
  mqtt-notification-transport {
    implementation = oap.notification.mqtt.HivemqNotificationTransport
    parameters {
      identifier = "my-service-%rnd%"
      host = "mqtt.example.com"
      port = 1883
    }
    supervision.supervise = true
  }
}
```

## Constructor parameters

| Parameter | Description |
|---|---|
| `identifier` | MQTT client identifier. Supports the `%rnd%` placeholder (see below). |
| `host` | MQTT broker host |
| `port` | MQTT broker port |

## Tunable fields

| Field | Default | Description |
|---|---|---|
| `connectTimeout` | 10 s | Timeout for `start()`/`close()`'s connect/disconnect handshake |
| `publishTimeout` | 1 s | Timeout for `publish()`/`subscribe()` calls |

## `%rnd%` identifier placeholder

MQTT brokers require each connected client to use a unique identifier — connecting a second client with an identifier already in use disconnects the first one. `%rnd%` in `identifier` is replaced at construction time with 5 random letters (`RandomStringUtils.insecure().nextAlphabetic(5)`), so a single configured identifier (e.g. `"my-service-%rnd%"`) can be reused across multiple instances or replicas of the same service without them colliding on the broker.

```java
new HivemqNotificationTransport( "my-service-%rnd%", host, port ).getIdentifier();
// → e.g. "my-service-qKPzr"
```

`%rnd%` is a plain `String.replace` substitution, computed once per constructor call — an identifier without `%rnd%` is passed through unchanged, and every occurrence of `%rnd%` (if there's more than one) is replaced with the same random value.
