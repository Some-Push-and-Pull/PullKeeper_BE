package com.pullkeeper.view.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.crawl.CrawlErrorCode;
import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.service.CrawlRunAccess;
import com.pullkeeper.project.entity.Project;
import com.pullkeeper.project.repository.ProjectRepository;
import com.pullkeeper.view.dto.EndpointListResponse;
import com.pullkeeper.view.dto.EndpointListResponse.Access;
import com.pullkeeper.view.dto.EndpointListResponse.Item;
import com.pullkeeper.view.dto.EndpointListResponse.RecordState;
import com.pullkeeper.view.entity.AccessResult;
import com.pullkeeper.view.entity.CollectSource;
import com.pullkeeper.view.entity.Screen;
import com.pullkeeper.view.entity.ScreenLabel;
import com.pullkeeper.view.entity.Suspicion;
import com.pullkeeper.view.entity.UnknownReason;
import com.pullkeeper.view.repository.ScreenLabelRepository;
import com.pullkeeper.view.repository.ScreenRepository;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.LongStream;
import java.util.stream.StreamSupport;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** 스프링과 DB 없이 엑셀 파일의 줄, 칸, 글자만 확인 (4.5.1). 값은 모두 더미 */
class EndpointExportServiceTest {

	private static final Long RUN = 11L;
	private static final Long ME = 1L;

	private final CrawlRunAccess runAccess = mock(CrawlRunAccess.class);
	private final ProjectRepository projects = mock(ProjectRepository.class);
	private final EndpointListService endpointList = mock(EndpointListService.class);
	private final ScreenRepository screens = mock(ScreenRepository.class);
	private final ScreenLabelRepository labels = mock(ScreenLabelRepository.class);
	private final EndpointExportService service =
			new EndpointExportService(runAccess, projects, endpointList, screens, labels);

	@BeforeEach
	void setUp() {
		when(runAccess.requireDone(RUN, ME)).thenReturn(CrawlRun.builder().id(RUN).projectId(3L)
				.startedAt(ZonedDateTime.of(2026, 12, 28, 10, 0, 0, 0, ZoneId.of("Asia/Seoul"))
						.withZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime())
				.configSnapshotJson(Map.of("roles", List.of(
						Map.of("roleId", 8, "displayName", "비로그인", "isAnonymous", true, "accounts", List.of()),
						Map.of("roleId", 6, "rankLevel", 1, "displayName", "관리자", "isAnonymous", false, "accounts", List.of()))))
				.build());
		when(projects.findById(3L)).thenReturn(Optional.of(Project.builder().id(3L).name("PushMe 진단").build()));
		when(screens.findByCrawlRunId(RUN)).thenReturn(List.of(screen(31, "/documents"), screen(32, "/reset/eyJhbGciOi")));
		when(labels.findByProjectId(3L))
				.thenReturn(List.of(ScreenLabel.builder().routeTemplate("/documents").name("문서 목록").build()));
	}

	private static Screen screen(long id, String template) {
		return Screen.builder().id(id).routeTemplate(template).build();
	}

	private static Access access(AccessResult result, UnknownReason reason) {
		return new Access(6L, result, reason, Suspicion.NONE);
	}

	private static Item item(String path, List<Long> screenIds) {
		return new Item(1L, "GET", "a.test:8080", path, "/", path, false, RecordState.FULL,
				List.of(CollectSource.BROWSER, CollectSource.PROBE), List.of("secretParam"), screenIds,
				List.of(access(AccessResult.ALLOWED, null), access(AccessResult.UNKNOWN, UnknownReason.NOT_SENT)));
	}

	/** 저장한 파일을 다시 열어 읽음 */
	private XSSFSheet open(Item... items) throws IOException {
		when(endpointList.list(RUN, ME)).thenReturn(new EndpointListResponse(List.of(items)));
		return new XSSFWorkbook(new ByteArrayInputStream(service.export(RUN, ME).content())).getSheetAt(0);
	}

	private static List<String> texts(Row row) {
		return StreamSupport.stream(row.spliterator(), false).map(Cell::getStringCellValue).toList();
	}

