package com.pullkeeper.view.repository;

import com.pullkeeper.view.entity.Screen;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ScreenRepository extends JpaRepository<Screen, Long> {

	List<Screen> findByCrawlRunId(Long crawlRunId);
}
