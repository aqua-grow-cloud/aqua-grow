package com.aquagrow.finance.service;

import com.aquagrow.finance.contract.HarvestPayments;
import com.aquagrow.finance.repository.SalePaymentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Answers the farm, on its threads: no caller is bound, so the query names the company. */
@Service
@RequiredArgsConstructor
public class StandingHarvestPayments implements HarvestPayments {

    private final SalePaymentRepository payments;

    @Override
    public boolean exist(String tenantId, String harvestId) {
        return payments.existsByTenantIdAndHarvestIdAndReversalOfIsNullAndReversedByIdIsNull(tenantId, harvestId);
    }
}
