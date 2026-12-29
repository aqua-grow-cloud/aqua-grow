package com.aquagrow.warehouse.contract;

import java.math.BigDecimal;
import java.util.List;

/**
 * The feed warehouse for a caller in the same process, one method per call of its REST API. The {@code system...}
 * methods have no user and name the company that owns the records.
 */
public interface FeedWarehouse {

    String me(WarehouseCompany company);

    String requestEnrolment(WarehouseCompany company, String name);

    List<WarehouseApi.Availability> availability(WarehouseCompany company);

    WarehouseApi.Access requestAccess(WarehouseCompany company, String key, String jsonBody);

    WarehouseApi.AccessChange changeAccess(WarehouseCompany company, String key, String accessId,
                                           WarehouseApi.AccessChangeRequest request);

    List<WarehouseApi.Access> myAccesses(WarehouseCompany company);

    String collectToken(WarehouseCompany company, String accessId);

    WarehouseApi.DrawResult draw(WarehouseCompany company, String key, String feedToken, String jsonBody);

    WarehouseApi.ReturnResult returnFeed(WarehouseCompany company, String key, String issueId, BigDecimal kg);

    WarehouseApi.DrawResult systemCancelDraw(String companyId, String key);

    WarehouseApi.ReturnResult systemReturn(String key, String companyId, String issueId, BigDecimal kg);

    WarehouseApi.Access systemCloseAccess(String companyId, String accessId);
}
