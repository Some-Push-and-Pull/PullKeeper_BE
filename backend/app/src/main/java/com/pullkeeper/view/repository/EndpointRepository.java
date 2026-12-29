package com.pullkeeper.view.repository;

import com.pullkeeper.view.entity.Endpoint;
import java.util.Collection;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EndpointRepository extends JpaRepository<Endpoint, Long> {

	@Modifying
	@Query("update Endpoint e set e.common = true where e.id in :ids")
	int markCommon(@Param("ids") Collection<Long> ids);
}
