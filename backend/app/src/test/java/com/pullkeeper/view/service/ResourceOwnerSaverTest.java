package com.pullkeeper.view.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.pullkeeper.view.entity.ResourceOwner;
import com.pullkeeper.view.repository.ResourceOwnerRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

/** 더미 결과 파일로 데이터의 주인 저장만 확인 */
class ResourceOwnerSaverTest {

	private static final RunRoles ROLES = new RunRoles(Map.of("roles", List.of(
			Map.of("roleId", 1, "rankLevel", 1, "isAnonymous", false,
					"accounts", List.of(Map.of("accountId", 21), Map.of("accountId", 22))),
			Map.of("roleId", 2, "isAnonymous", true, "accounts", List.of()))));

	@TempDir Path dir;
	private final ResourceOwnerRepository repository = mock(ResourceOwnerRepository.class);
	private final List<ResourceOwner> saved = new ArrayList<>();
	private final ResourceOwnerSaver saver = new ResourceOwnerSaver(new EngineResultReader(JsonMapper.builder().build()),
			repository);

	@BeforeEach
	void setUp() {
		when(repository.saveAll(anyIterable())).thenAnswer(call -> {
			call.<Iterable<ResourceOwner>>getArgument(0).forEach(saved::add);
			return saved;
		});
	}

	private static String owner(String key, String role, String certainty) {
		return """
				{"resourceType":"document","resourceKey":"%s","role":"%s","certainty":"%s","method":"POST","url":"http://sample.test/api","ts":1}
				""".formatted(key, role, certainty);
	}

	private void save(String... owners) throws Exception {
		Files.writeString(dir.resolve("resource-owners.json"), "[" + String.join(",", owners) + "]");
		saver.save(dir, 11L, ROLES, Set.of("role1#22"));
	}

	@Test
	@DisplayName("역할 이름의 # 뒤 번호를 계정으로 바꿔 확정과 추정을 그대로 저장한다")
	void savesOwners() throws Exception {
		save(owner("3", "role1#21", "CONFIRMED"), owner("abc-5", "role1#21", "ESTIMATED"));
		assertThat(saved).extracting(o -> o.getCrawlRunId() + " " + o.getResourceType() + " " + o.getResourceKey() + " "
				+ o.getTargetAccountId() + " " + o.getCertainty())
				.containsExactly("11 document 3 21 CONFIRMED", "11 document abc-5 21 ESTIMATED");
	}

	@Test
	@DisplayName("비로그인, 도구가 가입한 계정, 로그인에 실패한 계정, 실행 당시 없던 계정은 저장하지 않는다")
	void skipsUnregistered() throws Exception {
		save(owner("1", "anonymous", "ESTIMATED"), owner("2", "disposable", "CONFIRMED"),
				owner("3", "role1#22", "CONFIRMED"), owner("4", "role1#99", "CONFIRMED"));
		assertThat(saved).isEmpty();
	}

	@Test
	@DisplayName("파일이 없으면 오류 없이 건너뛴다")
	void skipsMissingFile() {
		saver.save(dir, 11L, ROLES, Set.of());
		assertThat(saved).isEmpty();
	}

	@Test
	@DisplayName("파일이 있는데 읽을 수 없으면 어떤 파일인지 알린다")
	void rejectsBrokenFile() {
		assertThatThrownBy(() -> save(owner("3", "role1#21", "SOMETHING_NEW"))).isInstanceOf(ResultSaveException.class)
				.hasMessageContaining("resource-owners.json");
	}
}
