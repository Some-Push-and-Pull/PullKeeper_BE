package com.pullkeeper.view.repository;

import com.pullkeeper.view.entity.ResourceOwner;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ResourceOwnerRepository extends JpaRepository<ResourceOwner, Long> {

	List<ResourceOwner> findByCrawlRunIdAndResourceTypeIn(Long crawlRunId, Collection<String> resourceTypes);
}
