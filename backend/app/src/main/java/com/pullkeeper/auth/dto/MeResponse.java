package com.pullkeeper.auth.dto;

import com.pullkeeper.auth.entity.User;
import java.time.LocalDateTime;

/** AUTH-005 응답. 비밀번호 해시와 내부 번호(users.id)는 넣지 않음 */
public record MeResponse(String uuid, String displayName, String email, LocalDateTime createdAt) {

	public static MeResponse of(User user) {
		return new MeResponse(user.getPublicId(), user.getLoginId(), user.getEmail(), user.getCreatedAt());
	}
}
