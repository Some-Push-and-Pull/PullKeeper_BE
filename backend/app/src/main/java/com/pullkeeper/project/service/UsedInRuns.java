package com.pullkeeper.project.service;

import com.pullkeeper.crawl.entity.CrawlRun;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 실행이 쓴 역할과 계정의 번호. 결과가 아직 없는 대기, 진행 중, 실패한 실행도 세려고 설정 사본에서 읽음 (2.2.1) */
record UsedInRuns(Set<Long> roleIds, Set<Long> accountIds) {

	static UsedInRuns of(List<CrawlRun> runs) {
		UsedInRuns used = new UsedInRuns(new HashSet<>(), new HashSet<>());
		for (CrawlRun run : runs) {
			for (Map<?, ?> role : maps(run.getConfigSnapshotJson().get("roles"))) {
				used.roleIds.add(((Number) role.get("roleId")).longValue());
				for (Map<?, ?> account : maps(role.get("accounts"))) {
					used.accountIds.add(((Number) account.get("accountId")).longValue());
				}
			}
		}
		return used;
	}

	private static List<Map<?, ?>> maps(Object list) {
		return list == null ? List.of() : ((List<?>) list).stream().<Map<?, ?>>map(item -> (Map<?, ?>) item).toList();
	}
}
