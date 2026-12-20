package com.aquagrow.warehouse.service;

import com.aquagrow.warehouse.exception.BusinessException;
import com.aquagrow.warehouse.model.CompanyPrice;
import com.aquagrow.warehouse.model.MovementType;
import com.aquagrow.warehouse.model.StockItem;
import com.aquagrow.warehouse.model.StockMovement;
import com.aquagrow.warehouse.repository.CompanyPriceRepository;
import com.aquagrow.warehouse.repository.CompanyRepository;
import com.aquagrow.warehouse.repository.ReservationRepository;
import com.aquagrow.warehouse.repository.StockItemRepository;
import com.aquagrow.warehouse.repository.StockMovementRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The operator's stock, its history and its prices.
 *
 * These are operator records, so every method is called inside {@code OperatorScope}, by the operator's endpoints
 * or on behalf of a company that is drawing feed.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class StockService {

    private static final int MAX_PAGE_SIZE = 500;

    private final StockItemRepository items;
    private final StockMovementRepository movements;
    private final CompanyPriceRepository prices;
    private final CompanyRepository companies;
    private final ReservationRepository reservations;
    private final EntityManager entityManager;

    @Value("${warehouse.operator-tenant-id}")
    private String operatorTenantId;

    /**
     * The stock of a feed type, locked until the caller's transaction ends.
     *
     * A caller that locks several takes them in {@code feedKey} order, so that two cannot deadlock.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public StockItem lockByFeedType(String feedType) {
        return lock(feedKey(feedType)).orElseThrow(() -> unknownFeedType(feedType));
    }

    /** As {@link #lockByFeedType}, for the item an issue or reservation names. */
    @Transactional(propagation = Propagation.MANDATORY)
    public StockItem lockById(String itemId) {
        StockItem item = requireItem(itemId);
        entityManager.refresh(item, LockModeType.PESSIMISTIC_WRITE);
        return item;
    }

    /** The stock of a feed type, not locked. */
    @Transactional(readOnly = true)
    public StockItem requireByFeedType(String feedType) {
        return items.findByFeedKey(feedKey(feedType)).orElseThrow(() -> unknownFeedType(feedType));
    }

    public StockItem receive(String feedType, BigDecimal kg, String orderId) {
        requireDecimal(kg, 14, 3, "The weight received");
        if (kg.signum() <= 0) {
            throw new BusinessException("The weight received must be more than zero");
        }
        String key = feedKey(feedType);
        // Two first deliveries of a new feed type at once: the unique key refuses the second, as a conflict
        StockItem item = lock(key).orElseGet(() -> items.save(StockItem.builder()
                .tenantId(operatorTenantId)
                .feedType(feedType.trim())
                .feedKey(key)
                .build()));
        move(item, kg, MovementType.RECEIPT, orderId);
        return item;
    }

    /** A correction by hand, up or down. Down only as far as what is reserved for companies. */
    public StockItem adjust(String feedType, BigDecimal deltaKg, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("An adjustment needs a reason");
        }
        if (reason.trim().length() > 500) {
            throw new BusinessException("The reason is too long");
        }
        requireDecimal(deltaKg, 14, 3, "The adjustment");
        if (deltaKg.signum() == 0) {
            throw new BusinessException("The adjustment must not be zero");
        }
        StockItem item = lockByFeedType(feedType);
        // Reservations change only under the item's lock, which is held now
        BigDecimal reserved = reservations.totalReserved(item.getId());
        if (deltaKg.signum() < 0 && item.getOnHandKg().add(deltaKg).compareTo(reserved) < 0) {
            throw new BusinessException("This would leave less " + item.getFeedType() + " than the "
                    + reserved.stripTrailingZeros().toPlainString() + " kg reserved for companies; "
                    + "lower the reservations first");
        }
        move(item, deltaKg, MovementType.ADJUSTMENT, reason.trim());
        return item;
    }

    /**
     * Changes the stock on hand and records it. Nothing else writes {@code onHandKg}.
     *
     * The item is one this transaction got from {@link #lockByFeedType}.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void move(StockItem item, BigDecimal deltaKg, MovementType type, String reference) {
        requireDecimal(deltaKg, 14, 3, "The weight");
        if (item.getOnHandKg().add(deltaKg).signum() < 0) {
            // Without the figure: a company may see this, and must not learn the total stock
            throw new BusinessException("Not enough " + item.getFeedType() + " in stock");
        }
        item.changeOnHand(deltaKg);
        movements.save(StockMovement.builder()
                .tenantId(operatorTenantId)
                .stockItemId(item.getId())
                .feedType(item.getFeedType())
                .deltaKg(deltaKg)
                .balanceKg(item.getOnHandKg())
                .type(type)
                .reference(reference)
                .createdAt(Instant.now())
                .build());
        log.info("Stock of {}: {} of {} kg, now {} kg ({})",
                item.getFeedType(), type, deltaKg, item.getOnHandKg(), reference);
    }

    /** The price per kg a company pays: its own if it has one, else the selling price, which may not be set. */
    @Transactional(readOnly = true)
    public BigDecimal priceFor(String companyId, String feedType) {
        StockItem item = items.findByFeedKey(feedKey(feedType))
                .orElseThrow(() -> unknownFeedType(feedType));
        return prices.findByCompanyIdAndStockItemId(companyId, item.getId())
                .map(CompanyPrice::getPricePerKg)
                .orElse(item.getSellingPrice());
    }

    @Transactional(readOnly = true)
    public List<StockItem> findAll() {
        return items.findAll(Sort.by("feedKey"));
    }

    /** Newest first; of one feed type, or of all when none is named. */
    @Transactional(readOnly = true)
    public List<StockMovement> movements(String feedType, int page, int size) {
        Pageable newest = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE),
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")));
        if (feedType == null || feedType.isBlank()) {
            return movements.findAllBy(newest);
        }
        return items.findByFeedKey(feedKey(feedType))
                .map(item -> movements.findByStockItemId(item.getId(), newest))
                .orElseGet(List::of);
    }

    /** Sets both; {@code null} clears one. */
    public StockItem updateSettings(String itemId, BigDecimal sellingPrice, BigDecimal threshold) {
        if (sellingPrice != null) {
            requirePrice(sellingPrice);
        }
        if (threshold != null) {
            requireDecimal(threshold, 14, 3, "The threshold");
            if (threshold.signum() < 0) {
                throw new BusinessException("The threshold must not be negative");
            }
        }
        StockItem item = requireItem(itemId);
        item.setSellingPrice(sellingPrice);
        item.setThreshold(threshold);
        return items.saveAndFlush(item);
    }

    @Transactional(readOnly = true)
    public List<CompanyPrice> companyPrices(String itemId) {
        return prices.findByStockItemIdOrderByCompanyId(requireItem(itemId).getId());
    }

    public CompanyPrice setCompanyPrice(String companyId, String itemId, BigDecimal pricePerKg) {
        requirePrice(pricePerKg);
        if (companies.findById(companyId).filter(c -> c.getStatus().isEnrolled()).isEmpty()) {
            throw new BusinessException("This company is not enrolled");
        }
        StockItem item = requireItem(itemId);
        CompanyPrice price = prices.findByCompanyIdAndStockItemId(companyId, item.getId())
                .orElseGet(() -> CompanyPrice.builder()
                        .tenantId(operatorTenantId)
                        .companyId(companyId)
                        .stockItemId(item.getId())
                        .build());
        price.setPricePerKg(pricePerKg);
        return prices.saveAndFlush(price);
    }

    /** Puts the company back on the selling price. */
    public void removeCompanyPrice(String companyId, String itemId) {
        prices.findByCompanyIdAndStockItemId(companyId, itemId).ifPresent(prices::delete);
    }

    /**
     * Reloads under the lock. A locking query alone fails on a row this transaction had already read, if another
     * has changed it since. The lookup first writes any change still pending here, so the reload loses nothing.
     */
    private Optional<StockItem> lock(String feedKey) {
        Optional<StockItem> item = items.findByFeedKey(feedKey);
        item.ifPresent(found -> entityManager.refresh(found, LockModeType.PESSIMISTIC_WRITE));
        return item;
    }

    private StockItem requireItem(String itemId) {
        return items.findById(itemId).orElseThrow(() -> new BusinessException("There is no such stock item"));
    }

    private static String feedKey(String feedType) {
        if (feedType == null || feedType.isBlank() || feedType.trim().length() > 255) {
            throw new BusinessException("A feed type of up to 255 characters is needed");
        }
        return feedType.trim().toLowerCase(Locale.ROOT);
    }

    private static BusinessException unknownFeedType(String feedType) {
        return new BusinessException("There is no stock of " + feedType.trim());
    }

    private static void requirePrice(BigDecimal price) {
        requireDecimal(price, 12, 2, "The price");
        if (price.signum() < 0) {
            throw new BusinessException("The price must not be negative");
        }
    }

    /** Refuses what the column would round or cannot hold. */
    static void requireDecimal(BigDecimal value, int precision, int scale, String what) {
        if (value == null) {
            throw new BusinessException(what + " is needed");
        }
        if (value.stripTrailingZeros().scale() > scale) {
            throw new BusinessException(what + " can have at most " + scale + " decimal places");
        }
        if (value.abs().compareTo(BigDecimal.ONE.movePointRight(precision - scale)) >= 0) {
            throw new BusinessException(what + " is too large");
        }
    }
}
