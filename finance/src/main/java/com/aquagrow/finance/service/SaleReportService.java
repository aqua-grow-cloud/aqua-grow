package com.aquagrow.finance.service;

import com.aquagrow.finance.contract.HarvestSale;
import com.aquagrow.finance.dto.SaleFilter;
import com.aquagrow.finance.dto.SalePage;
import com.aquagrow.finance.dto.SaleResponse;
import com.aquagrow.finance.dto.SaleTotals;
import com.aquagrow.finance.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * What the farm's harvests have sold for. A company has hundreds of harvests, not millions, so they are filtered,
 * sorted and added here. Not transactional: the farm is asked first.
 */
@Service
@RequiredArgsConstructor
public class SaleReportService {

    private static final int MAX_PAGE_SIZE = 200;

    private static final Comparator<HarvestSale> NEWEST_FIRST = Comparator
            .comparing(HarvestSale::date, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(HarvestSale::id);

    private final FarmSales farmSales;
    private final Clock clock;

    /** Every sale of the period up to today. One without a date belongs to no period. */
    public List<SaleResponse> entries(LocalDate from, LocalDate to) {
        LocalDate today = LocalDate.now(clock);
        return matching(new SaleFilter(from, to, null, null)).stream()
                .filter(sale -> sale.date() == null || !sale.date().isAfter(today))
                .map(SaleResponse::of)
                .toList();
    }

    public SalePage list(SaleFilter filter, int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BusinessException("A page has 1 to " + MAX_PAGE_SIZE + " sales");
        }
        List<HarvestSale> found = matching(filter);
        BigDecimal sold = found.stream().map(HarvestSale::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        List<SaleResponse> items = found.stream().skip((long) page * size).limit(size).map(SaleResponse::of).toList();
        return new SalePage(items, found.size(), page, size, new SaleTotals(sold));
    }

    private List<HarvestSale> matching(SaleFilter filter) {
        String buyer = filter.buyer() == null || filter.buyer().isBlank() ? null
                : filter.buyer().toLowerCase(Locale.ROOT);
        return farmSales.all().stream()
                .filter(sale -> filter.from() == null
                        || sale.date() != null && !sale.date().isBefore(filter.from()))
                .filter(sale -> filter.to() == null || sale.date() != null && !sale.date().isAfter(filter.to()))
                .filter(sale -> filter.batchId() == null || filter.batchId().equals(sale.batchId()))
                .filter(sale -> buyer == null
                        || sale.buyer() != null && sale.buyer().toLowerCase(Locale.ROOT).contains(buyer))
                .sorted(NEWEST_FIRST)
                .toList();
    }
}
