package com.aquagrow.api.finance;

import com.aquagrow.api.model.HarvestLog;
import com.aquagrow.api.repository.HarvestLogRepository;
import com.aquagrow.api.security.TenantContext;
import com.aquagrow.finance.contract.HarvestSale;
import com.aquagrow.finance.contract.HarvestSales;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/** Gives finance the harvests of the company it names. Finance's threads carry no company of the farm's. */
@Component
@RequiredArgsConstructor
public class FarmHarvestSales implements HarvestSales {

    private final HarvestLogRepository repository;

    @Override
    public List<HarvestSale> of(String tenantId) {
        return as(tenantId, () -> repository.findByTenantId(tenantId).stream().map(FarmHarvestSales::sale).toList());
    }

    @Override
    public Optional<HarvestSale> find(String tenantId, String harvestId) {
        return as(tenantId, () -> repository.findByIdAndTenantId(harvestId, tenantId).map(FarmHarvestSales::sale));
    }

    /** Binds the company while the work runs, so that the farm's own checks apply, and then puts back what was there. */
    private static <T> T as(String tenantId, Supplier<T> work) {
        String tenantBefore = TenantContext.getTenantId();
        String parentBefore = TenantContext.getParentTenantId();
        TenantContext.setTenantId(tenantId);
        TenantContext.setParentTenantId(null);
        try {
            return work.get();
        } finally {
            TenantContext.setTenantId(tenantBefore);
            TenantContext.setParentTenantId(parentBefore);
        }
    }

    private static HarvestSale sale(HarvestLog log) {
        double revenue = log.getRevenue() == null ? 0 : log.getRevenue();
        return new HarvestSale(log.getId(), log.getDate(), log.getBuyer(), log.getBatchId(), log.getPondId(),
                log.getBiomassWeight(), BigDecimal.valueOf(revenue).setScale(2, RoundingMode.HALF_UP));
    }
}
