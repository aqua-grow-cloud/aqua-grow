package com.aquagrow.warehouse.controller;

import com.aquagrow.warehouse.dto.AccessRequest;
import com.aquagrow.warehouse.dto.AccessResponse;
import com.aquagrow.warehouse.dto.TokenResponse;
import com.aquagrow.warehouse.idempotency.IdempotencyService;
import com.aquagrow.warehouse.idempotency.IdempotentRequest;
import com.aquagrow.warehouse.security.Caller;
import com.aquagrow.warehouse.security.CallerContext;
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

/**
 * A company's requests for feed. Only asking takes an Idempotency-Key: collecting a token must not be stored as a
 * response, and closing can simply be repeated.
 */
@RestController
@RequestMapping("/api/access-requests")
@RequiredArgsConstructor
public class AccessController {

    private final AccessService accessService;

    private final IdempotencyService idempotency;

    @PostMapping
    public AccessResponse request(@RequestHeader("Idempotency-Key") String idempotencyKey,
                                  @Valid @RequestBody AccessRequest request) {
        Caller caller = CallerContext.get();
        // The account is part of the request, so that one branch cannot be handed another's result
        return idempotency.execute(caller.companyId(), idempotencyKey,
                IdempotentRequest.of("access-requests.create", request, caller.accountId()), AccessResponse.class,
                () -> AccessResponse.of(accessService.request(request), accessService.today()));
    }

    /** Every request of the caller's company. */
    @GetMapping("/mine")
    public List<AccessResponse> mine() {
        return accessService.findMine().stream()
                .map(access -> AccessResponse.of(access, accessService.today()))
                .toList();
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
        return AccessResponse.of(accessService.close(id), accessService.today());
    }
}
