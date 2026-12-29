package com.pullkeeper.view.repository;

import com.pullkeeper.view.entity.AccessResult;
import com.pullkeeper.view.entity.CollectSource;
import com.pullkeeper.view.entity.Endpoint;
import com.pullkeeper.view.entity.ScreenAccess;
import com.pullkeeper.view.entity.UnknownReason;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/** 실행 하나의 화면과 API를 DB에서 세는 조회 (VIEW-001) */
public interface RunSummaryRepository extends Repository<Endpoint, Long> {

	record ScreenCount(Long roleId, ScreenAccess access, long total) {
	}

	record EndpointCount(Long roleId, AccessResult result, UnknownReason unknownReason, long total) {
	}

	@Query("select count(s) from Screen s where s.crawlRunId = :runId")
	long countScreens(Long runId);

	@Query("select count(e) from Endpoint e where e.crawlRunId = :runId")
	long countEndpoints(Long runId);

	@Query("""
			select distinct s.source
			from EndpointSource s join Endpoint e on e.id = s.endpointId
			where e.crawlRunId = :runId
			""")
	List<CollectSource> findSources(Long runId);

	/** 역할과 진입 결과마다 화면 수 */
	@Query("""
			select v.targetRoleId, v.access, count(v)
			from ScreenRoleView v join Screen s on s.id = v.screenId
			where s.crawlRunId = :runId
			group by v.targetRoleId, v.access
			""")
	List<ScreenCount> countScreensByAccess(Long runId);

	/** 역할과 판정, 미확인 이유마다 API 수 */
	@Query("""
			select a.targetRoleId, a.result, a.unknownReason, count(a.endpointId)
			from EndpointRoleAccess a join Endpoint e on e.id = a.endpointId
			where e.crawlRunId = :runId
			group by a.targetRoleId, a.result, a.unknownReason
			""")
	List<EndpointCount> countEndpointsByResult(Long runId);
}
