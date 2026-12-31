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

/** 역할과 계정을 다른 모듈에 넘긴다 */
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

	/** 숨기지 않은 역할과 계정 */
	public List<RoleAccounts> activeRoles(Long projectId) {
		List<TargetRole> active = roles.findByProjectIdAndHiddenAtIsNullOrderById(projectId).stream()
				.sorted(BY_RANK).toList();
		Map<Long, List<TargetAccount>> byRole = accounts
				.findByTargetRoleIdInAndHiddenAtIsNullOrderById(active.stream().map(TargetRole::getId).toList()).stream()
				.collect(Collectors.groupingBy(TargetAccount::getTargetRoleId));
		return active.stream().map(r -> new RoleAccounts(r, byRole.getOrDefault(r.getId(), List.of()))).toList();
	}

	/** 역할 번호마다 계정 번호를 받아 그 순서대로 찾는다. 시작한 뒤에 숨긴 역할과 계정도 포함한다 */
	public List<RoleAccounts> findRoles(Map<Long, List<Long>> accountIdsByRole) {
		Map<Long, TargetRole> roleById = roles.findAllById(accountIdsByRole.keySet()).stream()
				.collect(Collectors.toMap(TargetRole::getId, r -> r));
		Map<Long, TargetAccount> accountById = accounts
				.findAllById(accountIdsByRole.values().stream().flatMap(List::stream).toList()).stream()
				.collect(Collectors.toMap(TargetAccount::getId, a -> a));
		return accountIdsByRole.entrySet().stream().map(e -> new RoleAccounts(roleById.get(e.getKey()),
				e.getValue().stream().map(accountById::get).toList())).toList();
	}
}
