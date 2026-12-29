package com.pullkeeper.project.dto;

import com.pullkeeper.project.entity.TargetAccount;
import com.pullkeeper.project.entity.TargetRole;
import com.pullkeeper.project.service.TargetRoleReader.RoleAccounts;
import java.util.List;

/** PROJ-007 응답. 테스트 계정의 비밀번호는 넣지 않음 (2.2.2) */
public record TargetRoleListResponse(List<Role> roles) {

	/** rankLevel은 1이 가장 높고, 비로그인은 빈 값 */
	public record Role(Long roleId, Integer rankLevel, String displayName, boolean isAnonymous, List<Account> accounts) {

		private static Role of(RoleAccounts row) {
			TargetRole role = row.role();
			return new Role(role.getId(), role.getRankLevel(), role.getDisplayName(), role.isAnonymous(),
					row.accounts().stream().map(Account::of).toList());
		}
	}

	public record Account(Long accountId, String alias, String loginId, boolean isDisposable, String groupName) {

		private static Account of(TargetAccount account) {
			return new Account(account.getId(), account.getAlias(), account.getLoginId(), account.isDisposable(),
					account.getGroupName());
		}
	}

	public static TargetRoleListResponse of(List<RoleAccounts> rows) {
		return new TargetRoleListResponse(rows.stream().map(Role::of).toList());
	}
}
