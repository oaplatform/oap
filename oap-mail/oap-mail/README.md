# oap-mail (core)

Core email module. Provides `Message`, the `Mailman` delivery loop, a pluggable `MailQueue`, SMTP transport, and a Velocity-based `Template` engine.

## `Message`

```java
Message msg = new Message( "Subject", "Body text", List.of() );
msg.from = new MailAddress( "sender@example.com" );
msg.to.add( new MailAddress( "recipient@example.com" ) );
msg.contentType = "text/html";   // default: text/plain
msg.plainText = "Body text";     // optional plain-text alternative of the HTML body
msg.replyTo.add( new MailAddress( "support@example.com" ) );
msg.headers.put( "List-Unsubscribe", "<mailto:unsubscribe@example.com>" );
```

| Field | Type | Default |
|---|---|---|
| `id` | `String` | `Cuid.UNIQUE.next()` — queue key (idempotent add) and local part of `Message-ID` |
| `to` | `List<MailAddress>` | empty |
| `cc` | `List<MailAddress>` | empty |
| `bcc` | `List<MailAddress>` | empty |
| `replyTo` | `List<MailAddress>` | empty |
| `subject` | `String` | — |
| `body` | `String` | — (the HTML or the only part) |
| `plainText` | `String` | `null` — hand-written plain-text alternative of an HTML body |
| `headers` | `LinkedHashMap<String, String>` | empty — custom headers |
| `attachments` | `List<Attachment>` | empty |
| `from` | `MailAddress` | — |
| `contentType` | `String` | `text/plain` |
| `created` | `DateTime` | `Dates.nowUtc()` |
| `attempts` | `int` | `0` — failed delivery attempts |
| `nextAttempt` | `DateTime` | `null` — not retried before this time |

`toString()` is `id`, `subject`, `created`, `attempts` only: no recipients, no body. Logs carry `message.id` only.

The new fields are optional in JSON: queues persisted by older versions still load.

`MailAddress` accepts `"name <email>"` or plain `"email"` strings.

---

## `Mailman`

A supervised background thread that drains the queue and delivers messages via the configured `Transport`.

```java
Mailman mailman = new Mailman( transport, queue, Duration.ofMinutes( 1 ) );
mailman.send( message );   // enqueue + wake delivery loop
```

| Parameter | Default | Description |
|---|---|---|
| `transport` | (required) | `Transport` implementation to use |
| `queue` | (required) | `MailQueue` to drain |
| `retryPeriod` | `1m` | Queue pass period and the first retry delay |
| `maxAttempts` | `0` | Max delivery attempts of a message; `0` — unlimited (until `brokenMessageTTL`) |
| `maxRetryPeriod` | `1h` | Backoff cap |
| `listeners` | `[]` | `List<MailListener>` |

Kernel service name: `oap-mail-mailman` (supervise=true, runs on its own thread).

A pass skips a message while `nextAttempt` is in the future. Otherwise it calls `transport.deliver( message )`:

| Outcome | Queue | Listener |
|---|---|---|
| success | removed | `sent( message, serverResponse )` |
| permanent failure (`MailException.permanent`), `attempts >= maxAttempts` or older than `brokenMessageTTL` | removed | `failed( message, exception )` |
| otherwise | `attempts++`, `nextAttempt = now + min( retryPeriod * 2^(attempts - 1), maxRetryPeriod )`, `persistence.update( message )` | `retrying( message, exception )` |

Listeners are called after the queue has been changed; a listener exception is logged and ignored. The clock is `Dates.nowUtc()`, so tests can fix it with `Dates.setTimeFixed(...)`.

### `MailListener`

```java
public interface MailListener {
    default void sent( Message message, String serverResponse ) {}   // serverResponse carries the provider queue id
    default void retrying( Message message, Exception exception ) {} // message.attempts, message.nextAttempt
    default void failed( Message message, Exception exception ) {}
}
```

```hocon
services.oap-mail.oap-mail-mailman.parameters.listeners = [<modules.my-module.mail-audit>]
```

---

## `MailQueue`

Wraps a `MailQueuePersistence` and manages the delivery lifecycle. Messages that fail delivery and remain in the queue longer than `brokenMessageTTL` are automatically dropped. `add` is idempotent by `message.id`.

| Parameter | Default | Description |
|---|---|---|
| `mailQueuePersistence` | (required) | Storage backend |
| `brokenMessageTTL` | `2w` | Max age of a broken message before discard |

Kernel service name: `oap-mail-queue`.

### Persistence backends

```java
public interface MailQueuePersistence extends Iterable<Message> {
    void add( Message message );     // idempotent by message.id
    void update( Message message );  // persist the retry state (attempts, nextAttempt)
    int size();
}
```

#### `MailQueuePersistenceFile` (default)

Persists the queue to `<location>/mail.gz` (gzip-compressed JSON). Survives restarts. Writes on every add, update and dequeue.

```hocon
services.oap-mail.mail-queue-persistence-file.parameters.location = /var/spool/myapp/mail
```

#### `MailQueuePersistenceMemory`

In-memory queue — no durability; `update` is a no-op. Disabled by default in the module descriptor. Enable explicitly when persistence is not needed:

