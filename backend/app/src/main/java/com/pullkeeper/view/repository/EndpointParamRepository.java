package com.pullkeeper.view.repository;

import com.pullkeeper.view.entity.EndpointParam;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EndpointParamRepository extends JpaRepository<EndpointParam, Long> {

	List<EndpointParam> findByEndpointIdOrderById(Long endpointId);
}
