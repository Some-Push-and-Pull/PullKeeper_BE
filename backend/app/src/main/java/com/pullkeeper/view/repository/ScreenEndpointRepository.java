package com.pullkeeper.view.repository;

import com.pullkeeper.view.entity.ScreenEndpoint;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ScreenEndpointRepository extends JpaRepository<ScreenEndpoint, Long> {

	List<ScreenEndpoint> findByScreenIdIn(Collection<Long> screenIds);
}
