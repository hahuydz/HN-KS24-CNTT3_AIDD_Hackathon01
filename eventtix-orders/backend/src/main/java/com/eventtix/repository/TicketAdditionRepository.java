package com.eventtix.repository;

import com.eventtix.model.TicketAddition;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TicketAdditionRepository extends JpaRepository<TicketAddition, Long> {
  List<TicketAddition> findByOrder_IdOrderByIdAsc(Long orderId);
}
