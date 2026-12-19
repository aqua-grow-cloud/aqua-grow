package com.aquagrow.warehouse.controller;

import com.aquagrow.warehouse.dto.AvailabilityResponse;
import com.aquagrow.warehouse.security.OperatorScope;
import com.aquagrow.warehouse.service.CompanyService;
import com.aquagrow.warehouse.service.ReservationService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** What the caller's company may draw of each feed type: never the stock itself or other companies' share. */
@RestController
@RequestMapping("/api/availability")
@RequiredArgsConstructor
public class AvailabilityController {

    private final CompanyService companyService;

    private final ReservationService reservationService;

    @GetMapping
    public List<AvailabilityResponse> mine() {
        String companyId = companyService.requireEnrolled().getTenantId();
        // Every company's reservations count, so they are read in operator scope; only the sum leaves it
        return OperatorScope.call(() -> reservationService.availabilityFor(companyId));
    }
}
