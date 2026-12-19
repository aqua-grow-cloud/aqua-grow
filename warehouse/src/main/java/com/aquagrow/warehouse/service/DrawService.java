package com.aquagrow.warehouse.service;

import com.aquagrow.warehouse.dto.DrawRequest;
import com.aquagrow.warehouse.dto.DrawRequest.Line;
import com.aquagrow.warehouse.dto.DrawResult;
import com.aquagrow.warehouse.dto.ReturnRequest;
import com.aquagrow.warehouse.dto.ReturnResult;
import com.aquagrow.warehouse.exception.BusinessException;
import com.aquagrow.warehouse.idempotency.BurnResult;
import com.aquagrow.warehouse.idempotency.IdempotencyService;
import com.aquagrow.warehouse.idempotency.IdempotentRequest;
import com.aquagrow.warehouse.model.FeedAccess;
import com.aquagrow.warehouse.model.FeedIssue;
import com.aquagrow.warehouse.model.MovementType;
import com.aquagrow.warehouse.model.StockItem;
import com.aquagrow.warehouse.repository.FeedIssueRepository;
import com.aquagrow.warehouse.repository.StockItemRepository;
import com.aquagrow.warehouse.security.Caller;
import com.aquagrow.warehouse.security.CallerContext;
import com.aquagrow.warehouse.security.OperatorScope;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Feed moves here: companies draw it against a token and give it back, and the api's system login undoes a draw
 * it could not record.
 *
 * Each operation is one transaction that locks the access row first, then the stock items it touches in
 * {@code feedKey} order. An issue changes only under its access's lock and a reservation only under its item's, so
 * two operations can neither take the same feed nor deadlock.
 *
 * A company's own records (its access and issues) are read under its rights; the stock and every company's
 * reservations inside {@link OperatorScope}.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class DrawService {

    /** The operation a draw's Idempotency-Key is used for; a cancel burns keys of this operation only. */
    public static final String DRAW = "draws.create";

    /** The operation of a return, by a company or by the system login: one key works on either path. */
    public static final String RETURN = "draws.return";

    /**
     * What identifies a return for its Idempotency-Key, on the company's path and the system's alike: the issue and
     * the weight, so that 4 and 4.0 kg are one request.
     */
    public static IdempotentRequest returnRequest(String issueId, BigDecimal kg) {
        return IdempotentRequest.of(RETURN, new ReturnRequest(kg == null ? null : kg.stripTrailingZeros()), issueId);
    }

    private static final int MAX_LINES = 500;

    private static final int MAX_REPLACED = 100;

    private final FeedIssueRepository issues;
    private final StockItemRepository items;
    private final AccessService accessService;
    private final CompanyService companies;
    private final StockService stock;
    private final ReservationService reservations;
    private final IdempotencyService idempotency;
    private final EntityManager entityManager;
    private final Clock clock;

    /**
     * Issues feed for every line, or for none: after returning {@code replacesIssueIds} in full, each feeding date
     * stays within the daily maximum, net of returns, and the company has enough available.
     *
     * @return the issues in the order of the lines
     */
    public DrawResult draw(DrawRequest request, String token) {
        String accessId = requireText(request.accessId(), "An access id");
        String feedType = requireText(request.feedType(), "A feed type");
        List<Line> lines = validLines(request.lines());
        List<String> replacedIds = validIds(request.replacesIssueIds());
        companies.requireEnrolled();
        FeedAccess access = accessService.requireUsable(accessId, token);
        if (access.getFeedTypes().stream().noneMatch(approved -> key(approved).equals(key(feedType)))) {
            throw new BusinessException(feedType + " is not approved for this batch");
        }
        LocalDate today = LocalDate.now(clock);
        for (Line line : lines) {
            LocalDate date = line.feedingDate();
            if (date.isBefore(access.getValidFrom()) || date.isAfter(access.getValidTo())) {
                throw new BusinessException("Feed for " + date + " is outside this access, which runs from "
                        + access.getValidFrom() + " to " + access.getValidTo());
            }
            if (date.isAfter(today)) {
                throw new BusinessException("Feed for " + date + " cannot be drawn yet: that date is in the future");
            }
        }
        List<FeedIssue> replaced = new ArrayList<>();
        for (String id : replacedIds) {
            // Read after the access is locked, and under the company's rights: another company's is not found
            FeedIssue issue = issues.findById(id).orElseThrow(DrawService::noSuchIssue);
            if (!issue.getAccessId().equals(access.getId())) {
                throw new BusinessException("Issue " + id + " was not drawn under this access");
            }
            if (issue.getReplacedByDrawId() != null) {
                throw new BusinessException("Issue " + id + " has already been replaced");
            }
            if (issue.remainingKg().signum() <= 0) {
                throw new BusinessException("Issue " + id + " has already been returned in full");
            }
            replaced.add(issue);
        }
        String companyId = access.getTenantId();
        String drawId = UUID.randomUUID().toString();
        return OperatorScope.call(() -> {
            String itemId = stock.requireByFeedType(feedType).getId();
            Map<String, StockItem> locked = lockItems(Stream.concat(Stream.of(itemId),
                    replaced.stream().map(FeedIssue::getStockItemId)));
            for (FeedIssue issue : replaced) {
                BigDecimal kg = issue.remainingKg();
                giveBack(issue, kg, locked.get(issue.getStockItemId()));
                issue.setReplacedByDrawId(drawId);
                issue.setReplacedKg(kg);
            }
            StockItem item = locked.get(itemId);
            BigDecimal price = stock.priceFor(companyId, item.getFeedType());
            if (price == null) {
                throw new BusinessException(item.getFeedType() + " has no price yet, so it cannot be drawn");
            }
            requireWithinDailyMaximum(access, lines);
            requireAvailable(companyId, item, lines.stream().map(Line::kg).reduce(BigDecimal.ZERO, BigDecimal::add));
            List<DrawResult.Issued> issued = new ArrayList<>();
            for (Line line : lines) {
                FeedIssue issue = issue(access, item, line, price, drawId);
                issued.add(new DrawResult.Issued(issue.getId(), issue.getFeedingDate(), issue.getKg(),
                        issue.getPricePerKg()));
            }
            log.info("Draw {} of {}: {} issues of {} for account {} under access {}, replacing {}", drawId,
                    companyId, issued.size(), item.getFeedType(), access.getAccountId(), access.getId(),
                    replacedIds);
            return new DrawResult(issued);
        });
    }

    /** An issue of the caller's account. Another company's is refused as not found. */
    @Transactional(readOnly = true)
    public FeedIssue requireOwnIssue(String issueId) {
        FeedIssue issue = issues.findById(requireText(issueId, "An issue id")).orElseThrow(DrawService::noSuchIssue);
        Caller caller = CallerContext.get();
        if (caller == null || !issue.getAccountId().equals(caller.accountId())) {
            throw new BusinessException("This feed was drawn by another account of your company");
        }
        return issue;
    }

    /**
     * The account that drew the feed gives some back, whatever state its access is in and without a token. Never
     * more than what remains of the issue.
     */
    public ReturnResult returnFeed(String issueId, BigDecimal kg) {
        requireReturnWeight(kg);
        return giveBackLocked(requireOwnIssue(issueId), kg);
    }

    /** As {@link #returnFeed}, for the api's system login; called inside {@code OperatorScope}. */
    public ReturnResult returnAsSystem(String companyId, String issueId, BigDecimal kg) {
        AccessService.requireSystem();
        requireReturnWeight(kg);
        FeedIssue issue = OperatorScope.call(() -> issues.findById(requireText(issueId, "An issue id"))
                .filter(found -> found.getTenantId().equals(companyId))
                .orElseThrow(DrawService::noSuchIssue));
        return OperatorScope.call(() -> giveBackLocked(issue, kg));
    }

    /**
     * Cancels a company's draw key for the api's system login, which could not record the draw. If a draw used the
     * key, the whole draw is undone: what remains of its issues is returned, and the issues it replaced are
     * restored as they were. A key no draw has used yet is recorded as cancelled, so that a late draw is refused.
     *
     * Only the call that cancels the key undoes anything; repeats get the same result. Undoing ignores the daily
     * maximum, revocation and prices, but fails, and leaves the key as it was, if the replaced feed has gone.
     *
     * @return the draw's issues, or none if no draw used the key
     */
    public DrawResult cancel(String companyId, String key) {
        AccessService.requireSystem();
        String company = requireText(companyId, "A company id");
        return OperatorScope.call(() -> {
            BurnResult<DrawResult> burn = idempotency.burn(company, key, DRAW, DrawResult.class);
            DrawResult result = burn.response().orElseGet(() -> new DrawResult(List.of()));
            if (burn.burnedNow() && !result.issues().isEmpty()) {
                reverse(company, result);
            }
            log.info("Draw key {} of company {} cancelled ({}): {} issues", key, company,
                    burn.burnedNow() ? "now" : "before", result.issues().size());
            return result;
        });
    }

    private void reverse(String companyId, DrawResult result) {
        FeedIssue first = issues.findById(result.issues().get(0).issueId())
                .filter(issue -> issue.getTenantId().equals(companyId))
                .orElseThrow(() -> new IllegalStateException("The issues of a cancelled draw have gone"));
        accessService.lockForUpdate(first.getAccessId());
        List<FeedIssue> made = new ArrayList<>();
        for (DrawResult.Issued issued : result.issues()) {
            FeedIssue issue = issues.findById(issued.issueId()).orElseThrow();
            entityManager.refresh(issue);
            if (issue.getReplacedByDrawId() != null) {
                // Restoring what this draw replaced would issue that feed twice, beside the later draw's
                throw new BusinessException("Issue " + issue.getId()
                        + " of this draw has since been replaced by another draw; cancel that draw first");
            }
            made.add(issue);
        }
        List<FeedIssue> replaced = issues.findByReplacedByDrawIdOrderById(first.getDrawId());
        replaced.forEach(entityManager::refresh);
        Map<String, StockItem> locked = lockItems(Stream.concat(made.stream(), replaced.stream())
                .map(FeedIssue::getStockItemId));
        for (FeedIssue issue : made) {
            BigDecimal kg = issue.remainingKg();
            if (kg.signum() > 0) {
                giveBack(issue, kg, locked.get(issue.getStockItemId()));
            }
        }
        for (FeedIssue issue : replaced) {
            restore(issue, locked.get(issue.getStockItemId()));
        }
        log.info("Draw {} of company {} undone: {} issues returned, {} restored", first.getDrawId(), companyId,
                made.size(), replaced.size());
    }

    private ReturnResult giveBackLocked(FeedIssue issue, BigDecimal kg) {
        accessService.lockForUpdate(issue.getAccessId());
        // It changes only under that lock, so it is current from here on
        entityManager.refresh(issue);
        if (kg.compareTo(issue.remainingKg()) > 0) {
            throw new BusinessException("Only " + plain(issue.remainingKg()) + " kg of this issue can be returned");
        }
        return OperatorScope.call(() -> {
            giveBack(issue, kg, stock.lockById(issue.getStockItemId()));
            log.info("Returned {} kg of issue {} of company {}", kg, issue.getId(), issue.getTenantId());
            return new ReturnResult(issue.getId(), kg, issue.remainingKg());
        });
    }

    /**
     * Locks these stock items in {@code feedKey} order, so that no two callers deadlock.
     *
     * @return the locked items by id
     */
    private Map<String, StockItem> lockItems(Stream<String> itemIds) {
        Map<String, String> idsByKey = new TreeMap<>();
        itemIds.distinct().forEach(id -> idsByKey.put(items.findById(id).orElseThrow().getFeedKey(), id));
        Map<String, StockItem> locked = new HashMap<>();
        idsByKey.values().forEach(id -> locked.put(id, stock.lockById(id)));
        return locked;
    }

    private FeedIssue issue(FeedAccess access, StockItem item, Line line, BigDecimal price, String drawId) {
        String companyId = access.getTenantId();
        BigDecimal fromReserved = reservations.reservedFor(companyId, item).min(line.kg());
        FeedIssue issue = issues.save(FeedIssue.builder()
                .tenantId(companyId)
                .accountId(access.getAccountId())
                .accessId(access.getId())
                .batchId(access.getBatchId())
                .batchName(access.getBatchName())
                .pondNames(new ArrayList<>(access.getPondNames()))
                .stockItemId(item.getId())
                .feedType(item.getFeedType())
                .feedingDate(line.feedingDate())
                .kg(line.kg())
                .fromReservedKg(fromReserved)
                .pricePerKg(price)
                .drawId(drawId)
                .createdAt(clock.instant())
                .build());
        stock.move(item, line.kg().negate(), MovementType.ISSUE, issue.getId());
        reservations.change(companyId, item, fromReserved.negate());
        return issue;
    }

    /** Puts feed of an issue back: to unreserved stock first, and the part that came from the reservation last. */
    private void giveBack(FeedIssue issue, BigDecimal kg, StockItem item) {
        BigDecimal toReserved = issue.reservedPartOfReturn(issue.getReturnedKg(), kg);
        issue.setReturnedKg(issue.getReturnedKg().add(kg));
        stock.move(item, kg, MovementType.RETURN, issue.getId());
        reservations.change(issue.getTenantId(), item, toReserved);
    }

    /**
     * Takes back what a replacing draw returned of an issue: from where that return put it, as far as it can.
     *
     * The operator may have changed the company's reservation since. What it no longer holds comes from unreserved
     * stock, and what unreserved stock cannot cover comes from the reservation. The issue then records the part
     * actually taken from the reservation, so that a later return refills the reservation only with that.
     */
    private void restore(FeedIssue issue, StockItem item) {
        BigDecimal kg = issue.getReplacedKg();
        BigDecimal returnedBefore = issue.getReturnedKg().subtract(kg);
        BigDecimal wasReserved = issue.reservedPartOfReturn(returnedBefore, kg);
        BigDecimal reserved = reservations.reservedFor(issue.getTenantId(), item);
        BigDecimal unreserved = reservations.unreserved(item);
        if (reserved.add(unreserved).compareTo(kg) < 0) {
            throw new BusinessException("Not enough " + item.getFeedType()
                    + " in stock to restore the feed this draw replaced");
        }
        BigDecimal fromReserved = wasReserved.min(reserved);
        BigDecimal shortOfShared = kg.subtract(fromReserved).subtract(unreserved);
        if (shortOfShared.signum() > 0) {
            fromReserved = fromReserved.add(shortOfShared);
        }
        // What remains of the issue is exactly the kg restored now, so its reserved part is what was taken now.
        // Earlier returns then count as shared, which keeps later returns from refilling the reservation with more.
        issue.setFromReservedKg(fromReserved);
        issue.setReturnedKg(returnedBefore);
        issue.setReplacedByDrawId(null);
        issue.setReplacedKg(null);
        stock.move(item, kg.negate(), MovementType.ISSUE, issue.getId());
        reservations.change(issue.getTenantId(), item, fromReserved.negate());
    }

    /** All draws under the access for each feeding date, net of returns, with these lines added. */
    private void requireWithinDailyMaximum(FeedAccess access, List<Line> lines) {
        Map<LocalDate, BigDecimal> byDate = new TreeMap<>();
        lines.forEach(line -> byDate.merge(line.feedingDate(), line.kg(), BigDecimal::add));
        byDate.forEach((date, kg) -> {
            if (issues.netKg(access.getId(), date).add(kg).compareTo(access.getMaxKgPerDay()) > 0) {
                throw new BusinessException("This would take more than the daily maximum of "
                        + plain(access.getMaxKgPerDay()) + " kg for " + date);
            }
        });
    }

    /** The company's reservation and the unreserved stock; the refusal tells only that sum. */
    private void requireAvailable(String companyId, StockItem item, BigDecimal kg) {
        BigDecimal available = reservations.reservedFor(companyId, item).add(reservations.unreserved(item));
        if (kg.compareTo(available) > 0) {
            throw new BusinessException("Not enough " + item.getFeedType() + " available to you: "
                    + plain(available.max(BigDecimal.ZERO)) + " kg can be drawn");
        }
    }

    private static List<Line> validLines(List<Line> lines) {
        if (lines == null || lines.isEmpty()) {
            throw new BusinessException("At least one feeding is needed");
        }
        if (lines.size() > MAX_LINES) {
            throw new BusinessException("At most " + MAX_LINES + " feedings can be drawn at once");
        }
        for (Line line : lines) {
            if (line == null || line.feedingDate() == null) {
                throw new BusinessException("Each feeding needs a date");
            }
            StockService.requireDecimal(line.kg(), 14, 3, "The weight of a feeding");
            if (line.kg().signum() <= 0) {
                throw new BusinessException("The weight of a feeding must be more than zero");
            }
        }
        return lines;
    }

    private static List<String> validIds(List<String> ids) {
        Set<String> distinct = new LinkedHashSet<>();
        for (String id : ids == null ? List.<String>of() : ids) {
            distinct.add(requireText(id, "An issue id"));
        }
        if (distinct.size() > MAX_REPLACED) {
            throw new BusinessException("At most " + MAX_REPLACED + " issues can be replaced at once");
        }
        return new ArrayList<>(distinct);
    }

    private static void requireReturnWeight(BigDecimal kg) {
        StockService.requireDecimal(kg, 14, 3, "The weight returned");
        if (kg.signum() <= 0) {
            throw new BusinessException("The weight returned must be more than zero");
        }
    }

    private static String requireText(String value, String what) {
        if (value == null || value.isBlank() || value.trim().length() > 255) {
            throw new BusinessException(what + " of up to 255 characters is needed");
        }
        return value.trim();
    }

    private static String key(String feedType) {
        return feedType.trim().toLowerCase(Locale.ROOT);
    }

    private static String plain(BigDecimal kg) {
        return kg.stripTrailingZeros().toPlainString();
    }

    private static BusinessException noSuchIssue() {
        return new BusinessException("There is no such issue");
    }
}
