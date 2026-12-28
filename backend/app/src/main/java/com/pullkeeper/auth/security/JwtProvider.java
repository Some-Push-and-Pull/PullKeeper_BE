package com.pullkeeper.auth.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import javax.crypto.SecretKey;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** access token 발급과 검증 (C.5). 토큰에는 users.public_id만 담고 내부 번호는 넣지 않음 */
@Slf4j
@Component
public class JwtProvider {

	private static final int MIN_SECRET_BYTES = 32;

	private final SecretKey key;
	private final long accessExpirationMillis;

	public JwtProvider(@Value("${jwt.secret}") String secret,
			@Value("${jwt.access-expiration}") long accessExpirationMillis,
			@Value("${app.dev-user}") boolean devUser) {
		this.key = toKey(secret, devUser);
		this.accessExpirationMillis = accessExpirationMillis;
	}

	/** 키가 비어 있으면 DEV_USER를 켠 서버만 임시 키로 시작. 나머지는 켜지지 않게 막음 */
	private static SecretKey toKey(String secret, boolean devUser) {
		if (secret.isBlank() && devUser) {
			log.warn("JWT_SECRET이 없어 임시 키를 씁니다. 서버를 다시 켜면 앞서 만든 access token은 쓸 수 없습니다.");
			return Jwts.SIG.HS256.key().build();
		}
		byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
		if (bytes.length < MIN_SECRET_BYTES) {
			throw new IllegalStateException("JWT_SECRET은 " + MIN_SECRET_BYTES + "바이트 이상이어야 합니다. 지금은 "
					+ bytes.length + "바이트입니다.");
		}
		return Keys.hmacShaKeyFor(bytes);
	}

	public String createAccessToken(String publicId) {
		Instant now = Instant.now();
		return Jwts.builder()
				.subject(publicId)
				.issuedAt(Date.from(now))
				.expiration(Date.from(now.plusMillis(accessExpirationMillis)))
				.signWith(key)
				.compact();
	}

	/** 토큰 주인의 public_id. 위조, 만료, 형식 오류는 모두 JwtException */
	public String parsePublicId(String token) {
		return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload().getSubject();
	}
}
