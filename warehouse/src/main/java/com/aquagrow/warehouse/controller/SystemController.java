package com.aquagrow.warehouse.controller;

import com.aquagrow.warehouse.dto.AccessResponse;
import com.aquagrow.warehouse.dto.CancelDrawRequest;
import com.aquagrow.warehouse.dto.DrawResult;
import com.aquagrow.warehouse.dto.ReturnResult;
import com.aquagrow.warehouse.dto.SystemCloseRequest;
import com.aquagrow.warehouse.dto.SystemReturnRequest;
import com.aquagrow.warehouse.idempotency.IdempotencyService;
import com.aquagrow.warehouse.security.OperatorScope;
import com.aquagrow.warehouse.service.AccessService;
import com.aquagrow.warehouse.service.DrawService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * What the api's system login may do when no user is signed in: undo a draw it could not record, finish a return,
 * and close an access when a batch ends. It can never draw. The login has no company, so each request names one,
 * and the services check that the record belongs to it.
 */
@RestController
@RequestMapping("/api/system")
@RequiredArgsConstructor
public class SystemController {

    private final DrawService drawService;

    private final AccessService accessService;

    private final IdempotencyService idempotency;

    /** The key is the one the draw was, or would have been, made with. Repeats return the same result. */
    @PostMapping("/draws/cancel")
    public DrawResult cancel(@RequestBody CancelDrawRequest request) {
        return OperatorScope.call(() -> drawService.cancel(request.companyId(), request.key()));
    }

    /** As the company's own return, under the same key: a return started by a user can be finished here. */
    @PostMapping("/draws/{issueId}/returns")
    public ReturnResult giveBack(@RequestHeader("Idempotency-Key") String idempotencyKey,
                                 @PathVariable String issueId, @RequestBody SystemReturnRequest request) {
        return OperatorScope.call(() -> idempotency.execute(request.companyId(), idempotencyKey,
                DrawService.returnRequest(issueId, request.kg()),
                ReturnResult.class, () -> drawService.returnAsSystem(request.companyId(), issueId, request.kg())));
    }

    @PostMapping("/access/{id}/close")
    public AccessResponse close(@PathVariable String id, @RequestBody SystemCloseRequest request) {
        return OperatorScope.call(() -> AccessResponse.of(accessService.closeAsSystem(request.companyId(), id),
                accessService.today()));
    }
}
