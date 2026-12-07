# oap-notification

Pub/sub notification delivery for the OAP platform. `NotificationService` sends/receives `Notification` messages through a pluggable `NotificationTransport`; the only transport currently provided is MQTT, via `HivemqNotificationTransport`.

## Sub-modules

| Module | Description | Depends on |
|---|---|---|
| [oap-notification-client](oap-notification-client/README.md) | Core: `NotificationTransport`, `NotificationService`, `Notification`, `NotificationPublish`, `NotificationPublishWithAcknowledge`, `Qos` | — |
| [oap-notification-mqtt](oap-notification-mqtt/README.md) | `HivemqNotificationTransport` — MQTT 5 transport (HiveMQ MQTT Client) | `oap-notification-client` |
| [oap-notification-test](oap-notification-test/README.md) | `MosquittoFixture` — Testcontainers Mosquitto broker for tests | `oap-notification-mqtt`, `oap-stdlib-test` |
