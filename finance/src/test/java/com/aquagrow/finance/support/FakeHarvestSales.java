package com.aquagrow.finance.support;

import com.aquagrow.finance.contract.HarvestSale;
import com.aquagrow.finance.contract.HarvestSales;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The farm's harvests, held in memory. */
public class FakeHarvestSales implements HarvestSales {

    private final Map<String, List<HarvestSale>> harvests = new HashMap<>();

    private RuntimeException failure;

    /** A harvest of 100 kg of batch b1 in pond p1. A null date is given as null. */
    public static HarvestSale sale(String id, String date, String buyer, String amount) {
        return new HarvestSale(id, date == null ? null : LocalDate.parse(date), buyer, "b1", "p1", 100.0,
                new BigDecimal(amount));
    }

    public void add(String tenantId, HarvestSale... sales) {
        harvests.computeIfAbsent(tenantId, id -> new ArrayList<>()).addAll(List.of(sales));
    }

    public void remove(String tenantId, String harvestId) {
        harvests.get(tenantId).removeIf(sale -> sale.id().equals(harvestId));
    }

    /** Makes every later call throw this. */
    public void fail(RuntimeException with) {
        failure = with;
    }

    @Override
    public List<HarvestSale> of(String tenantId) {
        if (failure != null) {
            throw failure;
        }
        return List.copyOf(harvests.getOrDefault(tenantId, List.of()));
    }

    @Override
    public Optional<HarvestSale> find(String tenantId, String harvestId) {
        return of(tenantId).stream().filter(sale -> sale.id().equals(harvestId)).findFirst();
    }
}
