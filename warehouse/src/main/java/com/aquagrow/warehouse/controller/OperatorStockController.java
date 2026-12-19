package com.aquagrow.warehouse.controller;

import com.aquagrow.warehouse.dto.CompanyPriceRequest;
import com.aquagrow.warehouse.dto.CompanyPriceResponse;
import com.aquagrow.warehouse.dto.StockAdjustmentRequest;
import com.aquagrow.warehouse.dto.StockItemResponse;
import com.aquagrow.warehouse.dto.StockMovementResponse;
import com.aquagrow.warehouse.dto.StockSettingsRequest;
import com.aquagrow.warehouse.idempotency.IdempotencyService;
import com.aquagrow.warehouse.idempotency.IdempotentRequest;
import com.aquagrow.warehouse.security.OperatorScope;
import com.aquagrow.warehouse.service.StockService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/operator/stock")
@RequiredArgsConstructor
public class OperatorStockController {

    private final StockService stockService;

    private final IdempotencyService idempotency;

    /** Requests of the operator are its own records, so its keys are kept under the operator's tenant. */
    @Value("${warehouse.operator-tenant-id}")
    private String operatorTenantId;

    @GetMapping
    public List<StockItemResponse> list() {
        return OperatorScope.call(() -> stockService.findAll().stream().map(StockItemResponse::of).toList());
    }

    @GetMapping("/movements")
    public List<StockMovementResponse> movements(@RequestParam(required = false) String feedType,
                                                 @RequestParam(defaultValue = "0") int page,
                                                 @RequestParam(defaultValue = "100") int size) {
        return OperatorScope.call(() -> stockService.movements(feedType, page, size).stream()
                .map(StockMovementResponse::of)
                .toList());
    }

    @PostMapping("/adjustments")
    public StockItemResponse adjust(@RequestHeader("Idempotency-Key") String idempotencyKey,
                                    @Valid @RequestBody StockAdjustmentRequest request) {
        return OperatorScope.call(() -> idempotency.execute(operatorTenantId, idempotencyKey,
                IdempotentRequest.of("stock.adjust", request), StockItemResponse.class,
                () -> StockItemResponse.of(
                        stockService.adjust(request.feedType(), request.deltaKg(), request.reason()))));
    }

    @PutMapping("/{itemId}")
    public StockItemResponse updateSettings(@PathVariable String itemId,
                                            @RequestBody StockSettingsRequest request) {
        return OperatorScope.call(() -> StockItemResponse.of(
                stockService.updateSettings(itemId, request.sellingPrice(), request.threshold())));
    }

    @GetMapping("/{itemId}/company-prices")
    public List<CompanyPriceResponse> companyPrices(@PathVariable String itemId) {
        return OperatorScope.call(
                () -> stockService.companyPrices(itemId).stream().map(CompanyPriceResponse::of).toList());
    }

    @PutMapping("/{itemId}/company-prices/{companyId}")
    public CompanyPriceResponse setCompanyPrice(@PathVariable String itemId, @PathVariable String companyId,
                                                @Valid @RequestBody CompanyPriceRequest request) {
        return OperatorScope.call(() -> CompanyPriceResponse.of(
                stockService.setCompanyPrice(companyId, itemId, request.pricePerKg())));
    }

    @DeleteMapping("/{itemId}/company-prices/{companyId}")
    public void removeCompanyPrice(@PathVariable String itemId, @PathVariable String companyId) {
        OperatorScope.call(() -> {
            stockService.removeCompanyPrice(companyId, itemId);
            return null;
        });
    }
}
