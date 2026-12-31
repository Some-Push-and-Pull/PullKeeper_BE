package com.pullkeeper.view.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.pullkeeper.view.entity.ScreenEdge;
import com.pullkeeper.view.repository.ScreenEdgeRepository;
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

/** 더미 결과 파일로 화면 이동 저장만 확인 (3.5.3) */
class ScreenEdgeSaverTest {

	private static final RunRoles ROLES = new RunRoles(Map.of("roles", List.of(
			Map.of("roleId", 1, "rankLevel", 1, "isAnonymous", false,
					"accounts", List.of(Map.of("accountId", 21), Map.of("accountId", 22), Map.of("accountId", 23))),
			Map.of("roleId", 2, "isAnonymous", true, "accounts", List.of()))));
	private static final Map<String, Long> SCREENS = Map.of("/documents", 100L, "/documents/{id}", 101L, "/login", 102L);

	@TempDir Path dir;
	private final ScreenEdgeRepository repository = mock(ScreenEdgeRepository.class);
	private final List<ScreenEdge> saved = new ArrayList<>();
	private final ScreenEdgeSaver saver = new ScreenEdgeSaver(new EngineResultReader(JsonMapper.builder().build()), repository);

	@BeforeEach
	void setUp() {
		when(repository.saveAll(anyIterable())).thenAnswer(call -> {
			call.<Iterable<ScreenEdge>>getArgument(0).forEach(saved::add);
			return saved;
		});
	}

	private static String edge(String role, String from, String to, boolean menu, boolean redirect) {
		return """
				{"role":"%s","from":"%s","to":"%s","fromUrl":"http://sample.test/a","toUrl":"http://sample.test/b","text":"예시",
				 "viaGlobalMenu":%s,"isRedirect":%s}""".formatted(role, from, to, menu, redirect);
	}

	private void save(String... edges) throws Exception {
		Files.writeString(dir.resolve("screen-edges.json"), "[" + String.join(",", edges) + "]");
		saver.save(dir, 11L, ROLES, Set.of("role1#23"), SCREENS);
	}

	private List<String> rows() {
		return saved.stream().map(e -> e.getFromScreenId() + ">" + e.getToScreenId() + " " + e.getTargetRoleId() + " "
				+ e.isViaGlobalMenu() + " " + e.isRedirect()).toList();
	}

	@Test
	@DisplayName("경로 틀을 화면 번호로 바꾸고 메뉴와 리다이렉트 표시를 그대로 저장한다")
	void savesEdges() throws Exception {
		save(edge("role1#21", "/documents", "/documents/{id}", false, false),
				edge("role1#21", "/documents/{id}", "/documents", true, false),
				edge("anonymous", "/documents", "/login", false, true));
		assertThat(rows()).containsExactly("100>101 1 false false", "101>100 1 true false", "100>102 2 false true");
	}

	@Test
	@DisplayName("같은 역할의 두 계정이 남긴 같은 이동은 한 줄로 합치고, 표시가 다르면 따로 둔다")
	void mergesAccountsOfRole() throws Exception {
		save(edge("role1#21", "/documents", "/documents/{id}", false, false),
				edge("role1#22", "/documents", "/documents/{id}", false, false),
				edge("role1#22", "/documents", "/documents/{id}", true, false));
		assertThat(rows()).containsExactly("100>101 1 false false", "100>101 1 true false");
	}

	@Test
	@DisplayName("물음표 뒤를 떼고 화면을 찾으며, 같은 화면으로 가는 이동은 저장하지 않는다")
	void ignoresQuery() throws Exception {
		save(edge("role1#21", "/documents?page", "/documents/{id}?tab", false, false),
				edge("role1#21", "/documents", "/documents?page", false, false));
		assertThat(rows()).containsExactly("100>101 1 false false");
	}

	@Test
	@DisplayName("저장하지 않은 화면, 로그인에 실패한 계정, 도구가 가입한 계정, 실행 당시 없던 계정의 이동은 버린다")
	void skipsUnknown() throws Exception {
		save(edge("role1#21", "/documents", "/gone", false, false), edge("role1#21", "/gone", "/documents", false, false),
				edge("role1#23", "/documents", "/login", false, false), edge("disposable", "/documents", "/login", false, false),
				edge("role1#99", "/documents", "/login", false, false));
		assertThat(saved).isEmpty();
	}

	@Test
	@DisplayName("파일이 없으면 오류 없이 건너뛴다")
	void skipsMissingFile() {
		saver.save(dir, 11L, ROLES, Set.of(), SCREENS);
		assertThat(saved).isEmpty();
	}

	@Test
	@DisplayName("파일이 있는데 읽을 수 없으면 어떤 파일인지 알린다")
	void rejectsBrokenFile() throws Exception {
		Files.writeString(dir.resolve("screen-edges.json"), "[{");
		assertThatThrownBy(() -> saver.save(dir, 11L, ROLES, Set.of(), SCREENS)).isInstanceOf(ResultSaveException.class)
				.hasMessageContaining("screen-edges.json");
	}
}
