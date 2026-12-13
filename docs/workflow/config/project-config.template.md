# Project Configuration

Copy this file to `project-config.md` (same directory) at Phase 1 and fill
it in. This is the **only** place in the workflow where project-specific
technology, scale and constraints are declared. Every other workflow file
must stay generic and reference this config instead of hard-coding values.

## Identity

- **Project name:**
- **Project type:** (greenfield / existing-enterprise / microservices /
  e-commerce / SaaS / API-platform / modernisation-migration)
- **Business domain (one line):**
- **Primary stakeholders / sponsor:**

## Technology (fill in only what applies; leave blank, don't guess)

- **Frontend stack:**
- **Backend stack:**
- **Data stores:**
- **Messaging / integration:**
- **Cloud / infra provider:**
- **Deployment platform (k8s, serverless, VM, GitOps tool):**
- **CI/CD:**

## Constraints

- **Regulatory / compliance:**
- **Multi-tenancy or data isolation requirements:**
- **Performance / scale targets:**
- **Budget or timeline constraints:**
- **Existing codebase constraints** (what must not break, what can't be
  rewritten):**

## Agent operating rules for this project

- **Repositories in scope:**
- **Human approval required for:** (default: all items in
  `quality-gates/gate-catalogue.md`; list any project-specific additions)
- **Escalation contact for conflicting outputs:**
- **Approval SLA / escalation path:** (how long a gate waits for its
  approver before escalating, and to whom — e.g., "3 business days, then
  escalate to <backup approver>". Prevents an unavailable approver from
  indefinitely blocking every gate that needs them; see
  `quality-gates/governance.md`.)

## Links

- Link to `AGENTS.md` / equivalent coding-standards file:
- Link to existing architecture docs:
- Link to existing requirements docs (if any):
