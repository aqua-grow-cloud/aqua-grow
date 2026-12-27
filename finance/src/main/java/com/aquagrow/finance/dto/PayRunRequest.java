package com.aquagrow.finance.dto;

import com.aquagrow.finance.service.PayRunService.PayLine;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.YearMonth;
import java.util.List;

/** @param paid none while the pay is still owed */
public record PayRunRequest(@NotNull YearMonth month, @NotEmpty List<@NotNull PayLine> lines, String batchId,
                            String batchName, @Valid PaidRequest paid) {
}
