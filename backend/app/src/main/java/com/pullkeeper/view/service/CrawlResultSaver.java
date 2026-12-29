package com.pullkeeper.view.service;

import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.view.entity.CollectSource;
import com.pullkeeper.view.entity.Endpoint;
import com.pullkeeper.view.entity.EndpointParam;
import com.pullkeeper.view.entity.EndpointRoleAccess;
import com.pullkeeper.view.entity.EndpointSource;
import com.pullkeeper.view.entity.ParamLocation;
import com.pullkeeper.view.entity.Screen;
import com.pullkeeper.view.entity.ScreenAccess;
import com.pullkeeper.view.entity.ScreenRoleView;
import com.pullkeeper.view.entity.Suspicion;
import com.pullkeeper.view.repository.EndpointParamRepository;
import com.pullkeeper.view.repository.EndpointRepository;
import com.pullkeeper.view.repository.EndpointRoleAccessRepository;
import com.pullkeeper.view.repository.EndpointSourceRepository;
import com.pullkeeper.view.repository.ScreenRepository;
import com.pullkeeper.view.repository.ScreenRoleViewRepository;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** 엔진의 결과 파일을 테이블로 옮긴다 (2.4.3의 저장 부분, C.6의 표). 요청과 응답은 ExchangeSaver가 저장 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CrawlResultSaver {

	private final EngineResultReader reader;
	private final JsonMapper json;
	private final ScreenRepository screens;
	private final ScreenRoleViewRepository screenRoleViews;
	private final EndpointRepository endpoints;
	private final EndpointSourceRepository endpointSources;
	private final EndpointParamRepository endpointParams;
	private final EndpointRoleAccessRepository endpointRoleAccesses;
	private final ExchangeSaver exchangeSaver;

	/** 저장 전에 모으는 API 하나. replayed는 역할별 재호출 결과 */
	private record Found(String method, String host, String template, Set<CollectSource> sources, EndpointParams params,
			Set<RunRoles.Role> callers, Set<RunRoles.Role> succeeded, Map<RunRoles.Role, List<AccessJudge.Access>> replayed) {

		Found(String method, String origin, String template) {
			this(method, origin.replaceFirst("^[a-zA-Z]+://([^/?#]*).*$", "$1"), template,
					EnumSet.noneOf(CollectSource.class), new EndpointParams(), new HashSet<>(), new HashSet<>(), new HashMap<>());
		}
	}

	/**
	 * 엔진이 정상으로 끝나면 불린다. 결과 파일은 run.getResultDir()에 있다.
	 * 여기서 예외가 나면 모두 되돌리고 실행이 FAILED가 된다.
	 * 저장이 끝나면 부른 쪽이 상태를 DONE으로, 프로젝트의 currentCrawlRunId를 이 실행으로 함께 바꾼다.
	 */
	@Transactional
	public void save(CrawlRun run) {
		// TODO: 화면 진입 판정과 화면 이동 파일은 T12에서 추가
		Path dir = Path.of(run.getResultDir());
		EngineResult result = reader.read(dir);
		RunRoles roles = new RunRoles(run.getConfigSnapshotJson());
		Set<String> failedNames = new HashSet<>();
		Set<RunRoles.Role> failedRoles = new HashSet<>();
		Set<RunRoles.Role> loggedIn = new HashSet<>();
		for (EngineResult.Crawl crawl : result.crawls()) {
			boolean ok = Boolean.TRUE.equals(crawl.ok());
			if (!ok) {
				failedNames.add(crawl.role());
			}
			roles.find(crawl.role()).ifPresent(ok ? loggedIn::add : failedRoles::add);
		}
		// 같은 역할의 계정이 모두 실패해야 그 역할의 로그인 실패
		failedRoles.removeAll(loggedIn);

		Map<String, Long> screenIds = saveScreens(run.getId(), result, roles, failedRoles);
		List<Found> found = collect(result, roles, failedNames);
		Map<String, Long> endpointIds = saveEndpoints(run.getId(), found, roles, failedRoles);
		exchangeSaver.save(dir, result, roles, failedNames, screenIds, endpointIds);
		log.info("엔진 결과 저장 runId={} 화면={} API={} 역할={}", run.getId(), screenIds.size(), found.size(), roles.all().size());
	}

	private Map<String, Long> saveScreens(Long runId, EngineResult result, RunRoles roles, Set<RunRoles.Role> failedRoles) {
		Map<String, Map<RunRoles.Role, String>> captures = new LinkedHashMap<>();
		Map<String, Set<RunRoles.Role>> tried = new HashMap<>();
		for (EngineResult.Crawl crawl : result.crawls()) {
			for (String page : crawl.pagesVisited()) {
				String template = PathTemplates.screen(page);
				captures.computeIfAbsent(template, k -> new HashMap<>());
				roles.find(crawl.role()).ifPresent(role -> tried.computeIfAbsent(template, k -> new HashSet<>()).add(role));
			}
			crawl.screens().forEach((page, file) -> {
				Map<RunRoles.Role, String> byRole = captures.computeIfAbsent(PathTemplates.screen(page), k -> new HashMap<>());
				roles.find(crawl.role()).ifPresent(role -> byRole.putIfAbsent(role, checkInside(file)));
			});
		}
		List<Screen> saved = screens.saveAll(captures.keySet().stream().map(template -> Screen.builder()
				.crawlRunId(runId)
				.routeTemplate(template)
				.segmentCount(PathTemplates.segments(template).size())
				.sortKey(PathTemplates.sortKey(PathTemplates.segments(template)))
				.build()).toList());
		List<ScreenRoleView> views = new ArrayList<>();
		for (Screen screen : saved) {
			for (RunRoles.Role role : roles.all()) {
				String capture = captures.get(screen.getRouteTemplate()).get(role);
				// 접근 거부 화면도 사진이 있어 진입으로 볼 수 없음. T12에서 판정을 넣기 전까지 모두 미확인
				views.add(ScreenRoleView.builder()
						.screenId(screen.getId())
						.targetRoleId(role.id())
						.access(ScreenAccess.UNKNOWN)
						.unknownReason(capture != null ? "사진은 있지만 진입 여부를 아직 판정하지 않음" : failedRoles.contains(role) ? "로그인 실패"
								: tried.getOrDefault(screen.getRouteTemplate(), Set.of()).contains(role)
										? "열었지만 도착을 확인하지 못함" : "이 역할로 열지 않음")
						.captureFileKey(capture)
						.build());
			}
		}
		screenRoleViews.saveAll(views);
		return saved.stream().collect(Collectors.toMap(Screen::getRouteTemplate, Screen::getId));
	}

	/** 캡처 경로는 결과 폴더 안의 상대 경로만 저장. 나중에 파일을 내려줄 때 폴더 밖을 열지 못하게 함 */
	private static String checkInside(String file) {
		if (file.startsWith("/") || file.contains("\\") || file.contains(":") || List.of(file.split("/")).contains("..")) {
			throw new IllegalStateException("결과 폴더 밖의 캡처 경로");
		}
		return file;
	}

	private List<Found> collect(EngineResult result, RunRoles roles, Set<String> failedNames) {
		Map<String, Found> found = new LinkedHashMap<>();
		Set<String> confirmed = ProbeCalls.confirmed(result, roles, failedNames).keySet();
		for (EngineResult.Api api : result.apis()) {
			// 엔진이 주소를 짐작해 찾은 API도 목록에 들어 있음. 화면이 부른 것이 아니라 호출한 역할에서 제외
			boolean probed = Boolean.TRUE.equals(api.probed());
			if (probed && !confirmed.contains(api.key())) {
				continue;
			}
			Found f = new Found(api.method(), api.origin(), api.template());
			found.put(api.key(), f);
			f.sources().add(probed ? CollectSource.PROBE : CollectSource.BROWSER);
			f.params().addNames(ParamLocation.QUERY, api.query());
			f.params().addNames(ParamLocation.BODY, api.body());
			f.params().addNames(ParamLocation.HEADER, api.headers());
			f.params().addUrl(api.template(), "");
			api.samples().forEach(sample -> {
				f.params().addUrl(api.template(), sample.url());
				f.params().addBody(sample.postData(), json);
			});
			api.byRole().forEach((name, observed) -> {
				// 로그인에 실패한 계정이 로그인 화면에서 부른 API는 그 역할이 부른 것이 아님
				if (!probed && !failedNames.contains(name)) {
					roles.find(name).ifPresent(role -> {
						f.callers().add(role);
						if (observed.statuses().keySet().stream().anyMatch(status -> status.matches("2\\d\\d"))) {
							f.succeeded().add(role);
						}
					});
				}
			});
		}
		for (EngineResult.Probe probe : result.replay().probes()) {
			if (!Boolean.TRUE.equals(probe.exists())) {
				continue;
			}
			probe.roles().forEach((name, cell) -> {
				String url = ProbeCalls.url(probe, cell);
				String key = ProbeCalls.key(url);
				if (confirmed.contains(key)) {
					Found f = found.computeIfAbsent(key, k -> new Found("GET", url, PathTemplates.fromUrl(url)));
					f.sources().add(CollectSource.PROBE);
					f.params().addUrl(f.template(), url);
					addReplayed(f, Map.of(name, cell), roles, failedNames);
				}
			});
		}
		for (EngineResult.Row row : result.replay().results()) {
			Found f = found.get(row.key());
			// 엔진이 마지막에 가짜 화면의 API로 보고 목록에서 뺀 것은 재호출 결과만 남아 있음
			if (f != null) {
				addReplayed(f, row.roles(), roles, failedNames);
			}
		}
		log.info("탐침 엔진이 있다고 적은 것={} JSON 응답으로 확인한 API={}",
				result.replay().probes().stream().filter(probe -> Boolean.TRUE.equals(probe.exists())).count(), confirmed.size());
		return List.copyOf(found.values());
	}

	/** 로그인에 실패한 계정은 비로그인으로 보낸 셈이라 결과에서 제외 */
	private static void addReplayed(Found f, Map<String, EngineResult.Cell> cells, RunRoles roles, Set<String> failedNames) {
		cells.forEach((name, cell) -> {
			if (!failedNames.contains(name)) {
				roles.find(name).ifPresent(role -> f.replayed().computeIfAbsent(role, k -> new ArrayList<>())
						.add(AccessJudge.convert(f.method() + " " + f.template(), cell.result())));
			}
		});
	}

	private Map<String, Long> saveEndpoints(Long runId, List<Found> found, RunRoles roles, Set<RunRoles.Role> failedRoles) {
		List<String> prefix = PathTemplates.commonPrefix(found.stream().map(Found::template).toList());
		List<Endpoint> saved = endpoints.saveAll(found.stream().map(f -> Endpoint.builder()
				.crawlRunId(runId)
				.method(f.method())
				.host(f.host())
				.pathTemplate(f.template())
				.folderPath(PathTemplates.folderPath(f.template(), prefix))
				.sortKey(PathTemplates.endpointSortKey(f.template(), prefix, f.method()))
				.verified(true)
				.build()).toList());
		List<EndpointSource> sources = new ArrayList<>();
		List<EndpointParam> params = new ArrayList<>();
		List<EndpointRoleAccess> accesses = new ArrayList<>();
		for (int i = 0; i < saved.size(); i++) {
			Long id = saved.get(i).getId();
			Found f = found.get(i);
			f.sources().forEach(source -> sources.add(EndpointSource.builder().endpointId(id).source(source).build()));
			f.params().all().forEach((key, param) -> params.add(EndpointParam.builder()
					.endpointId(id)
					.location(key.location())
					.name(key.name())
					.valueType(param.type())
					.required(key.location() == ParamLocation.PATH ? true : null)
					.exampleValue(param.example())
					.build()));
			for (RunRoles.Role role : roles.all()) {
				AccessJudge.Access access = AccessJudge.judge(failedRoles.contains(role), f.succeeded().contains(role),
						f.replayed().getOrDefault(role, List.of()));
				accesses.add(EndpointRoleAccess.builder()
						.endpointId(id)
						.targetRoleId(role.id())
						.result(access.result())
						.unknownReason(access.reason())
						.suspicion(AccessJudge.isSuspect(role, access, f.callers()) ? Suspicion.SUSPECT : Suspicion.NONE)
						.build());
			}
		}
		endpointSources.saveAll(sources);
		endpointParams.saveAll(params);
		endpointRoleAccesses.saveAll(accesses);
		return saved.stream().collect(Collectors.toMap(e -> e.getMethod() + " " + e.getPathTemplate(), Endpoint::getId));
	}
}
