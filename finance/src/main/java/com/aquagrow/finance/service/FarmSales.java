package com.aquagrow.finance.service;

import com.aquagrow.finance.contract.HarvestSale;
import com.aquagrow.finance.contract.HarvestSales;
import com.aquagrow.finance.contract.HarvestSalesReceiver;
import com.aquagrow.finance.exception.FarmUnavailableException;
import com.aquagrow.finance.exception.NotFoundException;
import com.aquagrow.finance.security.CallerContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The farm's harvests of the caller's company. As {@link HarvestSales} asks: call it before running a query of your own
 * and never inside a transaction.
 */
@Component
@Slf4j
public class FarmSales implements HarvestSalesReceiver {

    /** Null until the farm has started: finance starts first. */
    private final AtomicReference<HarvestSales> farm = new AtomicReference<>();

    @Override
    public void connect(HarvestSales sales) {
        farm.set(sales);
    }

    public List<HarvestSale> all() {
        String tenantId = CallerContext.require().tenantId();
        return ask(sales -> sales.of(tenantId));
    }

    public HarvestSale require(String harvestId) {
        String tenantId = CallerContext.require().tenantId();
        Optional<HarvestSale> found = ask(sales -> sales.find(tenantId, harvestId));
        return found.orElseThrow(NotFoundException::new);
    }

    /** These harvests, in the order and as often as asked for. */
    public List<HarvestSale> require(List<String> harvestIds) {
        Map<String, HarvestSale> byId = all().stream()
                .collect(Collectors.toMap(HarvestSale::id, Function.identity()));
        return harvestIds.stream()
                .map(id -> Optional.ofNullable(byId.get(id)).orElseThrow(NotFoundException::new))
                .toList();
    }

    private <T> T ask(Function<HarvestSales, T> question) {
        HarvestSales sales = farm.get();
        if (sales == null) {
            throw new FarmUnavailableException();
        }
        try {
            return question.apply(sales);
        } catch (RuntimeException e) {
            log.error("The farm's harvests cannot be read", e);
            throw new FarmUnavailableException(e);
        }
    }
}
