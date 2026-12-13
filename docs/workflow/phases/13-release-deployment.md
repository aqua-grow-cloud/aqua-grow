# Phase 13 — Release and Deployment

## Objective
Release validated work to its target environment(s) safely and
reversibly.

## Required inputs
- Passed quality gates from Phases 11 and 12 for everything in the
  release scope.

## Responsible agent
Release Manager Agent, DevOps Engineer Agent.

## Activities
1. Prepare release notes mapping delivered stories to the original
   requirements.
2. Prepare the deployment plan appropriate to the project's actual
   deployment platform (as recorded in `project-config.md`) — e.g., a
   GitOps-managed Kubernetes rollout, a serverless deploy, a VM-based
   release. Do not assume a specific platform.
3. Define rollback steps before deploying, not after a failure.
4. Execute a staged rollout where the platform supports it, with
   verification at each stage.

## Expected deliverables
- Release notes.
- Deployment plan with rollback steps.
- Post-deployment verification evidence.

## Validation criteria
- Every released item traces to an approved requirement.
- Rollback steps exist and are considered executable before the release
  starts, not improvised during an incident.

## Entry criteria
- Phases 11 and 12 exit criteria met for the release scope.

## Exit criteria
- Release deployed, verified in the target environment, release notes
  published.

## Human approval required
Yes — release to production is always a human-approved action.

## Dependencies on previous phases
Phases 09-12.
