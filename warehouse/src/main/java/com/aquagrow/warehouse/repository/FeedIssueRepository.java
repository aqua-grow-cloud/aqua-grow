package com.aquagrow.warehouse.repository;

import com.aquagrow.warehouse.dto.UsageRow;
import com.aquagrow.warehouse.model.FeedIssue;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public interface FeedIssueRepository extends JpaRepository<FeedIssue, String> {

    /** Issued minus returned, under one access for one feeding date, over every feed type. */
    @Query("select coalesce(sum(i.kg - i.returnedKg), 0) from FeedIssue i "
            + "where i.accessId = :accessId and i.feedingDate = :date")
    BigDecimal netKg(@Param("accessId") String accessId, @Param("date") LocalDate feedingDate);

    /**
     * Issued minus returned per company, batch, month of feeding and feed type, leaving out what came back in full.
     * Replaced feed is part of {@code returnedKg}. It loads no entity, so only the tenant filter and
     * {@code companyId} limit whose feed is counted.
     *
     * @param companyId one company, or {@code null} for every company the filter lets through
     * @param feedKey   a feed type trimmed and in lower case, or {@code null} for all
     */
    @Query("select new com.aquagrow.warehouse.dto.UsageRow(i.tenantId, c.name, i.batchId, max(i.batchName), "
            + "extract(year from i.feedingDate), extract(month from i.feedingDate), i.feedType, "
            + "sum(i.kg - i.returnedKg)) "
            + "from FeedIssue i join Company c on c.tenantId = i.tenantId "
            + "where i.feedingDate between :from and :to "
            + "and (:companyId is null or i.tenantId = :companyId) "
            + "and (:feedKey is null or lower(trim(i.feedType)) = :feedKey) "
            + "group by i.tenantId, c.name, i.batchId, extract(year from i.feedingDate), "
            + "extract(month from i.feedingDate), i.feedType "
            + "having sum(i.kg - i.returnedKg) > 0 "
            + "order by c.name, i.tenantId, i.batchId, extract(year from i.feedingDate), "
            + "extract(month from i.feedingDate), i.feedType")
    List<UsageRow> monthlyUsage(@Param("companyId") String companyId, @Param("from") LocalDate from,
                                @Param("to") LocalDate to, @Param("feedKey") String feedKey);

    List<FeedIssue> findByReplacedByDrawIdOrderById(String drawId);
}
