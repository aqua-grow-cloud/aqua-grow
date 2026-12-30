package com.aquagrow.finance.controller;

import com.aquagrow.finance.dto.SaleFilter;
import com.aquagrow.finance.dto.SalePage;
import com.aquagrow.finance.dto.SaleResponse;
import com.aquagrow.finance.service.SaleReportService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/sales")
@RequiredArgsConstructor
public class SaleController {

    private final SaleReportService reportService;

    @GetMapping
    public SalePage list(@RequestParam(required = false) LocalDate from,
                         @RequestParam(required = false) LocalDate to,
                         @RequestParam(required = false) String batchId,
                         @RequestParam(required = false) String buyer,
                         @RequestParam(defaultValue = "0") int page,
                         @RequestParam(defaultValue = "50") int size) {
        return reportService.list(new SaleFilter(from, to, batchId, buyer), page, size);
    }

    /** Every sale of the period; without one, those without a date too. */
    @GetMapping("/entries")
    public List<SaleResponse> entries(@RequestParam(required = false) LocalDate from,
                                      @RequestParam(required = false) LocalDate to) {
        return reportService.entries(from, to);
    }
}
