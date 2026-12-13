# Testing Guidelines

Consolidates the testing expectations spread across
`phases/11-testing-qa.md` and `phases/implementation-process.md` §10 into
one reference for the Test Engineer Agent and Development Agent.

## What gets tested, and when

- **Per task (Phase 10, continuous):** the Development Agent writes
  tests first (RED), makes them pass (GREEN), and re-runs them after
  REFACTOR. This covers the task's own acceptance criteria.
- **Per story/release scope (Phase 11, continuous alongside Phase 10):**
  the Test Engineer Agent runs the **full** suite relevant to the scope,
  not just new tests, and maps results to acceptance criteria, not just
  to code coverage.
- **Security/performance (Phase 12):** separate from functional testing —
  see `phases/12-security-performance.md`. Don't conflate a passing
  functional suite with a passing NFR validation.

## Requirement coverage vs. code coverage

Code coverage percentage is not the target — **requirement coverage** is:
every "Confirmed" FRS acceptance criterion has at least one test that
names it (`traceability/traceability-guide.md` rule 4). A high code
coverage number with untraced tests does not satisfy Phase 11's exit
criteria.

## Evidence discipline

- A test result is only real if it was actually executed and its output
  inspected in the current cycle (not quoted from memory or a prior run).
  This is enforced at the gate level in `quality-gates/governance.md` §1
  ("re-run the task's full validation command and compare output").
- Flaky tests are a defect to fix, not a result to re-run until green and
  not mention the failures.

## Defect logging

- Every defect gets a severity (critical/high/medium/low) and links to
  the requirement or task it violates.
- Severity is about user/business impact, not implementation difficulty —
  a one-line fix that corrupts tenant data is still critical.

## What Phase 11 exit actually checks

See `quality-gates/gate-catalogue.md` row 11 and
`quality-gates/governance.md`'s validation procedure for Phase 11: every
acceptance criterion in scope has a *current-cycle* test result, and no
critical/high defect is open without a recorded, approved exception.
