package com.pullkeeper.project.service;

import com.pullkeeper.project.entity.TargetAccount;
import com.pullkeeper.project.entity.TargetRole;
import com.pullkeeper.project.repository.TargetAccountRepository;
import com.pullkeeper.project.repository.TargetRoleRepository;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 숨기지 않은 역할과 계정을 다른 모듈에 넘긴다 */
@Component
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class TargetRoleReader {

	/** 직급이 높은 역할부터. 직급 순서가 없는 비로그인은 맨 뒤 */
	private static final Comparator<TargetRole> BY_RANK =
			Comparator.comparing(TargetRole::getRankLevel, Comparator.nullsLast(Comparator.naturalOrder()));

	private final TargetRoleRepository roles;
	private final TargetAccountRepository accounts;

	public record RoleAccounts(TargetRole role, List<TargetAccount> accounts) {
	}

	public List<RoleAccounts> activeRoles(Long projectId) {
		List<TargetRole> active = roles.findByProjectIdAndHiddenAtIsNullOrderById(projectId).stream()
				.sorted(BY_RANK).toList();
		Map<Long, List<TargetAccount>> byRole = accounts
				.findByTargetRoleIdInAndHiddenAtIsNullOrderById(active.stream().map(TargetRole::getId).toList()).stream()
				.collect(Collectors.groupingBy(TargetAccount::getTargetRoleId));
		return active.stream().map(r -> new RoleAccounts(r, byRole.getOrDefault(r.getId(), List.of()))).toList();
	}
}
