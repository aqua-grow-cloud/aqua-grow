package com.aquagrow.api.warehouse;

import com.aquagrow.warehouse.contract.WarehouseApi;

import java.math.BigDecimal;
import java.util.List;

/**
 * The calls the farm makes to the feed warehouse. All but the {@code system...} ones are for the company of the current
 * call.
 * <p>
 * A refusal becomes a {@link com.aquagrow.api.exception.WarehouseRefusalException} carrying the warehouse's message and
 * status. An unknown outcome becomes a {@link com.aquagrow.api.exception.WarehouseUnavailableException}.
 */
public interface WarehouseClient {

    /** NOT_ENROLLED, REQUESTED, REJECTED, ENROLLED, ACTIVE or SUSPENDED. */
    String me();

    /** Asks for the company to be enrolled; answers its status. Repeating it changes nothing. */
    String requestEnrolment(String name);

    List<WarehouseApi.Availability> availability();

    /**
     * Asks for access. The body is sent as given, byte for byte, so that a retry under the same key is the same
     * request to the warehouse.
     */
    WarehouseApi.Access requestAccess(String idempotencyKey, String jsonBody);

    /** Asks to extend or widen an approved access. */
    WarehouseApi.AccessChange changeAccess(String idempotencyKey, String accessId,
                                           WarehouseApi.AccessChangeRequest request);

    /** Every request of the company, newest first. */
    List<WarehouseApi.Access> myAccesses();

    /** A new token, which replaces the last one. Never tried twice. */
    String collectToken(String accessId);

    /**
     * Draws with a body stored earlier, sent as given, byte for byte, so that a resend under the same key is the
     * same request to the warehouse.
     */
    WarehouseApi.DrawResult draw(String idempotencyKey, String feedToken, String jsonBody);

    /** Gives feed back from an issue. Needs no token. */
    WarehouseApi.ReturnResult returnFeed(String idempotencyKey, String issueId, BigDecimal kg);

    /** Undoes the draw the company made, or would make, with this key. Repeatable. */
    WarehouseApi.DrawResult systemCancelDraw(String companyId, String idempotencyKey);

    /** As the company's own return, under the same key. */
    WarehouseApi.ReturnResult systemReturn(String idempotencyKey, String companyId, String issueId, BigDecimal kg);

    /** Closes a company's access when its batch has finished. Repeatable. */
    WarehouseApi.Access systemCloseAccess(String companyId, String accessId);
}
