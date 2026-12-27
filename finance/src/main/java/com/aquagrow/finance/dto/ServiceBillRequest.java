package com.aquagrow.finance.dto;

import com.aquagrow.finance.service.ServiceBillService.BillLine;
import com.aquagrow.finance.service.ServiceBillService.NewBill;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

/** @param paid what was paid at once, or none */
public record ServiceBillRequest(@NotBlank String companyId, @NotNull YearMonth month,
                                 @NotEmpty List<@NotNull BillLine> lines, BigDecimal fee, String batchId,
                                 String batchName, @Valid PaymentRequest paid) {

    public NewBill toNewBill() {
        return new NewBill(companyId, month, lines, fee, batchId, batchName,
                paid == null ? null : paid.toNewPayment());
    }
}
