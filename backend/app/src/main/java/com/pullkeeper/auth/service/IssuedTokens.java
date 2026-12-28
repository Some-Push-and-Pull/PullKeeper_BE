package com.pullkeeper.auth.service;

import com.pullkeeper.auth.dto.TokenResponse;

/** 발급한 토큰. refresh token이 응답 본문에 섞이지 않게 본문과 나눠 둠 */
public record IssuedTokens(TokenResponse body, String refreshToken) {
}
