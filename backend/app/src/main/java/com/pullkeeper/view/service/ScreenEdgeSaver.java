package com.pullkeeper.view.service;

import com.pullkeeper.view.entity.ScreenEdge;
import com.pullkeeper.view.repository.ScreenEdgeRepository;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** 화면에서 화면으로 가는 이동 저장 (3.5.3). CrawlResultSaver의 트랜잭션 안에서 실행 */
@Slf4j
@Component
@RequiredArgsConstructor
class ScreenEdgeSaver {

	private final EngineResultReader reader;
	private final ScreenEdgeRepository edges;

	/** screen-edges.json 한 줄. 계정마다 따로 적혀 있고 from과 to는 경로 틀 */
	record Edge(String role, String from, String to, Boolean viaGlobalMenu, Boolean isRedirect) {
	}

	/** 저장할 한 줄. 같은 역할의 계정이 여럿이면 값이 같은 이동을 하나로 합침 */
	private record Row(Long from, Long to, long roleId, boolean viaGlobalMenu, boolean redirect) {
	}

	/** 저장한 화면이 아닌 곳으로 가는 이동과, 물음표 뒤를 떼면 같은 화면이 되는 이동은 제외 */
	void save(Path dir, Long runId, RunRoles roles, Set<String> failedNames, Map<String, Long> screenIds) {
		List<Edge> read = reader.readEdges(dir);
		Set<Row> rows = new LinkedHashSet<>();
		int unknownScreens = 0;
		for (Edge edge : read) {
			Optional<RunRoles.Role> role = roles.find(edge.role());
			if (role.isEmpty() || failedNames.contains(edge.role())) {
				continue;
			}
			Long from = screenIds.get(PathTemplates.screen(edge.from()));
			Long to = screenIds.get(PathTemplates.screen(edge.to()));
			if (from == null || to == null) {
				unknownScreens++;
			} else if (!from.equals(to)) {
				rows.add(new Row(from, to, role.get().id(), Boolean.TRUE.equals(edge.viaGlobalMenu()),
						Boolean.TRUE.equals(edge.isRedirect())));
			}
		}
		edges.saveAll(rows.stream().map(row -> ScreenEdge.builder()
				.fromScreenId(row.from())
				.toScreenId(row.to())
				.targetRoleId(row.roleId())
				.viaGlobalMenu(row.viaGlobalMenu())
				.redirect(row.redirect())
				.build()).toList());
		log.info("화면 이동 저장 runId={} 읽은 것={} 저장={} 화면을 찾지 못한 것={}", runId, read.size(), rows.size(), unknownScreens);
	}
}
