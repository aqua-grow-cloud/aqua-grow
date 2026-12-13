# ADR Guidelines

Quick reference for writing an Architecture Decision Record
(`templates/adr.md`). Full context on when ADRs are required and what
they must cover is in `phases/architecture-and-design-process.md`.

## When to write one

Any decision that:
- chooses between real technology/approach alternatives,
- would be expensive or risky to reverse,
- affects more than one component or team,
- trades off one NFR against another,

gets an ADR. A routine implementation choice within already-decided
boundaries (e.g., which existing utility function to call) does not.

## How to write one well

- **Context** states the problem, not the solution — a reader should be
  able to disagree with your decision after reading only the context.
- **Options considered** must be real options given `project-config.md`
  constraints, not strawmen set up to make the chosen option look
  obvious.
- **Decision** is one clear statement, not a hedge ("we'll probably use
  X but maybe Y").
- **Consequences** must include at least one honest downside — an ADR
  with only upsides wasn't evaluated, it was justified after the fact.
- **Risks** names what could go wrong and, where possible, how it would
  be noticed (a metric, a type of failure).

## Numbering and status

- Numbered sequentially per the ID-allocation rule in
  `traceability/traceability-guide.md` (single counter, checked out
  before use).
- Status moves `proposed` -> `accepted` only after the required human
  approval (`quality-gates/gate-catalogue.md` row 05). A `superseded`
  ADR is never deleted — it stays, pointing at the ADR that replaced it,
  so the history of why stays readable.

## The one rule that matters most

An ADR is binding once accepted. Phase 06-10 agents implement *within*
it; discovering it's wrong routes back through Phase 05 for revision and
re-approval, not a quiet workaround in the code
(`phases/architecture-and-design-process.md` §8).
