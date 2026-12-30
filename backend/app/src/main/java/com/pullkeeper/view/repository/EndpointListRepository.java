package com.pullkeeper.view.repository;

import com.pullkeeper.view.entity.CollectSource;
import com.pullkeeper.view.entity.Endpoint;
import com.pullkeeper.view.entity.EndpointRoleAccess;
import com.pullkeeper.view.entity.Exchange;
import com.pullkeeper.view.entity.ParamLocation;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/** 실행 하나의 API 목록에 필요한 값을 테이블마다 한 번씩 읽는 조회 (VIEW-007) */
public interface EndpointListRepository extends Repository<Endpoint, Long> {

	record SourceRow(Long endpointId, CollectSource source) {
	}

	record ParamRow(Long endpointId, ParamLocation location, String name) {
	}

	record ScreenRow(Long endpointId, Long screenId) {
	}

	/** answered는 응답을 받은 요청 수 */
	record ExchangeCount(Long endpointId, long answered) {
	}

	@Query("select e from Endpoint e where e.crawlRunId = :runId")
	List<Endpoint> findEndpoints(Long runId);

	@Query("select a from EndpointRoleAccess a join Endpoint e on e.id = a.endpointId where e.crawlRunId = :runId")
	List<EndpointRoleAccess> findAccesses(Long runId);

	@Query("""
			select s.endpointId, s.source
			from EndpointSource s join Endpoint e on e.id = s.endpointId
			where e.crawlRunId = :runId
			""")
	List<SourceRow> findSources(Long runId);

	@Query("""
			select p.endpointId, p.location, p.name
			from EndpointParam p join Endpoint e on e.id = p.endpointId
			where e.crawlRunId = :runId
			order by p.id
			""")
	List<ParamRow> findParams(Long runId);

	/** 같은 화면이 역할과 계기마다 여러 줄이라 한 번만 남김 */
	@Query("""
			select distinct l.endpointId, l.screenId
			from ScreenEndpoint l join Endpoint e on e.id = l.endpointId
			where e.crawlRunId = :runId
			order by l.screenId
			""")
	List<ScreenRow> findScreens(Long runId);

	/** 요청 기록이 있는 API만 나옴 */
	@Query("""
			select x.endpointId, count(x.statusCode)
			from Exchange x join Endpoint e on e.id = x.endpointId
			where e.crawlRunId = :runId
			group by x.endpointId
			""")
	List<ExchangeCount> countExchanges(Long runId);

	@Query("select x from Exchange x join Endpoint e on e.id = x.endpointId where e.crawlRunId = :runId")
	List<Exchange> findExchanges(Long runId);
}