```hocon
services.oap-mail.mail-queue-persistence-memory.enabled = true
services.oap-mail.mail-queue-persistence.default = <modules.oap-mail.mail-queue-persistence-memory>
```

---

## `Transport`

Implement it to add custom delivery backends.

```java
public interface Transport {
    void send( Message message );

    // returns the last server response, null if unknown; Mailman calls this one
    default String deliver( Message message ) {
        send( message );
        return null;
    }
}
```

Throw `new MailException( ..., permanent = true )` when retrying will not help: `Mailman` drops the message instead of retrying it.

Abstract Kernel service: `oap-mail-transport`. Wire a concrete implementation in `application.conf`:

```hocon
services.oap-mail.oap-mail-transport.default = <modules.oap-mail.oap-mail-transport-smtp>
```

### `SmtpTransport`

JavaMail SMTP transport. Kernel service: `oap-mail-transport-smtp`.

| Parameter | Default | Description |
|---|---|---|
| `host` | — | SMTP server hostname |
| `port` | — | SMTP server port |
| `tls` | — | STARTTLS; when on, it is required (`mail.smtp.starttls.required`) |
| `ssl` | `false` | Implicit TLS (SMTPS, port 465) |
| `tlsVersion` | `TLSv1.2` | TLS protocol version (`tls` or `ssl`) |
| `authenticator` | — | `PasswordAuthenticator` service reference |
| `connectionTimeout` | `10s` | `mail.smtp.connectiontimeout` |
| `timeout` | `30s` | `mail.smtp.timeout` (read) |
| `writeTimeout` | `30s` | `mail.smtp.writetimeout` |

Message structure:
- `text/html` with `plainText` → `multipart/alternative` (`text/plain`, then `text/html`); with attachments it is the first part of the outer `multipart/related` (HTML) or `multipart/mixed`;
- otherwise a single part, or the body plus attachments as today.

Headers: `Reply-To` from `replyTo`, the custom `headers`, `Message-ID: <id@domain-of-from>`.

CR/LF in the subject, in an address or in a header is rejected with a permanent `MailException` (header injection).

Failure classification (`MailException.permanent`):
- **permanent** — an SMTP reply ≥ 500 (`SMTPAddressFailedException`, `SMTPSendFailedException`, `SMTPSenderFailedException`), a `SendFailedException` with invalid addresses, an `AddressException`, no `from` or no recipients;
- **transient** — everything else: 4xx, I/O, timeout, authentication.

`deliver` returns `SMTPTransport.getLastServerResponse()` (the reply to `DATA`, which carries the provider queue id).

Attachments can reference:
- Local file paths
- Classpath resources (`classpath:...`)
- HTTP URLs

HTML messages support CID-referenced inline images via `Attachment` with a `contentId`.
A part with a `contentId` is sent with `Content-Disposition: inline`, any other attachment with `Content-Disposition: attachment`;
the attachment `name`, if set, is added to the disposition as `filename`.

---

## `Template`

Velocity-based template engine that renders to a `Message`. Two file formats:

| Format | Extension | Parser |
|---|---|---|
| Text | `.mail` | `TextMessageParser` |
| XML | `.xmail` | `XmlMessageParser` |

### Text format (`.mail`)

```
--subject--
Order Confirmation #${order.id}
--body--
Dear ${customer.name},

Your order has been placed.
--attachment--
Optional inline text attachment
```

Sections are delimited by `--subject--`, `--body--`, and `--attachment--` markers (multiple `--attachment--` sections allowed).

### XML format (`.xmail`)

```xml
<?xml version="1.1"?>
<message>
    <subject>Order #${order.id} for ${customer.name}</subject>
    <plain-text>Dear ${customer.name}, your order has been placed.</plain-text>
    <body type="text/html"><![CDATA[<p>Dear ${customer.name}, your order has been placed.</p>]]></body>
    <attachment type="image/png" file="classpath://logo.png" content-id="logo"/>
</message>
```

`<subject>` and `<plain-text>` (→ `message.plainText`) are plain XML text, decoded by the SAX parser (`&amp;` → `&`). `<body>` is CDATA.

### Loading a template

```java
// From classpath (looks for MyTemplate.mail or MyTemplate.xmail next to the calling class)
Template t = Template.of( "MyTemplate" ).orElseThrow();

// From filesystem
Template t = Template.of( Path.of( "/etc/myapp/welcome.mail" ) ).orElseThrow();
```

### Rendering

```java
t.bind( "order", order );
t.bind( "customer", customer );
Message msg = t.buildMessage();

msg.to.add( new MailAddress( customer.email ) );
mailman.send( msg );
```

Call `t.clear()` to reset bindings between uses.

### `strict` and `escape`

Opt-in flags:

```java
Template t = Template.of( "Welcome" ).orElseThrow().strict().escape();
```

- `strict` — Velocity `runtime.strict_mode.enable=true`: a missing reference throws `MailException`, so an unresolved placeholder is never sent.
- `escape` — every inserted value is XML/HTML-escaped (`& < > " '`). Meant for `.xmail`: escaping runs before the XML parse, so values stay escaped inside the CDATA HTML body, while `<subject>`/`<plain-text>` are decoded back to raw text by SAX. One pass gives correct escaping for every section.

`#parse`/`#include`/`#macro` load templates from the classpath (shared layouts).
