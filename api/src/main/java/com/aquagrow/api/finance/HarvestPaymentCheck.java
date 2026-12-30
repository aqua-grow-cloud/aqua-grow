package com.aquagrow.api.finance;

import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.api.security.TenantContext;
import com.aquagrow.finance.contract.HarvestPayments;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Asks finance whether a harvest of the caller's company has payments. As {@link HarvestPayments} asks: call it before
 * running a query of your own and never inside a transaction.
 */
@Component
@Slf4j
public class HarvestPaymentCheck {

    private final ObjectProvider<HarvestPayments> finance;

    /** @param finance the one in this process, handed over by {@code ModuleLauncher}, if it runs here */
    public HarvestPaymentCheck(ObjectProvider<HarvestPayments> finance) {
        this.finance = finance;
    }

    /** @throws BusinessException if the harvest has payments, or finance cannot say */
    public void requireNone(String harvestId) {
        HarvestPayments payments = finance.getIfAvailable();
        if (payments == null) {
            return;
        }
        boolean paid;
        try {
            paid = payments.exist(TenantContext.getTenantId(), harvestId);
        } catch (RuntimeException e) {
            log.error("Finance cannot be asked about the payments of harvest {}", harvestId, e);
            throw new BusinessException("Finance cannot be asked about payments right now. Try again in a minute.", e);
        }
        if (paid) {
            throw new BusinessException("This harvest has payments in finance. Reverse them there first.");
        }
    }
}
