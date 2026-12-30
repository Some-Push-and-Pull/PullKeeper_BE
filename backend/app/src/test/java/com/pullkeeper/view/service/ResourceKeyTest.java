package com.pullkeeper.view.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** 주소에서 데이터 종류와 번호를 읽는 규칙. 엔진이 resource-owners.json에 적는 값과 같아야 함 (3.6.6) */
class ResourceKeyTest {

	@ParameterizedTest
	@CsvSource({ "http://a.test/api/documents/3, document, 3", "/api/documents/3?page=2#top, document, 3",
			"/api/orders/1024/items/1, item, order/1024/1", "/api/a/1/orders/1024/items/1, item, order/1024/1",
			"/api/documents/3/versions, document, 3", "/api/documents/update/3, document, 3",
			"/api/Categories/7, category, 7", "/api/user-groups/7, usergroup, 7", "/api/%EB%AC%B8%EC%84%9C/7, 문서, 7",
			"/files/11111111-2222-3333-4444-555555555555, file, 11111111-2222-3333-4444-555555555555" })
	@DisplayName("마지막 번호와 그 앞 낱말을 읽고, 위에 번호가 있으면 바로 위 것까지 적는다")
	void reads(String url, String type, String key) {
		assertThat(ResourceKey.last(url)).contains(new ResourceKey(type, key));
	}

	@ParameterizedTest
	@ValueSource(strings = { "http://a.test", "/", "/api/documents", "/api/users/me", "/api/documents?id=3", "/3" })
	@DisplayName("주소에 번호가 없으면 빈 값이다")
	void noNumber(String url) {
		assertThat(ResourceKey.last(url)).isEmpty();
	}

	@Test
	@DisplayName("종류와 마지막 번호가 같고 한쪽에만 위 번호가 있을 때만 비슷한 것으로 본다")
	void sameExceptParent() {
		ResourceKey plain = new ResourceKey("comment", "9");
		ResourceKey nested = new ResourceKey("comment", "post/1/9");
		assertThat(plain.isSameExceptParent(nested)).isTrue();
		assertThat(nested.isSameExceptParent(plain)).isTrue();
		assertThat(nested.isSameExceptParent(new ResourceKey("comment", "post/2/9"))).isFalse();
		assertThat(plain.isSameExceptParent(new ResourceKey("comment", "post/1/19"))).isFalse();
		assertThat(plain.isSameExceptParent(new ResourceKey("file", "post/1/9"))).isFalse();
	}
}
