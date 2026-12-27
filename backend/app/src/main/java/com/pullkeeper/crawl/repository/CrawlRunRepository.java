package com.pullkeeper.crawl.repository;

import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.entity.CrawlRunStatus;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface CrawlRunRepository extends JpaRepository<CrawlRun, Long> {

	boolean existsByProjectIdAndStatusIn(Long projectId, Collection<CrawlRunStatus> statuses);

	List<CrawlRun> findByProjectIdOrderByIdDesc(Long projectId);

	List<CrawlRun> findByStatus(CrawlRunStatus status);

	Optional<CrawlRun> findFirstByStatusOrderById(CrawlRunStatus status);

	int countByStatusAndIdLessThan(CrawlRunStatus status, Long id);

	/** 내가 만든 프로젝트의 실행만 찾는다 */
	@Query("select r from CrawlRun r join Project p on p.id = r.projectId where r.id = :runId and p.createdBy = :userId")
	Optional<CrawlRun> findOwned(Long runId, Long userId);
}
