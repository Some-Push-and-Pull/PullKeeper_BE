package com.pullkeeper.view.service;

import com.pullkeeper.crawl.service.CrawlRunAccess;
import com.pullkeeper.view.dto.ScreenEdgeListResponse;
import com.pullkeeper.view.entity.Screen;
import com.pullkeeper.view.entity.ScreenEdge;
import com.pullkeeper.view.repository.ScreenEdgeRepository;
import com.pullkeeper.view.repository.ScreenRepository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 화면 지도에 그릴 화면 이동 선 (4.1.3) */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class ScreenEdgeService {

	private final CrawlRunAccess runAccess;
	private final ScreenRepository screens;
	private final ScreenEdgeRepository edges;

	/** 역할만 다른 이동을 하나로 합치는 기준 */
	private record Key(Long from, Long to, boolean viaGlobalMenu, boolean redirect) {
	}

	public ScreenEdgeListResponse list(Long runId, Long userId) {
		runAccess.requireDone(runId, userId);
		List<Long> screenIds = screens.findByCrawlRunId(runId).stream().map(Screen::getId).toList();
		Map<Key, TreeSet<Long>> roleIds = edges.findByFromScreenIdInOrderById(screenIds).stream()
				.collect(Collectors.groupingBy(
						edge -> new Key(edge.getFromScreenId(), edge.getToScreenId(), edge.isViaGlobalMenu(), edge.isRedirect()),
						LinkedHashMap::new,
						Collectors.mapping(ScreenEdge::getTargetRoleId, Collectors.toCollection(TreeSet::new))));
		return new ScreenEdgeListResponse(roleIds.entrySet().stream().map(entry -> {
			Key key = entry.getKey();
			return new ScreenEdgeListResponse.Edge(key.from(), key.to(), List.copyOf(entry.getValue()), key.viaGlobalMenu(),
					key.redirect());
		}).toList());
	}
}
