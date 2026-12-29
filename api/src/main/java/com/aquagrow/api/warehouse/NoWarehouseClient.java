package com.aquagrow.api.warehouse;

import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.warehouse.contract.WarehouseApi;

import java.math.BigDecimal;
import java.util.List;

/**
 * The {@link WarehouseClient} when no warehouse is in use. Farm asks {@link WarehouseProperties#isConfigured()} first
 * and does not call it. A call that comes anyway fails, so that nobody takes a made-up answer for the warehouse's.
 */
class NoWarehouseClient implements WarehouseClient {

    @Override
    public String me() {
        throw notInUse();
    }

    @Override
    public String requestEnrolment(String name) {
        throw notInUse();
    }

    @Override
    public List<WarehouseApi.Availability> availability() {
        throw notInUse();
    }

    @Override
    public WarehouseApi.Access requestAccess(String idempotencyKey, String jsonBody) {
        throw notInUse();
    }

    @Override
    public WarehouseApi.AccessChange changeAccess(String idempotencyKey, String accessId,
                                                  WarehouseApi.AccessChangeRequest request) {
        throw notInUse();
    }

    @Override
    public List<WarehouseApi.Access> myAccesses() {
        throw notInUse();
    }

    @Override
    public String collectToken(String accessId) {
        throw notInUse();
    }

    @Override
    public WarehouseApi.DrawResult draw(String idempotencyKey, String feedToken, String jsonBody) {
        throw notInUse();
    }

    @Override
    public WarehouseApi.ReturnResult returnFeed(String idempotencyKey, String issueId, BigDecimal kg) {
        throw notInUse();
    }

    @Override
    public WarehouseApi.DrawResult systemCancelDraw(String companyId, String idempotencyKey) {
        throw notInUse();
    }

    @Override
    public WarehouseApi.ReturnResult systemReturn(String idempotencyKey, String companyId, String issueId,
                                                  BigDecimal kg) {
        throw notInUse();
    }

    @Override
    public WarehouseApi.Access systemCloseAccess(String companyId, String accessId) {
        throw notInUse();
    }

    private static BusinessException notInUse() {
        return new BusinessException("The feed warehouse is not in use");
    }
}
