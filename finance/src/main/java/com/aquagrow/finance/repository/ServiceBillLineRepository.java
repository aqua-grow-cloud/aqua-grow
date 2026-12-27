package com.aquagrow.finance.repository;

import com.aquagrow.finance.model.ServiceBillLine;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface ServiceBillLineRepository extends JpaRepository<ServiceBillLine, String> {

    List<ServiceBillLine> findByExpenseIdIn(Collection<String> expenseIds);
}
