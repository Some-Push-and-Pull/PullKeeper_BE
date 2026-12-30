package com.pullkeeper.view.service;

import com.pullkeeper.view.entity.Certainty;
import com.pullkeeper.view.entity.ResourceOwner;
import com.pullkeeper.view.repository.ResourceOwnerRepository;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** 데이터를 만들거나 본 테스트 계정 저장 (3.6.6). CrawlResultSaver의 트랜잭션 안에서 실행 */
@Slf4j
@Component
@RequiredArgsConstructor
class ResourceOwnerSaver {

	private final EngineResultReader reader;
	private final ResourceOwnerRepository owners;

	/** resource-owners.json 한 줄. role의 # 뒤가 계정 번호 */
	record Owner(String resourceType, String resourceKey, String role, Certainty certainty) {
	}

	/** 비로그인, 엔진이 스스로 가입한 계정, 로그인에 실패한 계정은 주인으로 적을 등록 계정이 없어 제외 */
	void save(Path dir, Long runId, RunRoles roles, Set<String> failedNames) {
		List<ResourceOwner> rows = reader.readOwners(dir).stream()
				.filter(owner -> !failedNames.contains(owner.role()) && roles.find(owner.role()).isPresent()
						&& roles.accountId(owner.role()) != null)
				.map(owner -> ResourceOwner.builder()
						.crawlRunId(runId)
						.resourceType(owner.resourceType())
						.resourceKey(owner.resourceKey())
						.targetAccountId(roles.accountId(owner.role()))
						.certainty(owner.certainty())
						.build()).toList();
		owners.saveAll(rows);
		log.info("데이터 주인 저장 runId={} 확정={} 추정={}", runId,
				rows.stream().filter(row -> row.getCertainty() == Certainty.CONFIRMED).count(),
				rows.stream().filter(row -> row.getCertainty() == Certainty.ESTIMATED).count());
	}
}
