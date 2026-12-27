package com.pullkeeper.common.crypto;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 대상 웹 테스트 계정의 비밀번호를 암호화한다 (2.2.2). AES-256-GCM.
 * 저장 모양: 임의 값 12바이트 + 암호문. 키가 없거나 길이가 다르면 서버가 켜지지 않는다.
 */
@Component
public class AccountPasswordCipher {

	private static final int IV_BYTES = 12;
	private static final int TAG_BITS = 128;

	private final SecretKeySpec key;
	private final SecureRandom random = new SecureRandom();

	public AccountPasswordCipher(@Value("${app.target-account-key}") String base64Key) {
		byte[] bytes = Base64.getDecoder().decode(base64Key.trim());
		if (bytes.length != 32) {
			throw new IllegalStateException("TARGET_ACCOUNT_KEY는 32바이트를 Base64로 적은 값이어야 합니다. 지금은 " + bytes.length + "바이트입니다.");
		}
		this.key = new SecretKeySpec(bytes, "AES");
	}

	public byte[] encrypt(String plain) {
		byte[] iv = new byte[IV_BYTES];
		random.nextBytes(iv);
		byte[] encrypted = run(Cipher.ENCRYPT_MODE, iv, plain.getBytes(StandardCharsets.UTF_8));
		return ByteBuffer.allocate(IV_BYTES + encrypted.length).put(iv).put(encrypted).array();
	}

	/** 엔진을 실행하기 직전에만 부른다. 푼 값을 응답이나 로그에 넣지 않는다 */
	public String decrypt(byte[] stored) {
		ByteBuffer buffer = ByteBuffer.wrap(stored);
		byte[] iv = new byte[IV_BYTES];
		buffer.get(iv);
		byte[] encrypted = new byte[buffer.remaining()];
		buffer.get(encrypted);
		return new String(run(Cipher.DECRYPT_MODE, iv, encrypted), StandardCharsets.UTF_8);
	}

	private byte[] run(int mode, byte[] iv, byte[] input) {
		try {
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, iv));
			return cipher.doFinal(input);
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("테스트 계정 비밀번호를 암호화하거나 풀지 못했습니다.", e);
		}
	}
}
