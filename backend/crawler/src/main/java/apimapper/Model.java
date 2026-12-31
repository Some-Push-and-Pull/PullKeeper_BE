package apimapper;

import com.fasterxml.jackson.annotation.*;
import java.util.*;

/** 단계 사이에 주고받는 자료 (JSON 필드 이름은 Node 판과 같다 → 같은 채점기로 비교할 수 있다) */
public final class Model {
    public static class Exchange {
        public String role, page, action, method, url, resourceType, postData, resBody, blockReason;
        public Map<String, String> reqHeaders = Map.of(), resHeaders = Map.of();
        public int status; public Boolean held; public long ts;
        /** 브라우저가 적은 보낸 시각과 응답이 끝난 시각. 모르면 0. ts 는 엔진이 기록한 시각이라 순서가 바뀔 수 있다 */ @JsonIgnore public long sent, done;
        /** 걸린 시간(밀리초), 자르기 전 응답 크기(바이트), 본문을 잘랐는지. 응답이 없으면 적지 않는다 */ public Integer timeMs, resSizeBytes; public Boolean resTruncated;
        /** 엔진이 하던 동작. 다른 화면으로 넘어간 뒤에 나간 요청은 action 이 load 라서 폼의 응답을 찾을 때는 이 값을 본다 */ @JsonIgnore public String did;
        /** 진입 판정을 하려고 연 화면의 요청. 그 역할이 쓰는 API 로 세지 않는다 */ @JsonIgnore public boolean forced;
        boolean isHeld() { return Boolean.TRUE.equals(held); }
        /** 열려다 막은 화면 이동 */ boolean heldPage() { return isHeld() && "document".equals(resourceType) && "GET".equals(method); }
    }
    /** 제출한 폼 하나 (3.3.6). forms.json 한 줄. result 는 SENT(보냄), HELD(막음), FAILED(끝까지 실패), NOT_SENT(제출하지 못함) */
    public static class FormLog { public String role, page, form; public List<FormTry> attempts = new ArrayList<>(); public String result, /** FAILED 나 NOT_SENT 일 때만: VALIDATION, DUPLICATED, SERVER_ERROR, DISABLED, NO_REQUEST */ reason; }
    /** 제출 한 번: 넣은 값, 나간 요청, 응답 코드(응답이 없으면 0), 오류 메시지 */
    public static class FormTry { public Map<String, String> values = new LinkedHashMap<>(); public String method, url; public int status; public String message = ""; }
    /** 화면에서 찾은 누를 수 있는 요소 */
    public static class Item { public String sig, text = "", ctx = "", type = "", tpl; public boolean inHeader, hasInner, inForm, popup; public double y; public int tplN; }
    /** 크롤 중에는 누르지 않고 마지막 단계로 미뤄 둔 위험 버튼 */
    public static class Deferred {
        public String url, page, sig, text, ctx, kind; public double y; public boolean inHeader, selfDestroy; public Boolean learned; public Integer selIndex;
        public List<String> prelude = new ArrayList<>(), api;
    }
    public static class Opener { public String page, url; public List<String> sigs = List.of(), alts = List.of(); }
    public static class Write { final String method, url; final int status; Write(String m, String u, int s) { method = m; url = u; status = s; } }
    public static class Summary {
        public String role, reason, disposable; public boolean ok;
        public List<String> pagesVisited = List.of(), pwPages = List.of(), /** 열어 보니 없는 화면이라 캡처하지 않은 것 */ notFound = List.of();
        public List<Deferred> deferred = List.of(); public List<Opener> openers = List.of();
        public Map<String, String> screens = new LinkedHashMap<>();
        public int actions, apiCalls, relogins, retries, hoverHits, shellSkips, blockedFixes, fileHits, dryRuns, learnedDanger, revisits, held, writes, writeFails, seconds;
        public Integer selfDestroyClicked;
        // 진입 판정에 쓰고 03-crawls.json 에는 적지 않는 값
        /** 경로 틀 → 주소 → 연 결과 */ @JsonIgnore public Map<String, Map<String, ScreenAccess.Look>> looks = new LinkedHashMap<>();
        /** 화면 → 캡처한 시각 */ @JsonIgnore public Map<String, String> shotAt = new LinkedHashMap<>();
        /** 화면에서 읽은 링크와 눌러서 넘어간 이동 (3.5.3) */ @JsonIgnore public Set<Edges.Move> moves = new LinkedHashSet<>();
        /** 링크를 읽은 화면의 경로 틀 */ @JsonIgnore public Set<String> linkScreens = new HashSet<>();
        @JsonIgnore public Blank blank;
        /** 크롤을 시작하고 끝낸 시각, 걸린 한도(pages, actions, minutes)와 그때의 화면 (3.9.4) */ @JsonIgnore public long startedAt, endedAt; @JsonIgnore public String limit, limitPage;
        @JsonIgnore public List<Missing.Unvisited> unvisited = List.of(); @JsonIgnore public List<Missing.Unclicked> unclicked = new ArrayList<>();
    }
    /** 없는 주소를 연 화면의 모양 (3.1.5). status-404.json 한 줄 */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public static class Blank {
        public String role, arrivedUrl, text, structureHash; public int status;
        /** 비교에 쓰는 글자. 첫 화면을 대신 주거나 다른 곳으로 보내는 웹이면 null */ @JsonIgnore public Map<String, Integer> words;
    }
    /** 역할 하나와 화면 하나의 진입 결과 (3.7.4). screen-access.json 한 줄 */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public static class Access { public String role, template, url, access; public boolean isEstimated; public String reason, redirectTo; public List<String> blockedUrls = List.of(); public String capture, capturedAt; }
    /** 화면 이동 하나 (3.5.3). screen-edges.json 한 줄. from 과 to 는 경로 틀 */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public static class Edge { public String role, from, to, fromUrl, toUrl, text; public boolean viaGlobalMenu, isRedirect; }
    public static class Sample {
        public String role, page, action, url, method, postData, resBody, blockReason; public int status; public Long ts; public Integer timeMs, resSizeBytes; public Boolean resTruncated;
        public Map<String, String> reqHeaders, resHeaders; @JsonIgnore public Map<String, String> rawReqHeaders = Map.of();
    }
    public static class ByRole { public int count; public Map<String, Integer> statuses = new LinkedHashMap<>(); public Set<String> urls = new LinkedHashSet<>(); /** 자르기 전의 전체 주소. 비교에만 쓴다 */ @JsonIgnore public Set<String> allUrls = Set.of(); }
    public static class Endpoint {
        public String key, method, template, origin, bodyKind, /** FULL(요청과 응답), REQUEST_ONLY(막아서 요청만). VIEW-007 */ recordState; public boolean heldOnly, /** 화면이 부른 적 없고 주소를 짐작해 확인한 API. 화면 연결이 없다 */ probed;
        public Collection<String> query = new LinkedHashSet<>(), body = new LinkedHashSet<>(), headers = new LinkedHashSet<>(), responseKeys = new LinkedHashSet<>(), concreteUrls = new LinkedHashSet<>();
        public Map<String, Collection<String>> pages = new LinkedHashMap<>();
        public Map<String, ByRole> byRole = new LinkedHashMap<>();
        public List<Sample> samples = new ArrayList<>();
    }
    public static class Candidate { public String template, source, url, fillAs; public List<String> altUrls = List.of(); public Map<String, String> roleUrls = new LinkedHashMap<>(); public boolean dictionary, suffixed; }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    /** 역할 하나의 재호출 결과. 요청과 응답은 다시 부른 칸에만 있다. 탐침의 요청과 응답은 04-probe-exchanges.json 에 둔다 */
    public static class Cell {
        public Boolean observed, sameShapeAsOwner, differs; public String result, url; public Integer status, baseline;
        public Map<String, String> reqHeaders, resHeaders; public String postData, resBody; public Long ts; public Integer timeMs, resSizeBytes; public Boolean resTruncated;
    }
    public static class Tamper { public String role, header, value, result; public int status; }
    public static class Row { public String key, method, template, sampleUrl, sampleRole; public Map<String, Cell> roles = new LinkedHashMap<>(); public List<Tamper> tamper = new ArrayList<>(); public Boolean held, destructive, /** 같은 직급의 다른 계정이 본 주소를 다시 부른 줄. sampleRole 이 그 주소를 본 계정이다. 그 외에는 적지 않는다 */ peer; }
    public static class ProbeRow { public String template, source, url, /** 주소만 찾은 API 면 ADDRESS_ONLY */ recordState, /** 막아서 부르지 않은 이유 */ blockReason; public Map<String, Cell> roles = new LinkedHashMap<>(); public boolean exists; /** 401 이나 500번대만 와서 있는지 알 수 없음. 그 외에는 적지 않는다 */ public Boolean inconclusive; @JsonIgnore public List<Exchange> calls = Collections.synchronizedList(new ArrayList<>()); }
    public static class ReplayResult { public List<Row> results = new ArrayList<>(); public List<ProbeRow> probes = new ArrayList<>(); public String anyAuthRole; @JsonIgnore public List<Exchange> probeExchanges = new ArrayList<>(); }
    public static class Issue { public String severity, type, endpoint, role, url, detail; Issue() {} Issue(String s, String t, String e, String r, String u, String d) { severity = s; type = t; endpoint = e; role = r; url = u; detail = d; } }
    public static class PathCand { public String path, kind; public List<String> from = new ArrayList<>(); }
    public static class Discovered { public List<String> bundles = new ArrayList<>(), baseURLs = new ArrayList<>(); public List<PathCand> candidates = new ArrayList<>(); }
    public static class Katana { public boolean available; public List<String> urls = List.of(); public String error; }
    public static class DiscFile { public Discovered discovered = new Discovered(); public Katana katana = new Katana(); }
    public static class WellKnown { public String path, contentType, sample; public int status, size; }
    public static class Fp { public String target, server, poweredBy, type, strategy; public int status; public Map<String, String> securityHeaders = new LinkedHashMap<>(); public Map<String, Boolean> markers = new LinkedHashMap<>(); public List<String> scripts = new ArrayList<>(); public List<WellKnown> wellKnown = new ArrayList<>();
        public List<Tech> techStack = new ArrayList<>(); public List<VersionLeak> versionLeaks = new ArrayList<>(); /** 없는 API 주소의 응답. 보내지 못했으면 없다 */ public WellKnown errorPage;
        public List<ApiDoc> apiDocs = new ArrayList<>(); /** 문서에 적힌 API 주소. 02-discovered.json 의 후보로 넘긴다 */ @JsonIgnore public Set<String> docPaths = new LinkedHashSet<>();
        /** 첫 주소가 다른 주소로 넘어갔으면 도착한 주소 */ public String landed;
        /** siteProfile: 종류를 보고 고른 수집 설정, appliedProfile: 실제로 쓴 설정 */ public String siteProfile, siteProfileReason, appliedProfile; }
    /** 공개 API 문서 주소를 부른 결과 하나 (3.1.3). result: FOUND, RESTRICTED, UNKNOWN, GRAPHQL, NONE. endpointCount 는 FOUND 일 때만 있다 */
    public static class ApiDoc { public String path, result; public int status; public Integer endpointCount; }
    /** 역할 하나의 HAR 요청 수와 브라우저가 보낸 요청 수 (3.4.1) */
    public static class HarCheck { public String role; public int harCount, eventCount; public List<HarMiss> missing = new ArrayList<>(); }
    public static class HarMiss { public String method, url, resourceType, reason; }
    /** 식별한 기술 하나. kind: frontend, backend, webServer, buildTool */
    public static class Tech { public String kind, name; public List<String> evidence = new ArrayList<>(); }
    /** 헤더에 버전이 보임 (정보 노출 취약 후보) */
    public static class VersionLeak { public String header, value, where; }
}
