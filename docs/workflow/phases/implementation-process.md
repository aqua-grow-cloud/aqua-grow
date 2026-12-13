# Agentic Implementation Process

Expands Phase 10 (and the Development Agent's role) with the disciplined
engineering practice every task must follow, and the rules that keep
implementation inside its approved scope.

## 0. Branch isolation (check before the first task of an initiative)

Before any task in Phase 10 writes a single line of product code, confirm
the work lands on a dedicated branch, not the trunk (`main`/`master`/
`trunk`, whatever the project's default is):

1. Check the current branch. If it's the trunk, **stop and create one**
   before proceeding — e.g. `git checkout -b feature/<initiative-slug>`
   (or the project's own naming convention if `project-config.md`
   specifies one). Do this once per initiative, not once per task.
2. If a branch already exists for this initiative (a prior task already
   created it), switch to it instead of creating a second one.
3. Record the branch name in `config/project-context.md`'s phase history
   for this initiative, so the Orchestrator and any later task can find
   it without re-deriving it.
4. This check is cheap and easy to skip by habit — it must happen
   *before* the first file write of Phase 10, not be noticed afterward
   when the commits are already sitting on the trunk.

## 1. The twelve-step task loop

Already listed in `phases/10-implementation.md`; this section explains
each step's intent so it isn't followed mechanically without understanding
why.

1. **Read the relevant requirements.** Know which FRS item and acceptance
   criteria this task satisfies before touching code.
2. **Inspect the existing implementation.** For any non-greenfield task,
   read the code the task will touch, not just the area around where new
   code will be added — a change that looks local can break a caller
   elsewhere.
3. **Identify relevant architecture decisions.** Find the ADR(s) and
   component design this task must conform to.
4. **Develop an implementation plan.** Write it down
   (`templates/task-brief.md`) before coding — this is what lets a
   reviewer or the orchestrator catch a scope problem before work starts,
   not after.
5. **Identify risks and dependencies.** What could this break, what must
   land first.
6. **Define tests before implementation.** Tests encode the acceptance
   criteria; writing them first is what makes RED meaningful.
7. **RED.** Run the new test(s) and observe the actual failure. A test
   that passes before implementation exists is testing nothing — treat
   that as a defect in the test, not a shortcut taken.
8. **GREEN.** Implement the minimum needed to pass. Resist adding
   anything the task brief didn't scope, even if "it's right there."
9. **REFACTOR.** Improve structure without changing behaviour; re-run
   the same tests to prove behaviour didn't change.
10. **Execute full automated validation.** Not just the new tests — the
    project's whole relevant test suite (per `AGENTS.md` or equivalent),
    so a regression elsewhere is caught here, not in Phase 11.
11. **Code review.** Independent pass (Code Review Agent or a human)
    against the project's standards and the task brief's declared scope.
12. **Update documentation and report.** Any doc the change affects, plus
    the task report with actual command output.

## 2. Existing codebase preservation

- Treat existing code, tests, and configuration as intentional unless
  there's a specific, approved reason to change them (a story, a bug
  report, an ADR).
- Before deleting or substantially rewriting a file, check whether it's
  covered by an existing test, feature, or another task in progress —
  silent removal of something still in use is a defect, not a cleanup.
- Preserve existing naming, structure and conventions from the
  surrounding code and the project's own `AGENTS.md` (or equivalent) —
  do not introduce a competing pattern in one corner of the codebase.

## 3. Backward compatibility

- A change to a public interface (API contract, exported function,
  database schema visible to other services) is backward-incompatible
  unless proven otherwise; proving otherwise means showing existing
  callers/tests still pass unchanged.
- Any genuinely required breaking change is an architectural change
  (see `architecture-and-design-process.md` section 8) — it needs an ADR
  and approval, not a direct edit discovered to be "necessary" mid-task.
- Database migrations: follow the project's existing migration tooling
  rules exactly (e.g., this repo's Liquibase rule — never modify an
  existing changeset, always add a new one).

## 4. Dependency management

- Adding a new library/package is a decision with cost (security surface,
  maintenance, license) — it is proposed, not silently added, and traces
  back to why the task brief's plan needs it. If the task brief didn't
  anticipate it, stop and get it approved before adding it.
- Prefer what the project already depends on for an equivalent need over
  introducing a second library that does the same thing.

## 5. Error handling

- Error handling is part of the acceptance criteria (see
  `requirements-engineering-process.md` section 3), not an afterthought.
  No task is "done" with only the happy path implemented if the use case
  defined alternate/error flows.
- Follow the project's established error-handling pattern (e.g., this
  repo's rule: global `@ControllerAdvice`/`useApiAction`, no try-catch
  scattered in controllers or components) rather than inventing a
  per-task pattern.

## 6. Logging and observability

- Follow the observability architecture recorded in Phase 05-06 (what
  gets logged, at what level, what gets measured) — don't add logging
  ad hoc per task without checking it.
- Never log secrets, credentials, or full payloads containing personal
  data; log identifiers and state transitions instead.

## 7. Security

- Apply the project's security conventions (authn/authz checks,
  multi-tenant or equivalent isolation filters, input validation) to
  every new endpoint or data access path — this is not optional per-task
  judgement, it's the ADR/NFR already approved in Phases 04-05.
- Treat any new data access path touching sensitive data (e.g., this
  repo's HR/payroll data) as requiring the same protection as existing
  equivalent paths, even if the immediate task doesn't mention security.

## 8. Performance

- If the story's acceptance criteria or its NFR has a measurable target,
  the task isn't done until there's at least a sanity check against it
  (not necessarily full load testing — that's Phase 12 — but an obvious
  regression, like an N+1 query, is not acceptable to ship "for now").

## 9. Code quality

- Match the surrounding code's style and density (including comment
  density) rather than imposing a different standard in new code.
- Keep functions/components focused; a task that balloons into touching
  many unrelated areas is a sign the task was mis-scoped at Phase 09 —
  report it rather than pushing through.

## 10. Test coverage

- Every acceptance criterion has at least one test, and that test was
  actually run (step 7/8/10 above) with output inspected — an agent
  reporting "tests pass" without having executed them is treated as a
  fabricated result, which the quality gates explicitly forbid.
- Coverage of error/alternate flows is checked, not just the main flow.

## 11. Documentation

- Update: API contract docs if the contract changed (and get Phase 08's
  owning agent to re-approve — a contract is not changed unilaterally
  during implementation, see architectural-drift rule), README/usage
  docs if behaviour visible to users or operators changed, and the
  component design doc if implementation revealed a correction to it
  (again via the owning architecture agent, not a silent edit).

## 12. Scope discipline

- The task brief is the scope. An agent that discovers additional,
  unrelated work while implementing (a bug, a missing validation, a
  refactor opportunity) reports it as a new candidate task for Phase 09,
  it does not fold it into the current task's diff.
- "While I'm in here" is the most common source of silent scope
  expansion — treat it as a prompt to stop and report, not a reason to
  keep going.
