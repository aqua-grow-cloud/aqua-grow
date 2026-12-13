# Reusable AI Agentic Software Engineering Workflow

This directory holds a **project-independent** workflow: a repeatable set of
phases, agent responsibilities, templates and quality gates for running a
software project (greenfield, existing/enterprise, microservices, SaaS,
API-based, or modernisation/migration) with AI agents collaborating with a
human owner.

**Nothing in this directory may assume a specific language, framework,
database, cloud provider or business domain.** Project-specific detail
(like this repo's Vue/Spring Boot stack, multi-tenancy rules, or the aqua
farm domain) belongs in `AGENTS.md`, `ARCHITECTURE.md` and the project
config described below — never here.

## Layout

```
docs/workflow/
  README.md                     <- this file: entry point and execution guide
  QUICKSTART.md                 <- how to initialise this workflow for a new project
  adr-guidelines.md             <- how to write a good ADR
  testing-guidelines.md         <- consolidated testing expectations
  troubleshooting.md            <- when the workflow itself seems stuck
  IMPLEMENTATION_REPORT.md      <- what's built, validated, and outstanding
  config/
    project-config.template.md  <- one filled-in copy per project
    project-context.md          <- live, evolving summary of current project state
  phases/
    00-orchestrator.md          <- how phases are sequenced and gated
    01-discovery.md .. 14-operations.md
    requirements-engineering-process.md  <- stakeholder/discovery/
                                            classification detail for
                                            phases 01-04
    architecture-and-design-process.md   <- vision/principles, diagram
                                             levels, ADR scope and the
                                             anti-drift rule for 05-08
    delivery-planning-process.md         <- decomposition mechanics and
                                             detection rules for phase 09
    implementation-process.md            <- full engineering discipline
                                             and scope-control rules for
                                             phase 10
  agents/
    agent-catalogue.md
    responsibility-matrix.md
  templates/
    brd.md, frs.md, nfr.md, adr.md, epic-feature-story.md,
    task-brief.md, task-report.md, quality-gate-report.md
  quality-gates/
    gate-catalogue.md
    governance.md                        <- validation procedure,
                                             remediation, approval
                                             delegation, challenge rights
  traceability/
    traceability-guide.md
    decision-log.md
  examples/
    greenfield-example.md
    existing-project-example.md
  validation/
    2026-12-12-greenfield-saas-validation.md
```

## How to use this workflow

1. **Initiate a project.** Copy `config/project-config.template.md` to
   `config/project-config.md` and fill it in (Phase 1). This is the one
   place project-specific technology, scale and constraints are declared.
2. **Work phase by phase**, in order, per `phases/00-orchestrator.md`.
   Each phase file states its objective, inputs, responsible agent(s),
   activities, deliverables, entry/exit criteria and required human
   approval.
3. **Never skip a quality gate.** `quality-gates/gate-catalogue.md` defines
   the evidence required to exit each phase. A failed gate blocks
   dependent phases unless a documented exception is approved by the
   human owner (recorded in `traceability/decision-log.md`).
4. **Keep everything traceable.** Every requirement, architecture
   decision, story and test must trace back to a business objective per
   `traceability/traceability-guide.md`.
5. **Use the agent catalogue** (`agents/agent-catalogue.md`) to pick the
   right agent for each activity; the orchestrator phase file explains how
   agents hand off deliverables to each other.

## Relationship to this repo's existing instructions

- `AGENTS.md` (repo root) = project-specific coding/style conventions for
  Aqua Grow. It is an input to Phase 10 (Implementation), not part of this
  workflow.
- `.superpowers/sdd/task-N-brief.md` / `task-N-report.md` = an existing
  lightweight implementation-task pattern. `templates/task-brief.md` and
  `templates/task-report.md` in this workflow formalise and extend that
  same pattern so it keeps working unchanged.
- `docs/agentic-ai-opportunities.md` is unrelated: it is a domain analysis
  of farm-facing AI agents, not this engineering-process workflow.

## Status

Foundation, phases, agent catalogue, templates, quality gates,
governance and traceability are complete. One validation simulation has
been run and its findings fixed — see `IMPLEMENTATION_REPORT.md` for
results, known limitations and outstanding work before treating this as
battle-tested. Start with `QUICKSTART.md` to initialise this workflow on
a real project.
