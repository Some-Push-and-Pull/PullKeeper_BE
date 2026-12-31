package com.pullkeeper.view.service;

import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.view.entity.AccessResult;
import com.pullkeeper.view.entity.CollectSource;
import com.pullkeeper.view.entity.Endpoint;
import com.pullkeeper.view.entity.EndpointParam;
import com.pullkeeper.view.entity.EndpointRoleAccess;
import com.pullkeeper.view.entity.EndpointSource;
import com.pullkeeper.view.entity.Exchange;
import com.pullkeeper.view.entity.ExchangeKind;
import com.pullkeeper.view.entity.ParamLocation;
import com.pullkeeper.view.entity.Screen;
import com.pullkeeper.view.entity.ScreenRoleView;
import com.pullkeeper.view.entity.Suspicion;
import com.pullkeeper.view.repository.EndpointParamRepository;
import com.pullkeeper.view.repository.EndpointRepository;
import com.pullkeeper.view.repository.EndpointRoleAccessRepository;
import com.pullkeeper.view.repository.EndpointSourceRepository;
import com.pullkeeper.view.repository.ScreenRepository;
import com.pullkeeper.view.repository.ScreenRoleViewRepository;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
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
	private final ResourceOwnerSaver resourceOwnerSaver;
	private final ScreenEdgeSaver screenEdgeSaver;

	/** 계정 하나로 다시 부르거나 탐침으로 부른 결과. 근거 요청을 찾으려고 계정과 응답 코드를 함께 보관 */
	private record Replayed(Long accountId, Integer status, AccessJudge.Access access) {
	}

	/** 화면이 부른 요청 하나를 저장한 요청과 맞춰 보는 기준 */
	private record CrawledCall(Long accountId, String url, LocalDateTime recordedAt) {
	}

	/** 저장 전에 모으는 API 하나. replayed는 역할별 재호출 결과, denied는 200번대로 온 권한 거부 */
	private record Found(String method, String host, String template, Set<CollectSource> sources, EndpointParams params,
			Set<RunRoles.Role> callers, Set<RunRoles.Role> succeeded, Map<RunRoles.Role, List<Replayed>> replayed,
			Map<RunRoles.Role, Set<CrawledCall>> denied) {

		Found(String method, String origin, String template) {
			this(method, origin.replaceFirst("^[a-zA-Z]+://([^/?#]*).*$", "$1"), template,
					EnumSet.noneOf(CollectSource.class), new EndpointParams(), new HashSet<>(), new HashSet<>(), new HashMap<>(),
					new HashMap<>());
		}

		String key() {
			return method + " " + template;
		}
	}

	/**
	 * 엔진이 정상으로 끝나면 불린다. 결과 파일은 run.getResultDir()에 있다.
	 * 여기서 예외가 나면 모두 되돌리고 실행이 FAILED가 된다.
	 * 저장이 끝나면 부른 쪽이 상태를 DONE으로, 프로젝트의 currentCrawlRunId를 이 실행으로 함께 바꾼다.
	 */
	@Transactional
	public void save(CrawlRun run) {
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

		Map<String, Long> screenIds = saveScreens(run.getId(), result, roles, failedNames, failedRoles);
		List<Found> found = collect(result, roles, failedNames);
		Map<String, Long> endpointIds = saveEndpoints(run.getId(), found);
		List<Exchange> exchanges = exchangeSaver.save(dir, result, roles, failedNames, screenIds, endpointIds);
		saveAccesses(found, endpointIds, roles, failedRoles, exchanges);
		resourceOwnerSaver.save(dir, run.getId(), roles, failedNames);
		screenEdgeSaver.save(dir, run.getId(), roles, failedNames, screenIds);
		reader.readFingerprint(dir).ifPresent(f -> run.identifySite(f.siteType(), f.toTechStackJson()));
		log.info("엔진 결과 저장 runId={} 화면={} API={} 역할={}", run.getId(), screenIds.size(), found.size(), roles.all().size());
	}

	/** 화면 목록은 엔진이 판정한 화면. 03-crawls.json에는 모두 404인 화면도 남아 있어 쓰지 않음 (3.7.4) */
	private Map<String, Long> saveScreens(Long runId, EngineResult result, RunRoles roles, Set<String> failedNames,
			Set<RunRoles.Role> failedRoles) {
		Map<String, Map<RunRoles.Role, EngineResult.Entry>> entries = new LinkedHashMap<>();
		for (EngineResult.Entry entry : result.entries()) {
			Map<RunRoles.Role, EngineResult.Entry> byRole = entries.computeIfAbsent(PathTemplates.screen(entry.template()),
					k -> new HashMap<>());
			if (!failedNames.contains(entry.role())) {
				roles.find(entry.role()).ifPresent(role -> byRole.merge(role, entry, ScreenEntries::better));
			}
		}
		List<Screen> saved = screens.saveAll(entries.keySet().stream().map(template -> Screen.builder()
				.crawlRunId(runId)
				.routeTemplate(template)
				.segmentCount(PathTemplates.segments(template).size())
				.sortKey(PathTemplates.sortKey(PathTemplates.segments(template)))
				.build()).toList());
		List<ScreenRoleView> views = new ArrayList<>();
		for (Screen screen : saved) {
			for (RunRoles.Role role : roles.all()) {
				views.add(ScreenEntries.toView(screen.getId(), role, entries.get(screen.getRouteTemplate()).get(role),
						failedRoles.contains(role)));
			}
		}
		screenRoleViews.saveAll(views);
		return saved.stream().collect(Collectors.toMap(Screen::getRouteTemplate, Screen::getId));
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
		removeDenied(found, result, roles, failedNames);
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

	/** 200번대가 모두 권한 거부인 역할은 크롤 때의 성공에서 제외. 성공한 요청이 하나라도 있으면 유지 (3.7.3) */
	private void removeDenied(Map<String, Found> found, EngineResult result, RunRoles roles, Set<String> failedNames) {
		Map<Found, Set<RunRoles.Role>> answered = new IdentityHashMap<>();
		for (EngineResult.Call call : result.calls()) {
			if (!DeniedBody.isSuccessStatus(call.status()) || failedNames.contains(call.role())) {
				continue;
			}
			Found f = found.get(call.method().toUpperCase(Locale.ROOT) + " " + PathTemplates.fromUrl(call.url()));
			RunRoles.Role role = roles.find(call.role()).orElse(null);
			if (f == null || role == null) {
				continue;
			}
			if (DeniedBody.isDenied(call, json)) {
				f.denied().computeIfAbsent(role, k -> new HashSet<>())
						.add(new CrawledCall(roles.accountId(call.role()), call.url(), ExchangeSaver.recordedAt(call)));
			} else {
				answered.computeIfAbsent(f, k -> new HashSet<>()).add(role);
			}
		}
		found.values().forEach(f -> f.denied().keySet().stream()
				.filter(role -> !answered.getOrDefault(f, Set.of()).contains(role)).forEach(f.succeeded()::remove));
	}

	/** 로그인에 실패한 계정은 비로그인으로 보낸 셈이라 결과에서 제외 */
	private static void addReplayed(Found f, Map<String, EngineResult.Cell> cells, RunRoles roles, Set<String> failedNames) {
		cells.forEach((name, cell) -> {
			if (!failedNames.contains(name)) {
				roles.find(name).ifPresent(role -> f.replayed().computeIfAbsent(role, k -> new ArrayList<>())
						.add(new Replayed(roles.accountId(name), cell.status(), AccessJudge.convert(f.key(), cell.result()))));
			}
		});
	}

	private Map<String, Long> saveEndpoints(Long runId, List<Found> found) {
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
		}
		endpointSources.saveAll(sources);
		endpointParams.saveAll(params);
		return saved.stream().collect(Collectors.toMap(e -> e.getMethod() + " " + e.getPathTemplate(), Endpoint::getId));
	}

	/** 근거 요청의 번호가 필요해 요청과 응답을 저장한 뒤에 실행 */
	private void saveAccesses(List<Found> found, Map<String, Long> endpointIds, RunRoles roles, Set<RunRoles.Role> failedRoles,
			List<Exchange> exchanges) {
		Map<EndpointRoleAccess.Key, List<Exchange>> saved = exchanges.stream()
				.collect(Collectors.groupingBy(e -> new EndpointRoleAccess.Key(e.getEndpointId(), e.getTargetRoleId())));
		List<EndpointRoleAccess> accesses = new ArrayList<>();
		for (Found f : found) {
			Long id = endpointIds.get(f.key());
			for (RunRoles.Role role : roles.all()) {
				List<Replayed> replayed = f.replayed().getOrDefault(role, List.of());
				boolean succeeded = f.succeeded().contains(role);
				Set<CrawledCall> denied = f.denied().getOrDefault(role, Set.of());
				AccessJudge.Access access = AccessJudge.judge(failedRoles.contains(role), succeeded, !denied.isEmpty(),
						replayed.stream().map(Replayed::access).toList());
				accesses.add(EndpointRoleAccess.builder()
						.endpointId(id)
						.targetRoleId(role.id())
						.result(access.result())
						.unknownReason(access.reason())
						.exchangeId(evidence(access, succeeded, denied, replayed,
								saved.getOrDefault(new EndpointRoleAccess.Key(id, role.id()), List.of())))
						.suspicion(AccessJudge.isSuspect(role, access, f.callers()) ? Suspicion.SUSPECT : Suspicion.NONE)
						.build());
			}
		}
		endpointRoleAccesses.saveAll(accesses);
	}

	/** 판정의 근거가 된 요청 (3.7.3). 화면이 부른 요청, 판정과 결과가 같은 계정의 요청 순서. 저장한 것이 없으면 null */
	private static Long evidence(AccessJudge.Access access, boolean succeeded, Set<CrawledCall> denied, List<Replayed> replayed,
			List<Exchange> saved) {
		// 허용이면 성공한 요청, 차단이면 200번대로 거부한 요청
		boolean wantDenied = access.result() == AccessResult.FORBIDDEN;
		Stream<Exchange> crawled = saved.stream().filter(e -> (succeeded || wantDenied) && e.getKind() == ExchangeKind.CRAWLED
				&& DeniedBody.isSuccessStatus(e.getStatusCode())
				&& denied.contains(new CrawledCall(e.getTargetAccountId(), e.getUrl(), e.getRecordedAt())) == wantDenied);
		Stream<Exchange> called = replayed.stream().filter(r -> r.access().equals(access))
				.flatMap(r -> saved.stream().filter(e -> e.getKind() != ExchangeKind.CRAWLED && e.getStatusCode() != null
						&& e.getStatusCode().equals(r.status()) && Objects.equals(e.getTargetAccountId(), r.accountId())));
		return Stream.concat(crawled, called).map(Exchange::getId).findFirst().orElse(null);
	}
}
