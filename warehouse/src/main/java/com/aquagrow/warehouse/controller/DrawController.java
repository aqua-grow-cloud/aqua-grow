package com.aquagrow.warehouse.controller;

import com.aquagrow.warehouse.dto.DrawRequest;
import com.aquagrow.warehouse.dto.DrawResult;
import com.aquagrow.warehouse.dto.ReturnRequest;
import com.aquagrow.warehouse.dto.ReturnResult;
import com.aquagrow.warehouse.idempotency.IdempotencyService;
import com.aquagrow.warehouse.idempotency.IdempotentRequest;
import com.aquagrow.warehouse.security.Caller;
import com.aquagrow.warehouse.security.CallerContext;
import com.aquagrow.warehouse.service.DrawService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** A company draws feed against its token and gives feed back. Both need an Idempotency-Key. */
@RestController
@RequestMapping("/api/draws")
@RequiredArgsConstructor
public class DrawController {

    private final DrawService drawService;

    private final IdempotencyService idempotency;

    /** A missing token is refused by the service as not valid, so the refusal reads the same either way. */
    @PostMapping
    public DrawResult draw(@RequestHeader("Idempotency-Key") String idempotencyKey,
                           @RequestHeader(value = "X-Feed-Token", required = false) String token,
                           @RequestBody DrawRequest request) {
        Caller caller = CallerContext.get();
        // The account is part of the request, so that one branch cannot be handed another's result
        return idempotency.execute(caller.companyId(), idempotencyKey,
                IdempotentRequest.of(DrawService.DRAW, request, caller.accountId()), DrawResult.class,
                () -> drawService.draw(request, token));
    }

    /** No token: returning feed is always allowed to the account that drew it. */
    @PostMapping("/{issueId}/returns")
    public ReturnResult giveBack(@RequestHeader("Idempotency-Key") String idempotencyKey,
                                 @PathVariable String issueId, @RequestBody ReturnRequest request) {
        Caller caller = CallerContext.get();
        // Checked before the key is looked up, so that a repeat cannot hand another account the result. The key
        // is shared with the system return, which has no account, so the account is not part of the request.
        drawService.requireOwnIssue(issueId);
        return idempotency.execute(caller.companyId(), idempotencyKey,
                DrawService.returnRequest(issueId, request.kg()),
                ReturnResult.class, () -> drawService.returnFeed(issueId, request.kg()));
    }
}
