package com.pullkeeper.crawl.repository;

import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.entity.CrawlRunStatus;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface CrawlRunRepository extends JpaRepository<CrawlRun, Long> {

	List<CrawlRun> findByProjectId(Long projectId);

	boolean existsByProjectIdAndStatusIn(Long projectId, Collection<CrawlRunStatus> statuses);

	record RunWithTotals(CrawlRun run, long screenTotal, long endpointTotal) {
	}

	/** 실행마다 따로 세지 않고 화면 수와 API 수까지 한 번에 가져온다 (CRAWL-002). 최근 실행이 맨 위다 */
	@Query("""
			select r,
				(select count(s) from Screen s where s.crawlRunId = r.id),
				(select count(e) from Endpoint e where e.crawlRunId = r.id)
			from CrawlRun r
			where r.projectId = :projectId
			order by r.id desc
			""")
	List<RunWithTotals> findAllWithTotals(Long projectId);

	/** 상태를 확인하고 바꾸는 동안 다른 곳에서 같은 실행을 바꾸지 못하게 잠근다 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select r from CrawlRun r where r.id = :runId")
	Optional<CrawlRun> findForUpdate(Long runId);

	List<CrawlRun> findByStatus(CrawlRunStatus status);

	Optional<CrawlRun> findFirstByStatusOrderById(CrawlRunStatus status);

	int countByStatusAndIdLessThan(CrawlRunStatus status, Long id);

	/** 바로 앞 실행. 한 프로젝트의 실행은 번호 순서대로 하나씩만 돈다 (VIEW-013) */
	Optional<CrawlRun> findFirstByProjectIdAndStatusAndIdLessThanOrderByIdDesc(Long projectId, CrawlRunStatus status, Long id);

	/** 내가 만든 프로젝트의 실행만 찾는다 */
	@Query("select r from CrawlRun r join Project p on p.id = r.projectId where r.id = :runId and p.createdBy = :userId")
	Optional<CrawlRun> findOwned(Long runId, Long userId);
}
