package com.aquagrow.warehouse.controller;

import com.aquagrow.warehouse.dto.UsageRow;
import com.aquagrow.warehouse.service.UsageService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;
import java.util.List;

/** A company's own monthly feed usage. */
@RestController
@RequestMapping("/api/usage")
@RequiredArgsConstructor
public class UsageController {

    private final UsageService usageService;

    @GetMapping("/mine")
    public List<UsageRow> mine(@RequestParam(required = false) YearMonth from,
                               @RequestParam(required = false) YearMonth to,
                               @RequestParam(required = false) String feedType) {
        return usageService.forMyCompany(from, to, feedType);
    }
}
