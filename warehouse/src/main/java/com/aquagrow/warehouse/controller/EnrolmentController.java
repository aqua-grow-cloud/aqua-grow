package com.aquagrow.warehouse.controller;

import com.aquagrow.warehouse.dto.EnrolmentRequest;
import com.aquagrow.warehouse.dto.MeResponse;
import com.aquagrow.warehouse.service.CompanyService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** A company asks to enrol with the warehouse. The operator decides. */
@RestController
@RequestMapping("/api/enrolment")
@RequiredArgsConstructor
public class EnrolmentController {

    private final CompanyService companyService;

    @PostMapping
    public MeResponse request(@Valid @RequestBody EnrolmentRequest request) {
        return new MeResponse(companyService.request(request.name()).getStatus().name());
    }
}
