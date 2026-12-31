package com.pullkeeper.view.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pullkeeper.view.entity.AccessResult;
import com.pullkeeper.view.entity.UnknownReason;
import com.pullkeeper.view.service.AccessJudge.Access;
import com.pullkeeper.view.service.RunRoles.Role;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 역할별 권한 판정 규칙 (3.7.3, C.6의 표) */
class AccessJudgeTest {

	private static final String API = "GET /api/documents/{id}";
	private static final Access ALLOWED = new Access(AccessResult.ALLOWED, null);
	private static final Access FORBIDDEN = new Access(AccessResult.FORBIDDEN, null);
	private static final Access UNAUTHORIZED = new Access(AccessResult.UNAUTHORIZED, null);

	private static Access unknown(UnknownReason reason) {
		return new Access(AccessResult.UNKNOWN, reason);
	}

	@Test
	@DisplayName("엔진 결과를 명세의 표대로 바꾸고, 모르는 값은 예외로 알린다")
	void convertsEngineResult() {
		assertThat(AccessJudge.convert(API, "ALLOW")).isEqualTo(ALLOWED);
		assertThat(List.of("DENY_401", "DENY_REDIRECT")).allMatch(r -> AccessJudge.convert(API, r).equals(UNAUTHORIZED));
		assertThat(List.of("DENY_403", "DENY_BODY")).allMatch(r -> AccessJudge.convert(API, r).equals(FORBIDDEN));
		assertThat(AccessJudge.convert(API, "NOT_FOUND")).isEqualTo(unknown(UnknownReason.NOT_FOUND));
		assertThat(List.of("CLIENT_400", "CLIENT_422", "METHOD_NA", "REDIRECT"))
				.allMatch(r -> AccessJudge.convert(API, r).equals(unknown(UnknownReason.BAD_VALUE)));
		assertThat(List.of("ERROR_5XX", "ERROR"))
				.allMatch(r -> AccessJudge.convert(API, r).equals(unknown(UnknownReason.SERVER_ERROR)));
		assertThat(List.of("SKIPPED_UNSAFE", "SKIPPED_HELD"))
				.allMatch(r -> AccessJudge.convert(API, r).equals(unknown(UnknownReason.NOT_SENT)));
		assertThatThrownBy(() -> AccessJudge.convert(API, "SOMETHING_NEW")).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("SOMETHING_NEW").hasMessageContaining(API);
	}

	@Test
	@DisplayName("로그인 실패, 크롤 때의 성공, 다시 부른 결과 순서로 판정한다")
	void judgesInOrder() {
		assertThat(AccessJudge.judge(true, true, false, List.of(ALLOWED))).isEqualTo(unknown(UnknownReason.LOGIN_FAILED));
		assertThat(AccessJudge.judge(false, true, false, List.of(FORBIDDEN))).isEqualTo(ALLOWED);
		assertThat(AccessJudge.judge(false, false, false, List.of(FORBIDDEN))).isEqualTo(FORBIDDEN);
		assertThat(AccessJudge.judge(false, false, false, List.of())).isEqualTo(unknown(UnknownReason.NOT_SENT));
	}

	@Test
	@DisplayName("크롤 때 200번대로 거부됐으면 다시 부른 결과에도 허용이 없을 때만 금지다")
	void forbidsWhenOnlyDenied() {
		assertThat(AccessJudge.judge(false, false, true, List.of())).isEqualTo(FORBIDDEN);
		assertThat(AccessJudge.judge(false, false, true, List.of(unknown(UnknownReason.NOT_FOUND)))).isEqualTo(FORBIDDEN);
		assertThat(AccessJudge.judge(false, false, true, List.of(ALLOWED))).isEqualTo(ALLOWED);
		assertThat(AccessJudge.judge(false, true, true, List.of(FORBIDDEN))).isEqualTo(ALLOWED);
	}

	@Test
	@DisplayName("같은 역할의 계정마다 결과가 다르면 허용, 금지, 미인증, 미확인 순서로 고른다")
	void picksByPriority() {
		Access notFound = unknown(UnknownReason.NOT_FOUND);
		assertThat(AccessJudge.judge(false, false, false, List.of(notFound, UNAUTHORIZED, FORBIDDEN, ALLOWED))).isEqualTo(ALLOWED);
		assertThat(AccessJudge.judge(false, false, false, List.of(notFound, UNAUTHORIZED, FORBIDDEN))).isEqualTo(FORBIDDEN);
		assertThat(AccessJudge.judge(false, false, false, List.of(notFound, UNAUTHORIZED))).isEqualTo(UNAUTHORIZED);
	}

	@Test
	@DisplayName("더 높은 역할의 화면에만 나온 API를 쓸 수 있을 때만 의심이다")
	void suspectsOnlyLowerRole() {
		Role admin = new Role(1, 1);
		Role leader = new Role(2, 2);
		Role staff = new Role(3, 3);
		assertThat(AccessJudge.isSuspect(staff, ALLOWED, Set.of(admin))).isTrue();
		assertThat(AccessJudge.isSuspect(staff, ALLOWED, Set.of(admin, leader))).isTrue();
		assertThat(AccessJudge.isSuspect(leader, ALLOWED, Set.of(admin, staff))).isFalse();
		assertThat(AccessJudge.isSuspect(staff, ALLOWED, Set.of(admin, staff))).isFalse();
		assertThat(AccessJudge.isSuspect(staff, FORBIDDEN, Set.of(admin))).isFalse();
		assertThat(AccessJudge.isSuspect(admin, ALLOWED, Set.of(staff))).isFalse();
		assertThat(AccessJudge.isSuspect(staff, ALLOWED, Set.of())).isFalse();
	}
}
