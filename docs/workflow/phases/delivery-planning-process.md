# Delivery Planning Process

Expands Phase 09 with the decomposition mechanics, detection rules, and
sprint/milestone planning the phase file assumes.

## 1. Decomposition hierarchy

```
Project -> Initiative -> Epic -> Feature -> User Story -> Task
```

- **Initiative**: a grouping of epics toward one business objective
  (BRD-level). Optional for small projects — an epic can trace directly
  to a BRD item.
- **Epic**: a body of work delivering one coherent capability, traces to
  one or more FRS items.
- **Feature**: a usable slice of an epic, traces to the epic and the FRS
  items it covers.
- **User Story**: the smallest unit a user or system role experiences as
  a complete, testable change. Traces to a feature, its FRS use case, and
  any ADR that constrains it (`templates/epic-feature-story.md`).
- **Task**: implementation-level work inside a story (a technical task or
  a testing task), not independently valuable to a user but necessary to
  deliver the story. Traces to the story.

Skip a level only when the project is small enough that it adds no
value (e.g., no Initiative layer) — never skip Story-level acceptance
criteria or Task-level traceability.

## 2. Writing an independently understandable, testable story

A story is ready for the backlog when someone who was not in the
requirements/architecture conversations could read it and:

1. Understand what "done" looks like without opening the FRS (the
   acceptance criteria are self-contained, even though they're copied or
   refined from the FRS use case).
2. Understand what it depends on (explicitly listed, not implied by
   backlog order).
3. Estimate its complexity without needing to ask "what does this
   actually involve."

If any of the three fails, the story is not ready — send it back to
elaboration (Phase 03) or technical design (Phase 06), whichever gap
caused it, rather than planning around the ambiguity.

## 3. Dependencies, priority, complexity

- **Dependencies**: list other stories/tasks that must land first. Build
  the dependency graph explicitly (even a simple list-of-edges is
  enough); the Orchestrator/Technical Lead Agent checks it for cycles
  before the backlog is approved.
- **Priority**: set by the Product Owner Agent's value judgement plus the
  Technical Lead Agent's dependency constraints — a high-value story
  blocked by an unprioritised dependency is flagged, not silently
  reordered without surfacing the conflict.
- **Complexity**: a relative estimate (points, t-shirt size, or hours —
  whatever `project-config.md` specifies) made by the agent/role that
  will implement it, not assigned centrally without that input.

## 4. Technical tasks and testing tasks

Every story that needs non-user-facing work or verification work lists
it as explicit tasks, not as an implied part of "implementation":

- **Technical tasks**: infrastructure, data migration, refactoring,
  tooling needed to deliver the story but invisible to the user.
- **Testing tasks**: new automated tests, test data/fixtures, manual
  verification steps the Test Engineer Agent must run. A story with
  acceptance criteria but no corresponding testing task is treated as
  incomplete planning, not "testing will happen anyway in Phase 11."

## 5. Sprint/milestone planning

- Group ready stories into milestones aligned to the project's delivery
  cadence (sprints, releases, or phases — per `project-config.md`).
- A milestone is feasible only if every story in it has its dependencies
  either already delivered or in the same milestone in a valid order (no
  same-milestone cycle).
- Milestones trace back to the BRD/FRS scope they deliver, so "what does
  this release accomplish" can be answered by listing its milestone's
  linked requirement IDs.

## 6. Detection rules (run before backlog approval)

The Technical Lead Agent (or Orchestrator, as a mechanical check) runs
these before Phase 09 exit:

| Check | How | If found |
|---|---|---|
| Missing requirements coverage | Every "Confirmed" FRS item has at least one story tracing to it | Report gap; either add a story or confirm it's deliberately deferred (recorded in decision log) |
| Circular dependencies | Build the dependency graph; detect cycles | Break the cycle by re-scoping one of the stories; never "plan around" a cycle |
| Unclear acceptance criteria | Any story whose acceptance criteria restate the title or are non-verifiable | Send back to the story author for rewrite |
| Oversized stories | Complexity estimate exceeds the project's own "split it" threshold (set in `project-config.md`, or default: can't be implemented and tested within one iteration) | Split into smaller stories, each re-traced to the same FRS item |
| Missing testing activities | Story has acceptance criteria but no testing task | Add the testing task before approval |
| Architectural inconsistencies | Story implies a component, data shape, or integration not present in the approved Phase 05-08 deliverables | Escalate — either the design is incomplete or the story is out of approved scope; do not silently adjust one to fit the other |

## 7. Traceability

Every story and task carries its upstream ID(s) per
`traceability/traceability-guide.md`. A story with no traceable ID is a
planning gap to report, not a shortcut to take.
