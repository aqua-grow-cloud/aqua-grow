package com.aquagrow.finance.service;

import com.aquagrow.finance.contract.HarvestSale;
import com.aquagrow.finance.dto.PaidSale;
import com.aquagrow.finance.dto.SaleDetail;
import com.aquagrow.finance.dto.SaleFilter;
import com.aquagrow.finance.dto.SalePage;
import com.aquagrow.finance.dto.SalePaymentHistory;
import com.aquagrow.finance.dto.SalePaymentResponse;
import com.aquagrow.finance.dto.SaleResponse;
import com.aquagrow.finance.dto.SaleSummary;
import com.aquagrow.finance.dto.SaleTodo;
import com.aquagrow.finance.dto.SaleTotals;
import com.aquagrow.finance.exception.BusinessException;
import com.aquagrow.finance.model.SalePayment;
import com.aquagrow.finance.repository.SalePaymentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * What the farm's harvests have sold for and what buyers have paid. A company has hundreds of harvests, not millions,
 * so they are filtered, sorted and added here. Not transactional: the farm is asked first, before any query here.
 */
@Service
@RequiredArgsConstructor
public class SaleReportService {

    private static final int MAX_PAGE_SIZE = 200;

    private static final LocalDate EARLIEST = LocalDate.of(1, 1, 1);

    private static final LocalDate LATEST = LocalDate.of(9999, 12, 31);

    private static final Comparator<HarvestSale> NEWEST_FIRST = Comparator
            .comparing(HarvestSale::date, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(HarvestSale::id);

    private static final Comparator<SalePayment> OLDEST_PAYMENT_FIRST = Comparator
            .comparing(SalePayment::getDate)
            .thenComparing(SalePayment::getCreatedAt)
            .thenComparing(SalePayment::getId);

    private final FarmSales farmSales;
    private final SalePaymentRepository payments;

    /** Every sale of the period, later dates too: a harvest counts on its own date. */
    public List<SaleResponse> entries(LocalDate from, LocalDate to) {
        return matching(farmSales.all(), new SaleFilter(from, to, null, null, null, false));
    }

    public SalePage list(SaleFilter filter, int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BusinessException("A page has 1 to " + MAX_PAGE_SIZE + " sales");
        }
        List<SaleResponse> found = matching(farmSales.all(), filter);
        SaleTotals totals = new SaleTotals(sum(found, SaleResponse::amount), sum(found, SaleResponse::paid),
                owed(found));
        List<SaleResponse> items = found.stream().skip((long) page * size).limit(size).toList();
        return new SalePage(items, found.size(), page, size, totals);
    }

    public SaleSummary summary(LocalDate from, LocalDate to) {
        List<SaleResponse> all = matching(farmSales.all(), new SaleFilter(null, null, null, null, null, false));
        List<SaleResponse> period = all.stream().filter(sale -> within(sale.date(), from, to)).toList();
        BigDecimal received = payments.receivedBetween(from == null ? EARLIEST : from, to == null ? LATEST : to);
        return new SaleSummary(sum(period, SaleResponse::amount), Money.ZERO.add(received), owed(all));
    }

    public SaleTodo todo() {
        List<HarvestSale> harvests = farmSales.all();
        List<SaleResponse> open = matching(harvests, new SaleFilter(null, null, null, null, null, true));
        Set<String> ids = harvests.stream().map(HarvestSale::id).collect(Collectors.toSet());
        List<SalePaymentResponse> withoutHarvest = payments.findByReversalOfIsNullAndReversedByIdIsNull().stream()
                .filter(payment -> !ids.contains(payment.getHarvestId()))
                .sorted(OLDEST_PAYMENT_FIRST)
                .map(SalePaymentResponse::of)
                .toList();
        return new SaleTodo(open.size(), owed(open), withoutHarvest);
    }

    /** The harvest must have been read from the farm already. */
    public SaleDetail detail(HarvestSale sale) {
        List<SalePaymentResponse> history = history(sale.id()).payments();
        BigDecimal paid = history.stream().map(SalePaymentResponse::amount).reduce(Money.ZERO, BigDecimal::add);
        return new SaleDetail(SaleResponse.of(sale, paid), history);
    }

    public SalePaymentHistory history(String harvestId) {
        return new SalePaymentHistory(payments.historyFor(harvestId).stream().map(SalePaymentResponse::of).toList());
    }

    /** The sales the filter keeps, newest first. Payments of harvests that are not given are passed over. */
    private List<SaleResponse> matching(List<HarvestSale> harvests, SaleFilter filter) {
        String buyer = filter.buyer() == null || filter.buyer().isBlank() ? null
                : filter.buyer().toLowerCase(Locale.ROOT);
        Map<String, BigDecimal> paid = payments.paidPerHarvest().stream()
                .collect(Collectors.toMap(PaidSale::harvestId, PaidSale::paid));
        return harvests.stream()
                .filter(sale -> within(sale.date(), filter.from(), filter.to()))
                .filter(sale -> filter.batchId() == null || filter.batchId().equals(sale.batchId()))
                .filter(sale -> buyer == null
                        || sale.buyer() != null && sale.buyer().toLowerCase(Locale.ROOT).contains(buyer))
                .sorted(NEWEST_FIRST)
                .map(sale -> SaleResponse.of(sale, paid.getOrDefault(sale.id(), Money.ZERO)))
                .filter(sale -> filter.status() == null || filter.status() == sale.status())
                .filter(sale -> !filter.open() || sale.status().isOpen())
                .toList();
    }

    /** Without a period every date is within it, and no date too. */
    private static boolean within(LocalDate date, LocalDate from, LocalDate to) {
        return (from == null || date != null && !date.isBefore(from))
                && (to == null || date != null && !date.isAfter(to));
    }

    /** With two decimals, also of nothing. */
    private static BigDecimal sum(List<SaleResponse> sales, Function<SaleResponse, BigDecimal> amount) {
        return sales.stream().map(amount).reduce(Money.ZERO, BigDecimal::add);
    }

    /** What is still due: an overpaid sale lowers nobody else's debt. */
    private static BigDecimal owed(List<SaleResponse> sales) {
        return sum(sales, sale -> sale.due().max(Money.ZERO));
    }
}
