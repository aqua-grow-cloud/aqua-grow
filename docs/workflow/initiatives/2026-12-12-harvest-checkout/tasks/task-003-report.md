# Task Report — STORY-003: Available-stock read endpoint

- **Task brief:** `tasks/task-003-brief.md`

## RED
New test methods (`getAvailableStock_resolvesFishTypeNamesAndIncludesZeroBalances`
in `FishStockBalanceServiceTest`, `getAvailableFishStock_shouldReturnAvailableStock`
in `PondControllerTest`) failed to compile against the pre-change service/
controller (no `getAvailableStock` method, no endpoint) before
implementation.

## GREEN
Commands:
`./gradlew :api:test --tests "com.aquagrow.api.service.FishStockBalanceServiceTest" --tests "com.aquagrow.api.controller.PondControllerTest"`
→ `BUILD SUCCESSFUL`.

## REFACTOR
None needed.

## Full validation
`./gradlew :api:test` (whole `api` module) → `BUILD SUCCESSFUL`, no
regressions in the rest of `PondControllerTest` or elsewhere.

## Notes
- `getAvailableStock` reads `FishStockBalanceRepository.findByTenantIdAndPondId`
  directly — confirmed this naturally satisfies "zero-balance fish types
  shown, not omitted" (STORY-003 acceptance criterion 2) since decrementing
  a balance to zero never deletes the row.
- `PondController.getAvailableFishStock` reads the tenant id from
  `TenantContext` the same way other controllers in this codebase do; the
  controller test uses `any()` for that argument since `TenantContext` is
  populated by a servlet filter not present in the `@WebMvcTest` slice —
  consistent with how this codebase's other controller tests handle
  tenant-scoped calls.

## Scope check
No change outside STORY-003: one new DTO, one new repository finder, one
new service method, one new controller endpoint, and their tests.

## Outcome
**Done.** New endpoint implemented and tested at both service and
controller level; full `api` suite green.
