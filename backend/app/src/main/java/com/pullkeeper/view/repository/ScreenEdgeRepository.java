package com.pullkeeper.view.repository;

import com.pullkeeper.view.entity.ScreenEdge;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ScreenEdgeRepository extends JpaRepository<ScreenEdge, Long> {

	List<ScreenEdge> findByFromScreenIdInOrderById(Collection<Long> fromScreenIds);
}
