package com.pullkeeper.project.dto;

import com.pullkeeper.project.entity.RunMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** PROJ-001 요청. sameRankAsAbove와 groupName은 1/4부터 받으므로 아직 넣지 않았다 */
public record ProjectCreateRequest(
		@NotBlank(message = "프로젝트 이름을 입력하세요.") @Size(max = 100, message = "100자까지 쓸 수 있습니다.") String name,
		@NotBlank(message = "대상 URL을 입력하세요.") @Size(max = 500, message = "500자까지 쓸 수 있습니다.") String targetBaseUrl,
		@Size(max = 50, message = "50개까지 넣을 수 있습니다.")
		List<@NotBlank(message = "빈 경로는 넣을 수 없습니다.")
				@Size(max = 500, message = "500자까지 쓸 수 있습니다.") String> excludedPaths,
		@NotNull(message = "실행 모드를 골라 주세요.") RunMode defaultRunMode,
		@NotEmpty(message = "역할을 하나 이상 넣어 주세요.") List<@NotNull @Valid Role> roles) {

	/** 목록의 순서가 직급 순서다. 첫 번째가 가장 높다 */
	public record Role(
			@NotBlank(message = "직급 이름을 입력하세요.") @Size(max = 50, message = "50자까지 쓸 수 있습니다.") String displayName,
			@NotEmpty(message = "계정을 하나 이상 넣어 주세요.") List<@NotNull @Valid Account> accounts) {
	}

	/** password의 120자 제한은 가정이다. 한 글자가 4바이트여도 암호문이 password_enc(512바이트)에 들어간다 */
	public record Account(
			@NotBlank(message = "별칭을 입력하세요.") @Size(max = 50, message = "50자까지 쓸 수 있습니다.") String alias,
			@NotNull(message = "일회용인지 골라 주세요.") Boolean isDisposable,
			@NotBlank(message = "아이디를 입력하세요.") @Size(max = 255, message = "255자까지 쓸 수 있습니다.") String loginId,
			@NotEmpty(message = "비밀번호를 입력하세요.") @Size(max = 120, message = "120자까지 쓸 수 있습니다.") String password) {

		/** 요청이 로그에 찍혀도 비밀번호가 보이지 않게 한다 */
		@Override
		public String toString() {
			return "Account[alias=" + alias + ", password=***]";
		}
	}
}
