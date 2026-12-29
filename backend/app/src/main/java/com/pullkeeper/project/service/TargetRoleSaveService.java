package com.pullkeeper.project.service;

import com.pullkeeper.common.crypto.AccountPasswordCipher;
import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.common.exception.CommonErrorCode;
import com.pullkeeper.crawl.repository.CrawlRunRepository;
import com.pullkeeper.project.ProjectErrorCode;
import com.pullkeeper.project.dto.ProjectIdResponse;
import com.pullkeeper.project.dto.TargetRoleSaveRequest;
import com.pullkeeper.project.entity.TargetAccount;
import com.pullkeeper.project.entity.TargetRole;
import com.pullkeeper.project.repository.TargetAccountRepository;
import com.pullkeeper.project.repository.TargetRoleRepository;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 역할과 테스트 계정 한 번에 저장 (2.2.1, PROJ-006) */
@Service
@RequiredArgsConstructor
public class TargetRoleSaveService {

	private static final String KEY_PREFIX = "role";

	private final ProjectAccess projectAccess;
	private final TargetRoleRepository roles;
	private final TargetAccountRepository accounts;
	private final CrawlRunRepository runs;
	private final AccountPasswordCipher cipher;

	/** 하나라도 틀리면 아무것도 바꾸지 않음. 비로그인 역할은 프로젝트를 만들 때 넣은 그대로 둠 */
	@Transactional
	public ProjectIdResponse save(Long projectId, TargetRoleSaveRequest request, Long userId) {
		// 구조 파악 시작(CRAWL-001)과 겹치지 않게 프로젝트를 잠금. 먼저 다른 것을 조회하면 옛 상태를 보게 되므로 맨 앞에 둠
		projectAccess.requireOwnedForUpdate(projectId, userId);
		List<TargetRole> all = roles.findByProjectId(projectId);
		Map<Long, TargetRole> savedRoles = byId(all.stream()
				.filter(r -> !r.isAnonymous() && r.getHiddenAt() == null).toList(), TargetRole::getId);
		Map<Long, TargetAccount> savedAccounts = byId(
				accounts.findByTargetRoleIdInAndHiddenAtIsNullOrderById(savedRoles.keySet()), TargetAccount::getId);
		check(request.roles(), savedRoles, savedAccounts);

		int lastKey = all.stream().filter(r -> !r.isAnonymous())
				.mapToInt(r -> Integer.parseInt(r.getRoleKey().substring(KEY_PREFIX.length()))).max().orElse(0);
		int rank = 0;
		for (TargetRoleSaveRequest.Role r : request.roles()) {
			rank++;
			TargetRole role = savedRoles.remove(r.roleId());
			if (role == null) {
				lastKey++;
				role = roles.save(TargetRole.builder().projectId(projectId).roleKey(KEY_PREFIX + lastKey)
						.displayName(r.displayName().strip()).rankLevel(rank).build());
			} else {
				role.change(r.displayName().strip(), rank);
			}
			for (TargetRoleSaveRequest.Account a : r.accounts()) {
				saveAccount(role.getId(), a, savedAccounts.remove(a.accountId()));
			}
		}
		// 여기까지 남은 것이 요청에 없는 역할과 계정
		remove(projectId, savedRoles.values(), savedAccounts.values());
		return new ProjectIdResponse(projectId);
	}

	private void check(List<TargetRoleSaveRequest.Role> requested, Map<Long, TargetRole> savedRoles,
			Map<Long, TargetAccount> savedAccounts) {
		ProjectService.requireUniqueNames(requested.stream().map(TargetRoleSaveRequest.Role::displayName),
				requested.stream().flatMap(r -> r.accounts().stream()).map(TargetRoleSaveRequest.Account::alias));
		requireUniqueIds(requested.stream().map(TargetRoleSaveRequest.Role::roleId));
		requireUniqueIds(requested.stream().flatMap(r -> r.accounts().stream())
				.map(TargetRoleSaveRequest.Account::accountId));
		for (TargetRoleSaveRequest.Role r : requested) {
			if (r.roleId() != null && !savedRoles.containsKey(r.roleId())) {
				throw new BusinessException(ProjectErrorCode.ROLE_NOT_FOUND, "roleId=" + r.roleId());
			}
			for (TargetRoleSaveRequest.Account a : r.accounts()) {
				TargetAccount saved = savedAccounts.get(a.accountId());
				if (a.accountId() != null && (saved == null || !saved.getTargetRoleId().equals(r.roleId()))) {
					throw new BusinessException(ProjectErrorCode.ACCOUNT_NOT_FOUND, "accountId=" + a.accountId());
				}
			}
		}
	}

	private static void requireUniqueIds(Stream<Long> ids) {
		if (!ids.filter(Objects::nonNull).allMatch(new HashSet<>()::add)) {
			throw new BusinessException(CommonErrorCode.VALIDATION_ERROR, "same id twice");
		}
	}

	private void saveAccount(Long roleId, TargetRoleSaveRequest.Account a, TargetAccount saved) {
		if (saved == null) {
			accounts.save(TargetAccount.builder().targetRoleId(roleId).alias(a.alias().strip())
					.disposable(a.isDisposable()).loginId(a.loginId()).passwordEnc(cipher.encrypt(a.password())).build());
			return;
		}
		saved.change(a.alias().strip(), a.loginId(), a.isDisposable());
		if (a.hasPassword()) {
			saved.changePassword(cipher.encrypt(a.password()));
		}
	}

	/** 실행이 쓴 것을 지우면 지난 결과를 열 수 없고, 대기 중인 실행은 저장에 실패함. 그래서 숨기기만 함 */
	private void remove(Long projectId, Collection<TargetRole> oldRoles, Collection<TargetAccount> oldAccounts) {
		UsedInRuns used = UsedInRuns.of(runs.findByProjectId(projectId));
		oldAccounts.stream().filter(a -> used.accountIds().contains(a.getId())).forEach(TargetAccount::hide);
		oldRoles.stream().filter(r -> used.roleIds().contains(r.getId())).forEach(TargetRole::hide);
		// 계정이 역할을 가리키므로 계정부터 지움
		accounts.deleteAll(oldAccounts.stream().filter(a -> !used.accountIds().contains(a.getId())).toList());
		roles.deleteAll(oldRoles.stream().filter(r -> !used.roleIds().contains(r.getId())).toList());
	}

	private static <T> Map<Long, T> byId(List<T> items, Function<T, Long> id) {
		return items.stream().collect(Collectors.toMap(id, Function.identity()));
	}
}
