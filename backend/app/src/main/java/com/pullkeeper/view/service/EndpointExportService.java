package com.pullkeeper.view.service;

import static java.util.stream.Collectors.joining;
import static java.util.stream.Collectors.toMap;

import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.service.CrawlRunAccess;
import com.pullkeeper.project.entity.Project;
import com.pullkeeper.project.repository.ProjectRepository;
import com.pullkeeper.view.dto.EndpointListResponse.Access;
import com.pullkeeper.view.dto.EndpointListResponse.Item;
import com.pullkeeper.view.dto.ExportFile;
import com.pullkeeper.view.entity.CollectSource;
import com.pullkeeper.view.entity.Screen;
import com.pullkeeper.view.entity.ScreenLabel;
import com.pullkeeper.view.repository.ScreenLabelRepository;
import com.pullkeeper.view.repository.ScreenRepository;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.SpreadsheetVersion;
import org.apache.poi.ss.usermodel.BuiltinFormats;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 실행에서 찾은 모든 API를 엑셀 파일로 저장 (4.5.1). 요청 값과 응답은 넣지 않음 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class EndpointExportService {

	private static final int MAX_CELL = SpreadsheetVersion.EXCEL2007.getMaxTextLength();
	/** 글자 수 기준의 칸 너비 */
	private static final int METHOD_WIDTH = 10;
	private static final int ROLE_WIDTH = 26;
	private static final int TEXT_WIDTH = 50;

	private final CrawlRunAccess runAccess;
	private final ProjectRepository projects;
	private final EndpointListService endpointList;
	private final ScreenRepository screens;
	private final ScreenLabelRepository labels;

	public ExportFile export(Long runId, Long userId) {
		CrawlRun run = runAccess.requireDone(runId, userId);
		Project project = projects.findById(run.getProjectId()).orElseThrow();
		// 화면의 전체 API 목록(VIEW-007)과 같은 값, 같은 순서
		List<Item> endpoints = endpointList.list(runId, userId).endpoints();
		Map<Long, String> screenNames = screenNames(run);
		List<List<String>> rows = new ArrayList<>();
		rows.add(header(new RunRoles(run.getConfigSnapshotJson())));
		endpoints.forEach(endpoint -> rows.add(row(endpoint, screenNames)));
		return new ExportFile(ExportFile.name(project.getName(), "API목록", run.getStartedAt(), "xlsx"), write(rows));
	}

	/** 붙인 이름이 있으면 "문서 목록 (/documents)" */
	private Map<Long, String> screenNames(CrawlRun run) {
		Map<String, String> names = labels.findByProjectId(run.getProjectId()).stream()
				.collect(toMap(ScreenLabel::getRouteTemplate, ScreenLabel::getName));
		return screens.findByCrawlRunId(run.getId()).stream().collect(toMap(Screen::getId, screen -> {
			String path = ExportMask.path(screen.getRouteTemplate());
			String name = names.get(screen.getRouteTemplate());
			return name == null ? path : name + " (" + path + ")";
		}));
	}

	/** 역할 칸은 VIEW-007의 access와 같은 직급 순서 */
	private static List<String> header(RunRoles roles) {
		List<String> header = new ArrayList<>(List.of("메서드", "호스트", "주소"));
		roles.all().stream().sorted(Comparator.comparingInt(RunRoles.Role::level)).map(roles::displayName).forEach(header::add);
		header.addAll(List.of("부르는 화면", "수집 출처"));
		return header;
	}

	private static List<String> row(Item endpoint, Map<Long, String> screenNames) {
		List<String> row = new ArrayList<>(
				List.of(endpoint.method(), endpoint.host(), ExportMask.path(endpoint.pathTemplate())));
		endpoint.access().forEach(access -> row.add(accessText(access)));
		row.add(endpoint.screenIds().stream().map(screenNames::get).collect(joining(", ")));
		row.add(endpoint.sources().isEmpty() ? "출처 없음"
				: endpoint.sources().stream().map(EndpointExportService::sourceText).collect(joining(", ")));
		return row;
	}

	/** 모르는 권한을 빈칸이나 불가로 적으면 막힌 API로 잘못 알 수 있어 이유까지 적음 */
	static String accessText(Access access) {
		return switch (access.result()) {
			case ALLOWED -> "가능";
			case UNAUTHORIZED -> "불가 (401)";
			case FORBIDDEN -> "불가 (403)";
			case UNKNOWN -> access.unknownReason() == null ? "확인 필요" : "확인 필요 (" + switch (access.unknownReason()) {
				case NOT_SENT -> "보내지 않음";
				case BAD_VALUE -> "요청 값 문제";
				case NOT_FOUND -> "대상 없음";
				case SERVER_ERROR -> "서버 오류";
				case LOGIN_FAILED -> "로그인 실패";
			} + ")";
		};
	}

	private static String sourceText(CollectSource source) {
		return switch (source) {
			case BROWSER -> "화면";
			case PROBE -> "탐침";
			case API_DOC -> "공개 문서";
			case MANUAL -> "수동 기록";
			case KATANA -> "katana";
		};
	}

	private static byte[] write(List<List<String>> rows) {
		try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			// =로 시작하는 값도 수식으로 실행되지 않게 모든 칸을 글자로 저장
			CellStyle text = workbook.createCellStyle();
			text.setDataFormat((short) BuiltinFormats.getBuiltinFormat("@"));
			text.setQuotePrefixed(true);
			Sheet sheet = workbook.createSheet("API 목록");
			sheet.createFreezePane(0, 1);
			int columns = rows.get(0).size();
			for (int c = 0; c < columns; c++) {
				sheet.setColumnWidth(c, 256 * (c == 0 ? METHOD_WIDTH : c == 2 || c == columns - 2 ? TEXT_WIDTH : ROLE_WIDTH));
			}
			for (int r = 0; r < rows.size(); r++) {
				Row row = sheet.createRow(r);
				for (int c = 0; c < columns; c++) {
					Cell cell = row.createCell(c);
					cell.setCellStyle(text);
					cell.setCellValue(limit(rows.get(r).get(c)));
				}
			}
			workbook.write(out);
			return out.toByteArray();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** 엑셀은 한 칸에 32,767자까지만 저장 */
	private static String limit(String value) {
		return value.length() <= MAX_CELL ? value : value.substring(0, MAX_CELL - 1) + "…";
	}
}
