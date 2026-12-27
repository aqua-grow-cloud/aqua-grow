package com.aquagrow.finance.dto;

import com.aquagrow.finance.service.LeaseService.NewLease;
import com.aquagrow.finance.service.LeaseService.PondRef;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * @param ratePerAcre       none if one sum was agreed
 * @param replacesExpenseId a lease expense copied from the farm app, which this lease takes the place of
 */
public record LeaseRequest(@NotBlank String owner, @NotEmpty List<@NotNull PondRef> ponds, @NotNull BigDecimal acres,
                           BigDecimal ratePerAcre, @NotNull BigDecimal total, @NotNull LocalDate start,
                           @NotNull LocalDate end, @NotEmpty List<@NotNull @Valid InstalmentRequest> instalments,
                           String replacesExpenseId) {

    public NewLease toNewLease() {
        return new NewLease(owner, ponds, acres, ratePerAcre, total, start, end,
                instalments.stream().map(InstalmentRequest::toNewInstalment).toList(), replacesExpenseId);
    }
}
