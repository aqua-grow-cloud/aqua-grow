# Example: Existing-Project Execution

A hypothetical walkthrough of using this workflow to add a feature to an
**existing** system (illustrative — not a real change proposed for Aqua
Grow, though it uses Aqua Grow's actual shape as the "existing system" to
keep the example grounded).

## Scenario
Add a "feed order price and lead time" capability to an existing
multi-tenant aquaculture platform (the gap UC2 in
`docs/agentic-ai-opportunities.md` identifies — reused here only as a
realistic existing-system example, not as a request to build it).

## Phase 01
- `project-config.md`'s "Existing codebase constraints" field is the
  critical one here: `FeedOrder` entity, `FeedStock` overwrite-on-PUT
  behaviour, and root-tenant-only ordering are recorded explicitly as
  things that must not silently change.

## Phase 02-04
- BRD captures the business need (cost control on the largest expense
  line) as confirmed (it was stated directly), while "should orders carry
  a discount tier" stays an open question — nobody confirmed it.
- NFR: "existing `PUT /api/feed-stock/{id}` behaviour (full overwrite)
  must not change for current callers" is recorded as a backward-
  compatibility NFR, not assumed obvious.

## Phase 05-07
- ADR: add `price` and `leadTimeDays` as new nullable columns on the
  existing `FeedOrder` entity via a new Liquibase changeset — explicitly
  *not* modifying the existing changeset that created the table
  (`AGENTS.md`'s own rule, which this ADR cites as the existing-system
  constraint it must honour).
- Data architect confirms the new columns don't break existing read
  paths (`get_total_expenditure_by_batch`, etc.) since they're additive
  and nullable.

## Phase 08
- API contract update is additive (new optional request/response
  fields), so existing clients keep working without a version bump —
  recorded as a backward-compatible change, confirmed by checking
  existing callers/tests still pass unchanged (per
  `phases/implementation-process.md` §3).

## Phase 09-10
- Story traces to the BRD item and the new ADR. Implementation task
  brief explicitly lists "existing code touched": `FeedOrder` entity,
  its repository, the controller, and the Liquibase master changelog —
  read before writing, per `phases/implementation-process.md` §1-2.
- A task discovers the frontend's generated API client
  (`src/api/generated`) needs regenerating from the updated OpenAPI spec
  — correctly treated as a technical task in the story, not hand-edited
  (per this repo's own "never edit generated code" rule, used here as the
  existing-system constraint the task must respect).

## Phase 11-13
- Regression suite (not just new tests) run, since the change touches an
  existing entity read by several other endpoints.
- Release plan accounts for the existing GitOps/ArgoCD deployment model
  already in place — the deployment architecture decision was "fit into
  the existing topology," recorded as its own (small) ADR rather than
  left implicit.
