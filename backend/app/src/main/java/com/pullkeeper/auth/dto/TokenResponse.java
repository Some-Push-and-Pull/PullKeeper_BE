package com.pullkeeper.auth.dto;

/** AUTH-002, AUTH-003 응답. refresh token은 쿠키로만 내려 주고 여기에 넣지 않음 */
public record TokenResponse(String accessToken, String displayName) {

	/** 응답이 로그에 찍혀도 토큰이 보이지 않게 함 */
	@Override
	public String toString() {
		return "TokenResponse[accessToken=***, displayName=" + displayName + "]";
	}
}
