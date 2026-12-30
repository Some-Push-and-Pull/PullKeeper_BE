package com.pullkeeper.view.repository;

import com.pullkeeper.view.entity.Exchange;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ExchangeRepository extends JpaRepository<Exchange, Long> {

	List<Exchange> findByEndpointIdAndTargetRoleId(Long endpointId, Long targetRoleId);
}
