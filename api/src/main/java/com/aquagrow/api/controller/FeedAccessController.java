package com.aquagrow.api.controller;

import com.aquagrow.api.dto.EnrolmentRequest;
import com.aquagrow.api.dto.FeedAccessOverview;
import com.aquagrow.api.dto.FeedAccessRequest;
import com.aquagrow.api.dto.FeedAccessView;
import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.api.service.FeedAccessService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** A farm's access to warehouse feed. The feed token stays in the api and is never returned. */
@RestController
@RequestMapping("/api/feed-access")
@RequiredArgsConstructor
public class FeedAccessController {

    private final FeedAccessService feedAccessService;

    /** The company's standing with the warehouse, this account's requests and the feed available to it. */
    @GetMapping
    public FeedAccessOverview overview(@RequestParam(required = false) String batchId) {
        return feedAccessService.overview(batchId);
    }

    /** Asks the warehouse for feed for a batch. Repeat with the same Idempotency-Key to retry. */
    @PostMapping
    public FeedAccessView request(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                  @Valid @RequestBody FeedAccessRequest request) {
        if (!StringUtils.hasText(idempotencyKey)) {
            throw new BusinessException("An Idempotency-Key header is needed");
        }
        return feedAccessService.request(idempotencyKey, request);
    }

    /** Asks the warehouse to enrol the company. Repeating it changes nothing, so it needs no key. */
    @PostMapping("/enrolment")
    public FeedAccessOverview enrol(@Valid @RequestBody EnrolmentRequest request) {
        return feedAccessService.requestEnrolment(request.name());
    }
}
