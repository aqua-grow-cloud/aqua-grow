package com.aquagrow.api.finance;

import com.aquagrow.api.controller.HarvestLogController;
import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.api.security.TenantContext;
import com.aquagrow.api.service.HarvestService;
import com.aquagrow.finance.contract.HarvestPayments;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class HarvestPaymentCheckTest {

    private final HarvestPayments payments = mock(HarvestPayments.class);
    private final HarvestPaymentCheck check = checkWith(Map.of("harvestPayments", payments));
    private final HarvestService harvestService = mock(HarvestService.class);

    @BeforeEach
    void signIn() {
        TenantContext.setTenantId("t1");
    }

    @AfterEach
    void signOut() {
        TenantContext.clear();
    }

    private static HarvestPaymentCheck checkWith(Map<String, Object> beans) {
        return new HarvestPaymentCheck(new StaticListableBeanFactory(beans).getBeanProvider(HarvestPayments.class));
    }

    @Test
    void aHarvestWithPaymentsIsKept() {
        when(payments.exist("t1", "h1")).thenReturn(true);

        assertThatThrownBy(() -> new HarvestLogController(harvestService, check).deleteHarvestLog("h1"))
                .isInstanceOf(BusinessException.class)
                .hasMessage("This harvest has payments in finance. Reverse them there first.");
        verifyNoInteractions(harvestService);
    }

    @Test
    void aHarvestWithoutPaymentsIsDeletedAfterFinanceIsAsked() {
        new HarvestLogController(harvestService, check).deleteHarvestLog("h1");

        var order = inOrder(payments, harvestService);
        order.verify(payments).exist("t1", "h1");
        order.verify(harvestService).deleteHarvestLog("h1");
    }

    @Test
    void withoutFinanceInTheProcessNothingIsAsked() {
        assertThatCode(() -> checkWith(Map.of()).requireNone("h1")).doesNotThrowAnyException();
    }

    @Test
    void theHarvestStaysWhileFinanceCannotBeAsked() {
        RuntimeException failure = new IllegalStateException("no connection");
        when(payments.exist("t1", "h1")).thenThrow(failure);

        assertThatThrownBy(() -> new HarvestLogController(harvestService, check).deleteHarvestLog("h1"))
                .isInstanceOf(BusinessException.class)
                .hasMessage("Finance cannot be asked about payments right now. Try again in a minute.")
                .hasCause(failure);
        verifyNoInteractions(harvestService);
    }
}
