# Kafka in production

WheelShift uses Kafka only for notification delivery (topics `notification.jobs.inapp`, `notification.jobs.email`, `notification.jobs.push`
and their `.DLT` dead-letter topics). The Kafka in `docker-compose*.yml` is a **single development broker**
(replication factor 1, plaintext). It must not be used in production.

## Recommendation

At WheelShift's volume (thousands of messages a day, not millions), a **managed Kafka service** — Confluent Cloud,
Amazon MSK (serverless or provisioned), Aiven — is cheaper and safer than running three brokers yourself. Any
service works if it provides: ≥ 3 brokers, TLS, SASL (SCRAM) or mTLS authentication, and ACLs. *Pick the provider
and record it here.*

## What the application enforces (`prod` profile)

`KafkaProductionGuard` refuses to start unless:

| Setting | Env var | Prod default | Rule |
|---|---|---|---|
| `wheelshift.kafka.topic.replicas` | `KAFKA_TOPIC_REPLICAS` | 3 | ≥ 3 |
| `wheelshift.kafka.topic.min-insync-replicas` | `KAFKA_MIN_INSYNC_REPLICAS` | 2 | ≥ 2 (with `acks=all`, a write survives one broker loss) |
| `spring.kafka.security.protocol` | `KAFKA_SECURITY_PROTOCOL` | `SASL_SSL` | `SSL` or `SASL_SSL`; plaintext is refused |

Other settings:

| Setting | Env var | Notes |
|---|---|---|
| `spring.kafka.bootstrap-servers` | `KAFKA_BOOTSTRAP_SERVERS` | the service's bootstrap endpoint |
| `spring.kafka.properties.sasl.mechanism` | `KAFKA_SASL_MECHANISM` | default `SCRAM-SHA-512` (`PLAIN` for Confluent Cloud API keys) |
| `spring.kafka.properties.sasl.jaas.config` | `KAFKA_SASL_JAAS_CONFIG` | e.g. `org.apache.kafka.common.security.scram.ScramLoginModule required username="wheelshift" password="…";` |
| `spring.kafka.properties.ssl.truststore.*` | — | only for a private CA |

Every `spring.kafka.properties.*` entry and `spring.kafka.security.protocol` are applied to the app's producer,
consumer and topic-admin clients.

The app creates its topics at startup (`NewTopic` beans) with these partitions/replicas; broker-side
**auto-create must be off** (it is in the compose files), so a misspelt topic fails instead of being created with
broker defaults. If the service forbids topic creation by clients, create the six topics in advance with
3 partitions (`wheelshift.kafka.topic.partitions`), replication 3 and `min.insync.replicas=2`.

## ACLs for the application principal

| Resource | Name | Operations |
|---|---|---|
| Topic (prefixed) | `notification.` | `Describe`, `Read`, `Write`, `Create` (Create only if the app creates its topics) |
| Consumer group | `notification-inapp-consumer-group` | `Read`, `Describe` |
| Consumer group | `notification-email-consumer-group` | `Read`, `Describe` |
| Cluster | — | `IdempotentWrite` (the producer is idempotent) |

Future event topics (`wheelshift.*`) need the same topic permissions.

## Development

The project is on Spring Boot 4 with plain `spring-kafka`, so no auto-configured `KafkaAdmin` exists; `KafkaConfig` defines it and
it creates the six topics at startup (set `spring.kafka.admin.auto-create=false` to skip, as the tests do). Without it
the consumers loop on `UNKNOWN_TOPIC_OR_PARTITION`, because broker auto-create is off.

spring-kafka logs every empty poll at `DEBUG`; `application-dev.properties` keeps it at `INFO`.

`docker-compose*.yml` run `apache/kafka:4.1.2` (pinned; matches the kafka-clients 4.1 the app uses) as one KRaft
node with replication 1 and plaintext, and the default (non-prod) profile creates topics with replication 1.
