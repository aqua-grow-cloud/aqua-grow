package com.aquagrow.finance.dto;

import com.aquagrow.finance.service.EmployeeService.NewEmployee;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * @param companyId for a new worker: the company they are paid through from the start, or none
 * @param version   for a change: the version that was looked at
 */
public record EmployeeRequest(@NotBlank String name, String role, @NotNull BigDecimal monthlySalary,
                              LocalDate joinedOn, LocalDate leftOn, String whatsappNumber, String companyId,
                              Long version) {

    public NewEmployee toNewEmployee() {
        return new NewEmployee(name, role, monthlySalary, joinedOn, leftOn, whatsappNumber);
    }
}
