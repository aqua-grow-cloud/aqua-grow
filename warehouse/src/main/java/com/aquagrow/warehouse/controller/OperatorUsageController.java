package com.aquagrow.warehouse.controller;

import com.aquagrow.warehouse.dto.UsageRow;
import com.aquagrow.warehouse.security.OperatorScope;
import com.aquagrow.warehouse.service.UsageService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;
import java.util.List;

/** Every company's monthly feed usage, for the operator. */
@RestController
@RequestMapping("/api/operator/usage")
@RequiredArgsConstructor
public class OperatorUsageController {

    private final UsageService usageService;

    @GetMapping
    public List<UsageRow> usage(@RequestParam(required = false) YearMonth from,
                                @RequestParam(required = false) YearMonth to,
                                @RequestParam(required = false) String feedType) {
        return OperatorScope.call(() -> usageService.forAllCompanies(from, to, feedType));
    }
}
