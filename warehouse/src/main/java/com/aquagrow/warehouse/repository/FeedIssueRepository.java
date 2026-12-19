package com.aquagrow.warehouse.repository;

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

    List<FeedIssue> findByReplacedByDrawIdOrderById(String drawId);
}