	@Test
	@DisplayName("첫 줄은 고정한 칸 이름이고, 그 아래 줄 수와 순서가 API 목록과 같다")
	void writesRows() throws IOException {
		XSSFSheet sheet = open(item("/api/documents", List.of(31L, 32L)), item("/api/hidden", List.of()));
		assertThat(sheet.getLastRowNum()).isEqualTo(2);
		assertThat(sheet.getPaneInformation().getHorizontalSplitPosition()).isEqualTo((short) 1);
		assertThat(texts(sheet.getRow(0))).containsExactly("메서드", "호스트", "주소", "관리자", "비로그인", "부르는 화면", "수집 출처");
		assertThat(texts(sheet.getRow(1))).containsExactly("GET", "a.test:8080", "/api/documents", "가능",
				"확인 필요 (보내지 않음)", "문서 목록 (/documents), /reset/{가림}", "화면, 탐침");
		assertThat(texts(sheet.getRow(2))).containsExactly("GET", "a.test:8080", "/api/hidden", "가능",
				"확인 필요 (보내지 않음)", "", "화면, 탐침");
	}

	@Test
	@DisplayName("API가 하나도 없으면 첫 줄만 있다")
	void empty() throws IOException {
		assertThat(open().getLastRowNum()).isZero();
	}

	@ParameterizedTest
	@CsvSource({"ALLOWED,, 가능", "UNAUTHORIZED,, 불가 (401)", "FORBIDDEN,, 불가 (403)", "UNKNOWN,, 확인 필요",
			"UNKNOWN, NOT_SENT, 확인 필요 (보내지 않음)", "UNKNOWN, BAD_VALUE, 확인 필요 (요청 값 문제)",
			"UNKNOWN, NOT_FOUND, 확인 필요 (대상 없음)", "UNKNOWN, SERVER_ERROR, 확인 필요 (서버 오류)",
			"UNKNOWN, LOGIN_FAILED, 확인 필요 (로그인 실패)"})
	@DisplayName("역할 칸은 화면과 같은 말로 이유까지 적고 빈칸이 없다")
	void accessText(AccessResult result, UnknownReason reason, String expected) {
		assertThat(EndpointExportService.accessText(access(result, reason))).isEqualTo(expected);
	}

	@Test
	@DisplayName("=로 시작하는 값도 수식이 아니라 글자로 저장한다")
	void neverFormula() throws IOException {
		List<Cell> cells = new ArrayList<>();
		open(item("=1+1", List.of())).forEach(row -> row.forEach(cells::add));
		assertThat(cells).allSatisfy(cell -> {
			assertThat(cell.getCellType()).isEqualTo(CellType.STRING);
			assertThat(cell.getCellStyle().getQuotePrefixed()).isTrue();
			assertThat(cell.getCellStyle().getDataFormatString()).isEqualTo("@");
		});
		assertThat(cells).extracting(Cell::getStringCellValue).contains("=1+1");
	}

	@Test
	@DisplayName("주소에 든 토큰은 가리고, 요청 값의 이름은 넣지 않는다")
	void hidesTokens() throws IOException {
		XSSFSheet sheet = open(item("/reset/0123456789abcdef0123456789abcdef", List.of()));
		assertThat(texts(sheet.getRow(1))).contains("/reset/{가림}").doesNotContain("secretParam");
	}

	@Test
	@DisplayName("부르는 화면이 아주 많아도 파일을 만든다")
	void longCell() throws IOException {
		List<Long> ids = LongStream.range(100, 1100).boxed().toList();
		when(screens.findByCrawlRunId(RUN)).thenReturn(ids.stream().map(id -> screen(id, "/ab".repeat(17) + "/" + id)).toList());
		assertThat(open(item("/api/me", ids)).getRow(1).getCell(5).getStringCellValue()).hasSize(32767).endsWith("…");
	}

	@Test
	@DisplayName("파일 이름은 프로젝트 이름과 구조 파악을 시작한 한국 시각이다")
	void fileName() throws IOException {
		open();
		assertThat(service.export(RUN, ME).name()).isEqualTo("PushMe 진단_API목록_20261228_1000.xlsx");
	}

	@Test
	@DisplayName("남의 실행이면 아무것도 조회하지 않고 404를 그대로 알린다")
	void rejects() {
		when(runAccess.requireDone(RUN, 2L)).thenThrow(new BusinessException(CrawlErrorCode.RUN_NOT_FOUND, "runId=11"));
		assertThatThrownBy(() -> service.export(RUN, 2L)).isInstanceOfSatisfying(BusinessException.class,
				e -> assertThat(e.getErrorCode()).isEqualTo(CrawlErrorCode.RUN_NOT_FOUND));
		verifyNoInteractions(projects, endpointList, screens, labels);
	}
}
