# Phase 11 — Testing and Quality Assurance

## Objective
Provide independent evidence that implemented work meets its functional
requirements and acceptance criteria, running continuously alongside
Phase 10 rather than only at the end.

## Required inputs
- Implemented stories/tasks from Phase 10.
- Acceptance criteria from the FRS/story.

## Responsible agent
Test Engineer Agent.

## Activities
1. Maintain a test plan mapping acceptance criteria to automated and, if
   needed, manual test cases.
2. Execute the full test suite, not only tests touched by the latest
   change.
3. Track coverage against both code and requirements (a requirement with
   no test is a gap even if code coverage is high).
4. Log defects with severity and link to the originating requirement or
   task.

## Expected deliverables
- Test plan.
- Coverage report (code and requirement coverage).
- Defect log.

## Validation criteria
- Every acceptance criterion has at least one test case, executed, with
  a recorded result.
- No defect of severity "critical" or "high" is open at phase exit.

## Entry criteria
- At least one implemented story exists (Phase 10 running or complete for
  the scope under test).

## Exit criteria
- Test plan executed, coverage report produced, no open
  critical/high-severity defects for the release scope.

## Human approval required
No for routine test runs; yes for accepting a release with known
lower-severity defects.

## Dependencies on previous phases
Phase 10 (runs concurrently with it).
