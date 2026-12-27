package com.aquagrow.warehouse.controller;

import com.aquagrow.warehouse.dto.AccessChangeRequest;
import com.aquagrow.warehouse.dto.AccessChangeResponse;
import com.aquagrow.warehouse.dto.AccessRequest;
import com.aquagrow.warehouse.dto.AccessResponse;
import com.aquagrow.warehouse.dto.TokenResponse;
import com.aquagrow.warehouse.idempotency.IdempotencyService;
import com.aquagrow.warehouse.idempotency.IdempotentRequest;
import com.aquagrow.warehouse.security.Caller;
import com.aquagrow.warehouse.security.CallerContext;
import com.aquagrow.warehouse.service.AccessChangeService;
import com.aquagrow.warehouse.service.AccessService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * A company's requests for feed, and for changes to them. Only asking takes an Idempotency-Key: collecting a token must not be stored as a
 * response, and closing can simply be repeated.
 */
@RestController
@RequestMapping("/api/access-requests")
@RequiredArgsConstructor
public class AccessController {

    private final AccessService accessService;

    private final AccessChangeService changeService;

    private final IdempotencyService idempotency;

    @PostMapping
    public AccessResponse request(@RequestHeader("Idempotency-Key") String idempotencyKey,
                                  @Valid @RequestBody AccessRequest request) {
        Caller caller = CallerContext.get();
        // The account is part of the request, so that one branch cannot be handed another's result
        return idempotency.execute(caller.companyId(), idempotencyKey,
                IdempotentRequest.of("access-requests.create", request, caller.accountId()), AccessResponse.class,
                () -> accessService.toResponse(accessService.request(request)));
    }

    /** Asks to extend or widen an approved access, which keeps working as it is until the operator approves. */
    @PostMapping("/{id}/changes")
    public AccessChangeResponse change(@RequestHeader("Idempotency-Key") String idempotencyKey,
                                       @PathVariable String id, @Valid @RequestBody AccessChangeRequest request) {
        Caller caller = CallerContext.get();
        return idempotency.execute(caller.companyId(), idempotencyKey,
                IdempotentRequest.of("access-changes.create", request, id, caller.accountId()),
                AccessChangeResponse.class, () -> changeService.toResponse(changeService.ask(id, request)));
    }

    /** Every request of the caller's company. */
    @GetMapping("/mine")
    public List<AccessResponse> mine() {
        return accessService.toResponses(accessService.findMine(), Map.of());
    }

    /** A new token, which replaces the last. Never cached. */
    @PostMapping("/{id}/token")
    public ResponseEntity<TokenResponse> collectToken(@PathVariable String id) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new TokenResponse(accessService.collectToken(id)));
    }

    @PostMapping("/{id}/close")
    public AccessResponse close(@PathVariable String id) {
        return accessService.toResponse(accessService.close(id));
    }
}
