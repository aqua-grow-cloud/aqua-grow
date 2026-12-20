package com.aquagrow.warehouse.service;

import com.aquagrow.warehouse.dto.AvailabilityResponse;
import com.aquagrow.warehouse.dto.ReservationResponse;
import com.aquagrow.warehouse.exception.BusinessException;
import com.aquagrow.warehouse.model.Company;
import com.aquagrow.warehouse.model.Reservation;
import com.aquagrow.warehouse.model.StockItem;
import com.aquagrow.warehouse.repository.CompanyRepository;
import com.aquagrow.warehouse.repository.ReservationRepository;
import com.aquagrow.warehouse.repository.StockItemRepository;
import com.aquagrow.warehouse.security.Caller;
import com.aquagrow.warehouse.security.CallerContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Stock held for a company. Available to a company = its reservation + on hand − all reservations, so a draw takes
 * its reservation first and then unreserved stock.
 *
 * Every change happens under the stock item's row lock, which receipts, adjustments and draws take too, so that all
 * reservations of an item together never exceed its stock. Reservations of every company are read, so every method
 * is called inside {@code OperatorScope}.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class ReservationService {

    private final ReservationRepository reservations;
    private final StockItemRepository items;
    private final CompanyRepository companies;
    private final StockService stock;

    /** Sets what is held for a company; zero releases it. It cannot take what other companies hold. */
    public Reservation setReservation(String companyId, String feedType, BigDecimal kg) {
        requireOperator();
        StockService.requireDecimal(kg, 14, 3, "The reserved weight");
        if (kg.signum() < 0) {
            throw new BusinessException("The reserved weight must not be negative");
        }
        if (companyId == null || companies.findById(companyId).filter(c -> c.getStatus().isEnrolled()).isEmpty()) {
            throw new BusinessException("This company is not enrolled");
        }
        StockItem item = stock.lockByFeedType(feedType);
        BigDecimal free = item.getOnHandKg().subtract(reservations.reservedForOthers(companyId, item.getId()));
        if (kg.compareTo(free) > 0) {
            throw new BusinessException("Only " + plain(free.max(BigDecimal.ZERO)) + " kg of " + item.getFeedType()
                    + " is not held for other companies");
        }
        Reservation reservation = reservation(companyId, item);
        log.info("Reservation of {} for company {}: {} kg, was {} kg", item.getFeedType(), companyId, kg,
                reservation.getReservedKg());
        reservation.setReservedKg(kg);
        return reservations.saveAndFlush(reservation);
    }

    /** What a company may draw of an item. */
    @Transactional(readOnly = true)
    public BigDecimal available(String companyId, StockItem item) {
        return reservations.reservedFor(companyId, item.getId())
                .add(item.getOnHandKg())
                .subtract(reservations.totalReserved(item.getId()));
    }

    /** What a company may draw of each feed type the warehouse stocks. */
    @Transactional(readOnly = true)
    public List<AvailabilityResponse> availabilityFor(String companyId) {
        return items.findAll(Sort.by("feedKey")).stream()
                .map(item -> new AvailabilityResponse(item.getFeedType(), available(companyId, item)))
                .toList();
    }

    /** Every company's reservations, by company name and feed type. */
    @Transactional(readOnly = true)
    public List<ReservationResponse> findAll() {
        requireOperator();
        Map<String, String> names = companies.findAll().stream()
                .collect(Collectors.toMap(Company::getTenantId, Company::getName));
        Map<String, StockItem> byId = items.findAll().stream()
                .collect(Collectors.toMap(StockItem::getId, Function.identity()));
        return reservations.findAll().stream()
                .map(r -> new ReservationResponse(r.getTenantId(), names.get(r.getTenantId()), r.getStockItemId(),
                        byId.get(r.getStockItemId()).getFeedType(), r.getReservedKg()))
                .sorted(Comparator.comparing((ReservationResponse r) -> String.valueOf(r.companyName()))
                        .thenComparing(ReservationResponse::feedType))
                .toList();
    }

    /** The company's reservation of an item, which the caller has locked. */
    @Transactional(propagation = Propagation.MANDATORY)
    public BigDecimal reservedFor(String companyId, StockItem item) {
        return reservations.reservedFor(companyId, item.getId());
    }

    /** Stock no company holds, of an item the caller has locked. */
    @Transactional(propagation = Propagation.MANDATORY)
    public BigDecimal unreserved(StockItem item) {
        return item.getOnHandKg().subtract(reservations.totalReserved(item.getId()));
    }

    /** Takes from or gives back to a company's reservation, of an item the caller has locked. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void change(String companyId, StockItem item, BigDecimal deltaKg) {
        if (deltaKg.signum() == 0) {
            return;
        }
        Reservation reservation = reservation(companyId, item);
        BigDecimal kg = reservation.getReservedKg().add(deltaKg);
        if (kg.signum() < 0) {
            throw new IllegalStateException("The reservation of " + item.getFeedType() + " for " + companyId
                    + " would go below zero");
        }
        reservation.setReservedKg(kg);
        reservations.saveAndFlush(reservation);
    }

    private Reservation reservation(String companyId, StockItem item) {
        return reservations.findByTenantIdAndStockItemId(companyId, item.getId())
                .orElseGet(() -> Reservation.builder().tenantId(companyId).stockItemId(item.getId()).build());
    }

    private static void requireOperator() {
        Caller caller = CallerContext.get();
        if (caller == null || !caller.operator()) {
            throw new AccessDeniedException("Only the warehouse operator may do this");
        }
    }

    private static String plain(BigDecimal kg) {
        return kg.stripTrailingZeros().toPlainString();
    }
}
