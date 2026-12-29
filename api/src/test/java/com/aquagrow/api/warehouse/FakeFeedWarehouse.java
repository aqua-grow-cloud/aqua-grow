package com.aquagrow.api.warehouse;

import com.aquagrow.warehouse.contract.FeedWarehouse;
import com.aquagrow.warehouse.contract.WarehouseApi;
import com.aquagrow.warehouse.contract.WarehouseCompany;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/** Notes every call, then answers with {@link #answer}, on the thread it is called on. */
public class FakeFeedWarehouse implements FeedWarehouse {

    public record Call(String method, List<Object> values) {

        static Call of(String method, Object... values) {
            return new Call(method, Arrays.asList(values));
        }
    }

    final List<Call> calls = new CopyOnWriteArrayList<>();

    /** Set before the first call, or between calls that have ended. */
    volatile Function<Call, Object> answer = call -> null;

    @SuppressWarnings("unchecked")
    private <T> T answer(String method, Object... values) {
        Call call = Call.of(method, values);
        calls.add(call);
        return (T) answer.apply(call);
    }

    @Override
    public String me(WarehouseCompany company) {
        return answer("me", company);
    }

    @Override
    public String requestEnrolment(WarehouseCompany company, String name) {
        return answer("requestEnrolment", company, name);
    }

    @Override
    public List<WarehouseApi.Availability> availability(WarehouseCompany company) {
        return answer("availability", company);
    }

    @Override
    public WarehouseApi.Access requestAccess(WarehouseCompany company, String key, String jsonBody) {
        return answer("requestAccess", company, key, jsonBody);
    }

    @Override
    public WarehouseApi.AccessChange changeAccess(WarehouseCompany company, String key, String accessId,
                                                  WarehouseApi.AccessChangeRequest request) {
        return answer("changeAccess", company, key, accessId, request);
    }

    @Override
    public List<WarehouseApi.Access> myAccesses(WarehouseCompany company) {
        return answer("myAccesses", company);
    }

    @Override
    public String collectToken(WarehouseCompany company, String accessId) {
        return answer("collectToken", company, accessId);
    }

    @Override
    public WarehouseApi.DrawResult draw(WarehouseCompany company, String key, String feedToken, String jsonBody) {
        return answer("draw", company, key, feedToken, jsonBody);
    }

    @Override
    public WarehouseApi.ReturnResult returnFeed(WarehouseCompany company, String key, String issueId,
                                                BigDecimal kg) {
        return answer("returnFeed", company, key, issueId, kg);
    }

    @Override
    public WarehouseApi.DrawResult systemCancelDraw(String companyId, String key) {
        return answer("systemCancelDraw", companyId, key);
    }

    @Override
    public WarehouseApi.ReturnResult systemReturn(String key, String companyId, String issueId, BigDecimal kg) {
        return answer("systemReturn", key, companyId, issueId, kg);
    }

    @Override
    public WarehouseApi.Access systemCloseAccess(String companyId, String accessId) {
        return answer("systemCloseAccess", companyId, accessId);
    }
}
