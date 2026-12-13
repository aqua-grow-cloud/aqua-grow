# Quick-Start Guide

How to initialise this workflow for a brand-new project, in order.

1. **Copy the config template.**
   `cp docs/workflow/config/project-config.template.md docs/workflow/config/project-config.md`
   (for a new repo, copy the whole `docs/workflow/` directory into it
   first).
2. **Fill in `project-config.md`.** Identity, technology (only what's
   actually decided — leave the rest blank), constraints, approval SLA.
   Don't guess at technology choices that belong in Phase 05.
3. **Reset `project-context.md`.** Clear the phase-history table and ID
   counters back to their starting state (001) for a new project; keep
   them running if you're starting a new cycle of an existing project.
4. **Start at Phase 01** (`phases/01-discovery.md`). Work phase by phase,
   in order, per `phases/00-orchestrator.md`'s sequencing rules.
5. **Use the matching template** for every deliverable
   (`templates/*.md`) — don't freehand a BRD or ADR in a different shape.
6. **Check the gate before calling a phase done.**
   `quality-gates/gate-catalogue.md` for what's required,
   `quality-gates/governance.md` for how it's actually validated.
7. **Never skip human approval** where a phase requires it. If the
   approver is unavailable, follow `governance.md` §6, not a workaround.
8. **At the end of a cycle**, Phase 14's follow-up items become the next
   cycle's Phase 01 input — the workflow repeats, it doesn't end.

## If the project is not greenfield

Same steps, with two differences:
- Phase 01 must capture the *existing* system honestly (what's there,
  what can't change) in `project-config.md`'s "Existing codebase
  constraints" field — don't skip this because "it's obvious."
- Phases 05-08 treat the existing architecture as a constraint, not a
  blank slate — new ADRs explain how a new decision fits with or changes
  what's already there (see `examples/existing-project-example.md`).

## Common mistakes this workflow is designed to catch

- Starting Phase 05 before Phase 02-04 are approved (blocked by entry
  criteria).
- An agent promoting its own assumption to a confirmed requirement
  (blocked by the classification discipline in
  `phases/requirements-engineering-process.md`).
- Implementation quietly changing the architecture (blocked by
  `phases/architecture-and-design-process.md` §8).
- Claiming a test passed without running it (blocked by
  `quality-gates/governance.md` §1 validation procedures).

See `examples/greenfield-example.md` and
`examples/existing-project-example.md` for full walkthroughs, and
`troubleshooting.md` if something in the workflow itself seems stuck.
