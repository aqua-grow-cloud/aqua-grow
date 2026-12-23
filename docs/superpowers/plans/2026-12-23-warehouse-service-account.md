# Warehouse service account: implementation plan

Spec: `docs/superpowers/specs/2026-12-23-warehouse-service-account-design.md`. Executed in one session, test first
where behaviour changes.

1. **Client module** `api/warehouse-client`: move `WarehouseClient`, `WarehouseApi`, `WarehouseProperties` and the
   three exceptions (packages unchanged). `WarehouseClient(properties, builder, Supplier<WarehouseCompany>)`.
2. **Warehouse**: `jwt.audiences`, allowed `azp`, `Caller.system` = `azp` is `warehouse.service-client-id`,
   company from headers, a role per endpoint, `wh-operator`.
3. **api**: `WarehouseCompany` from `TenantContext` and the JWT; feeding roles in `FeedService`.
4. **warehouse-ui**: `wh-operator` sees Orders only.
5. **Terraform** (`aqua-grow-infrastructure`): client roles, role assignments, audience mappers, `wh-operator`,
   operator users without passwords.
6. **Config** (`aqua-grow-config`) and `warehouse-rollout.md`.
7. `./gradlew build`, `warehouse-ui` tests and build, `terraform validate`, `kustomize build`.
