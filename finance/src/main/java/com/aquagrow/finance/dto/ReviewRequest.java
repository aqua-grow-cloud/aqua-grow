package com.aquagrow.finance.dto;

import com.aquagrow.finance.model.ExpenseType;
import jakarta.validation.constraints.NotNull;

public record ReviewRequest(@NotNull ExpenseType type, String detail) {
}
