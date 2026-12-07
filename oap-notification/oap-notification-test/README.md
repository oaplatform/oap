# oap-notification-test

Test utilities for [oap-notification](../README.md).

Depends on: `oap-notification-mqtt`, `oap-stdlib-test`

`oap-notification-test` provides:
- `MosquittoFixture` — starts a real Mosquitto broker in a Testcontainers container for integration tests (see `MosquittoNotificationServiceTest`).
- `HivemqNotificationTransportTest` — plain unit tests for the `%rnd%` identifier substitution (no broker required).
