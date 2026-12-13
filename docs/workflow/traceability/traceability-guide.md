# Traceability Guide

## Why

Every deliverable must be explainable in terms of what business objective
it serves. This lets the orchestrator and any agent answer, for any line
of code: "which requirement made us write this, and which architecture
decision shaped it?"

## The chain

```
Business objective (BRD-xxx)
  -> Functional requirement (FRS-xxx)
    -> Architecture decision (ADR-xxx), if one constrains the design
      -> Technical design component
        -> Backlog item (Epic/Feature/Story-xxx)
          -> Implementation task (task-N)
            -> Test case(s)
```

## Rules

1. **IDs are permanent.** Once assigned (`BRD-001`, `FRS-014`, `ADR-003`,
   `STORY-022`), an ID is never reused for a different item, even if the
   item is later removed.
2. **IDs are allocated from one counter per artifact type, checked out
   before use.** To prevent two agents working in parallel from
   assigning the same ID, each artifact type (BRD, FRS, NFR, ADR, STORY,
   TASK) has a single next-available-number tracked in
   `config/project-context.md` (add an "ID counters" table there if the
   project doesn't have one yet). An agent increments the counter and
   records its new ID in that table in the same action it creates the
   item — it never guesses the next number from what it last saw in a
   document, since another agent may have allocated one since.
3. **Every downstream artifact names its upstream ID(s).** A story
   without a traced FRS ID is a planning gap, not an acceptable shortcut.
4. **Every test case names the acceptance criterion or FRS item it
   verifies.** A passing test suite with untraced tests does not prove
   requirement coverage.
5. **Changes propagate.** If a BRD item changes after FRS work has
   started, the orchestrator must flag every downstream artifact that
   traced to it as "needs re-validation," not leave them silently stale.
6. **Gaps are visible, not hidden.** If an implementation task doesn't
   trace to anything, that is reported as a scope or planning gap, not
   silently implemented anyway.

## Where it lives

- The IDs themselves live in each deliverable (BRD, FRS, ADRs, backlog
  items).
- `traceability/decision-log.md` records cross-cutting decisions,
  exceptions and conflict resolutions that don't fit inside a single
  deliverable.
- `config/project-context.md` tracks phase-level status, not item-level
  traceability.
