package com.aquagrow.finance.dto;

import com.aquagrow.finance.service.LeaseService.NewInstalment;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;

public record InstalmentRequest(@NotNull LocalDate dueDate, @NotNull BigDecimal amount, String batchId,
                                String batchName) {

    public NewInstalment toNewInstalment() {
        return new NewInstalment(dueDate, amount, batchId, batchName);
    }
}
