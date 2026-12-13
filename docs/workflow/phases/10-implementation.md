# Phase 10 — Implementation

## Objective
Implement each approved story through disciplined, test-first engineering
practice, without expanding scope or silently diverging from approved
design.

## Required inputs
- An approved story/task from Phase 09, with its traced requirement and
  architecture references.
- The project's own coding standards (e.g., `AGENTS.md`).

## Responsible agent
Development Agent.

See `implementation-process.md` for the full discipline behind each loop
step, plus rules on existing-codebase preservation, backward
compatibility, dependencies, error handling, logging, security,
performance, quality, coverage, documentation and scope discipline.

## Activities (per task — see `templates/task-brief.md` /
`templates/task-report.md`, which formalise this repo's existing
`.superpowers/sdd` brief/report pattern)
1. Read the relevant requirement(s) and architecture/design references.
2. Inspect the existing implementation the task touches.
3. Identify relevant ADRs and technical conventions.
4. Write an implementation plan and identify risks/dependencies.
5. Define tests before implementation.
6. RED: run the new test(s) and show the expected failure.
7. GREEN: implement the minimum to pass.
8. REFACTOR: improve without changing behaviour; re-run tests.
9. Execute full automated validation (not just the new test).
10. Perform code review (self or Code Review Agent) against the project's
    standards.
11. Update documentation affected by the change.
12. Write the task report with actual command output, not a paraphrase.

## Expected deliverables
- Code + tests + updated docs.
- `task-N-report.md` with verification evidence.

## Validation criteria
- Every test claimed to pass was actually executed, with output inspected
  in this task's report.
- No change outside the task's declared scope.
- Existing public behaviour preserved unless the task explicitly changes
  it (and that change traces to an approved requirement).

## Entry criteria
- Story meets Phase 09 exit criteria; dependencies already implemented or
  explicitly stubbed per the plan.
- A dedicated branch for this initiative exists and is checked out — see
  `implementation-process.md` §0. Not met if the current branch is the
  project's trunk.

## Exit criteria
- All tests pass, code reviewed, documentation updated, task report
  filed.
- Work remains on the initiative's dedicated branch — it was never
  committed directly to the trunk at any point in this phase.

## Human approval required
For scope changes, new dependencies, or any deviation from the approved
design; routine implementation within scope does not require per-task
approval unless `project-config.md` says otherwise.

## Dependencies on previous phases
Phase 09 (and transitively 02-08).
