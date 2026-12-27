package com.pullkeeper.project.repository;

import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.project.entity.Project;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface ProjectRepository extends JpaRepository<Project, Long> {

	/** latestRun은 실행한 적이 없으면 null */
	record ProjectWithLatestRun(Project project, CrawlRun latestRun) {
	}

	Optional<Project> findByIdAndCreatedBy(Long id, Long createdBy);

	/** 이 트랜잭션이 끝날 때까지 다른 요청이 같은 프로젝트를 잠그지 못한다 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select p from Project p where p.id = :id and p.createdBy = :createdBy")
	Optional<Project> findForUpdate(Long id, Long createdBy);

	/** 프로젝트마다 따로 조회하지 않고 가장 최근 실행까지 한 번에 가져온다 (2.1.2) */
	@Query("""
			select p, r from Project p
			left join CrawlRun r on r.id = (select max(r2.id) from CrawlRun r2 where r2.projectId = p.id)
			where p.createdBy = :userId
			order by p.id desc
			""")
	List<ProjectWithLatestRun> findAllWithLatestRun(Long userId);
}
