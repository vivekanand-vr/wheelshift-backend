# Documentation diagrams

PNG diagrams used across the docs. Each is rendered from a Graphviz source in [`src/`](src/).

| Image | Shows | Used in |
|-------|-------|---------|
| `system-architecture.png` | Components, infrastructure and data flows | README, PRODUCT_DOCUMENTATION, frontend plan |
| `request-pipeline.png` | Filter chain, authorization and error mapping | README, CONTRIBUTING, auth |
| `login-flow.png` | Login decision flow and error codes | auth |
| `rbac-authorization.png` | The five authorization layers of a request | rbac, frontend plan |
| `rbac-model.png` | Roles → permissions (code) → endpoints; custom grants; DB mirror | rbac |
| `rbac-admin-guards.png` | Who may change whose roles, grants, scopes and ACLs (error codes) | rbac, frontend plan |
| `vehicle-status-fsm.png` | Car and motorcycle status state machine | BUSINESS_LOGIC, frontend plan |
| `inquiry-status-fsm.png` | Inquiry states | BUSINESS_LOGIC, frontend plan |
| `reservation-status-fsm.png` | Reservation states | BUSINESS_LOGIC, frontend plan |
| `task-status-fsm.png` | Task states and who may move them | BUSINESS_LOGIC, tasks, frontend plan |
| `sales-pipeline.png` | Inquiry → reservation → sale with side effects | README, BUSINESS_LOGIC, PRODUCT_DOCUMENTATION |
| `notification-delivery.png` | Event → Kafka → rules → Redis → SSE, or Firebase | notifications, frontend plan |
| `notification-entities.png` | The five notification tables, their two FKs and two lookups | notifications |
| `notification-processing.png` | Class-by-class path from a service call to the browser | notifications |
| `notification-kafka-redis.png` | Partitions, consumer group and Redis fan-out across instances (dev vs production broker) | notifications |
| `notification-message-sequence.png` | When the Kafka offset is committed, and what is not retried | notifications |
| `notification-status-flow.png` | `NotificationJob` status transitions, including failure, retry and cancellation | notifications |
| `signed-file-url.png` | Upload and signed-URL access | file-handling, frontend plan |
| `caching-flow.png` | Dashboard and catalogue caching, write-time eviction, other Redis uses | caching |
| `dashboard-queries.png` | How a dashboard is computed: cache → scoped aggregate queries and bounded pages | dashboard |
| `testing-layers.png` | Unit, H2, Testcontainers integration tests and CI | README, CONTRIBUTING |
| `erd-core.png` | Core tables and foreign keys | README, DATABASE_DESIGN |
| `ai-integration.png` | AI service calls and graceful fallback | AI_SERVICE_OVERVIEW |
| `frontend-build-order.png` | Frontend module dependencies | frontend plan |

## Regenerating

No system Graphviz install is needed; rendering uses Graphviz compiled to WebAssembly.

```bash
# one-time, in any scratch folder outside the repo
npm install @hpcc-js/wasm-graphviz@1 @resvg/resvg-js@2
cp <repo>/docs/images/src/render.mjs .     # the script must sit next to node_modules

# render every diagram (or name specific ones after the two paths)
node render.mjs <repo>/docs/images/src <repo>/docs/images
node render.mjs <repo>/docs/images/src <repo>/docs/images erd-core
```

Conventions: rounded pastel boxes, state-machine edges labelled `event [guard] / action`, error outcomes in red notes, dashed edges for alternatives or planned behaviour. Update the `.dot` source and re-render whenever the behaviour it shows changes.
