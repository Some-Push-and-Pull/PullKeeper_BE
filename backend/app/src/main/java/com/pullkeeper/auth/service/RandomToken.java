package com.pullkeeper.auth.service;

import java.security.SecureRandom;
import java.util.Base64;

/** 짐작할 수 없는 32바이트 임의 문자열. 주소와 쿠키에 그대로 넣을 수 있는 글자만 씀 */
final class RandomToken {

	private static final int BYTES = 32;
	private static final SecureRandom RANDOM = new SecureRandom();

	private RandomToken() {
	}

	static String create() {
		byte[] bytes = new byte[BYTES];
		RANDOM.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}
}
