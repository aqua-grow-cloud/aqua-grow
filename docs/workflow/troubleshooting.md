# Troubleshooting Guide

Problems with the *workflow itself* — not a specific project's bugs.

## "We're blocked and don't know why"

Check `config/project-context.md`'s "Current phase" and "Blocking
issues" fields first — the Orchestrator is required to keep these
current. If they're stale, that's itself the defect: the Orchestrator
missed an update.

## "A phase's entry criteria are met but we can't start"

Confirm the *scope* matches — Phase 09/10 entry criteria are per epic or
milestone (see `phases/00-orchestrator.md` phase sequencing rules), not
automatically the whole project. Check whether the blocked scope's own
Phase 05-08 deliverables are approved, not just some other epic's.

## "Two agents produced conflicting outputs"

This should have been caught by the Orchestrator
(`phases/00-orchestrator.md` responsibility 5) before either output was
passed downstream. If it wasn't caught: stop, don't let either agent
"win" by default, and escalate to the human owner per
`quality-gates/governance.md` §4. Record the resolution in
`traceability/decision-log.md`.

## "An approval has been pending a long time"

Check `project-config.md`'s "Approval SLA / escalation path." If it's
blank, that's a Phase 01 gap — go fill it in rather than waiting
indefinitely or letting an agent self-approve (`governance.md` §6).

## "A requirement changed after we'd already built against it"

This is a scope change, not a bug. Log it in
`traceability/decision-log.md`, flag every downstream artifact that
traced to the old version as "needs re-validation"
(`traceability-guide.md` rule 5), and re-run the gates for anything
flagged — don't patch silently.

## "An agent wants to fix something outside its current task"

Correct behaviour is to stop and report it as a new Phase 09 candidate
task (`phases/implementation-process.md` §12), not fold it into the
current diff. If it's already been folded in, that's a scope-discipline
defect to flag in the task's review, not something to let pass because
the fix is small.

## "IDs collide between two artifacts"

Should not happen if `traceability-guide.md` rule 2 (single counter per
artifact type, checked out before use) was followed. If it happened
anyway, treat it as a Phase 09 (or whichever phase) retroactive fix:
renumber the later-created item, update every reference to it, and note
the correction in `config/project-context.md`.

## "We don't know which agent should do X"

Check `agents/responsibility-matrix.md` first (phase -> owning agent),
then `agents/agent-catalogue.md` for that agent's exact scope. If neither
clearly covers it, that's a gap to raise with the human owner — don't
guess and proceed.

## "Implementation work ended up committed directly to the trunk"

Should not happen — Phase 10's entry criteria require a dedicated branch
to exist before the first task starts (`implementation-process.md` §0).
If it happened anyway: create the branch now, move the uncommitted/
unpushed work onto it (a plain branch switch carries uncommitted changes
across automatically; already-pushed trunk commits need `git cherry-pick`
or an equivalent onto the new branch, then reverting them on the trunk),
and record the correction in `config/project-context.md`. Treat the
gap itself as a finding worth a one-line note in the initiative's
Phase 10 task report, not something to quietly fix and never mention.

## "This workflow doesn't fit our project's situation"

Check `config/project-config.md` first — most project-specific
adaptation should happen there (approval delegation, SLA, tech stack),
not by editing the generic phase/template/gate files. If the generic
workflow genuinely doesn't fit (e.g., a one-day prototype doesn't need
14 phases), that's a human decision to explicitly scale down, recorded
in the decision log — not a silent skip.
