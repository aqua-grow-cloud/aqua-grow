# Project Configuration — Aqua Grow

## Identity

- **Project name:** Aqua Grow
- **Project type:** existing-enterprise (established monorepo, this is a
  feature added to it, not a new project)
- **Business domain (one line):** Multi-tenant aquaculture SaaS — ponds,
  batches, feeding, water quality, harvest, finance, HR.
- **Primary stakeholders / sponsor:** Product/founder owner (human
  partner in this conversation).

## Technology

- **Frontend stack:** Vue 3, TypeScript, Vite, Vuetify, Pinia, TanStack
  Query (`frontend/`)
- **Backend stack:** Spring Boot 4.2, Java 21, PostgreSQL, Liquibase
  (`api/`)
- **Data stores:** PostgreSQL (per-row tenant isolation via `tenantId` +
  Hibernate `@Filter`)
- **Messaging / integration:** MCP server (`mcp/`, Spring AI 2.1) for AI
  tool access
- **Cloud / infra provider:** Kubernetes (per `aqua-grow-config` /
  `aqua-grow-cloud` deployment repo, out of scope for this repo)
- **Deployment platform:** GitOps over Kubernetes, config repo is
  separate (`aqua-grow-cloud/aqua-grow-config`)
- **CI/CD:** GitHub Actions (`.github/workflows/`, not to be touched
  unless a task is explicitly about them)

## Constraints

- **Regulatory / compliance:** None formally declared yet.
- **Multi-tenancy or data isolation requirements:** Every entity carries
  `tenantId` + `@Filter(name = "tenantFilter", ...)`; root tenants can
  have sub-tenants; HR/payroll data is root-tenant only.
- **Performance / scale targets:** Not formally set; small-farm SaaS
  scale today.
- **Budget or timeline constraints:** Not set at project level; set per
  initiative if relevant.
- **Existing codebase constraints:** Never edit `frontend/src/api/generated/`
  (Orval output); never modify an existing Liquibase changeset; no
  try/catch in controllers (global `@ControllerAdvice`); don't touch
  `.github/workflows/`, `docker/`, `build-logic/` outside explicit tasks.

## Agent operating rules for this project

- **Repositories in scope:** `aqua-grow/` monorepo only
  (`api/`, `mcp/`, `resource-monitor/`, `frontend/`). Deployment config
  repo is out of scope.
- **Human approval required for:** all items in
  `quality-gates/gate-catalogue.md`, with no delegation to an agent for
  this project yet — **every phase gate requires explicit human
  approval**, per the human owner's instruction (no Technical-Lead-Agent
  delegation of "routine" approvals until stated otherwise).
- **Escalation contact for conflicting outputs:** human owner (this
  conversation).
- **Approval SLA / escalation path:** not yet defined — approvals happen
  synchronously in conversation for now.

## Links

- Coding-standards file: `aqua-grow/AGENTS.md`
- Existing architecture docs: `aqua-grow/CLAUDE.md`,
  `ARCHITECTURE.md` / `ARCHITECTURE_DIAGRAMS.md` (root, may be stale —
  verify against `aqua-grow/` monorepo before relying on them)
- Existing requirements docs: none formal; `docs/agentic-ai-opportunities.md`
  (root) is a related domain analysis, not a requirements doc.
