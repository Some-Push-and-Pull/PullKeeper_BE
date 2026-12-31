package apimapper;

import static apimapper.Util.*;

import com.microsoft.playwright.Page;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/** 대상이 429, 503 으로 막으면 요청 간격을 늘린다 (3.8.3). 간격은 호스트마다 하나이고 모든 역할이 함께 쓴다 */
final class Throttle {
    private Throttle() {}
    static final int RETRIES = 3, EASE = 20; private static final long FIRST = 1000, MAX = 30000, MAX_AFTER = 60000, GAP = 1000, MIN_GAP = 100; private static final int FAKES = 30;

    static final class Host {
        public String host; public int count429, count503, retries; public Collection<String> gaveUp = List.of(); public long maxDelayMs, waitedMs; public boolean simulated;
        /** back: 이어서 막힐 때 두 배씩 느는 기다림. 한 번 성공하면 처음부터. gap: 막힌 뒤 요청 사이 간격 */ private long back, gap, until, slot; private int good, sent, fakes; private final Object turn = new Object();
        private final Map<String, Integer> tries = new HashMap<>(); private final Map<String, String> left = new LinkedHashMap<>();
    }
    private static final Map<String, Host> HOSTS = new ConcurrentHashMap<>();
    private static volatile int fake;

    /** 대상 웹이 한 번이라도 답했는지. 오류 응답도 켜져 있는 것으로 본다 */
    static volatile boolean answered;
    static void begin(Cfg cfg) { HOSTS.clear(); answered = false; fake = cfg.replay.simulate429; if (fake > 0) log("[throttle] 429 를 흉내 냅니다: 조회 요청 " + fake + "번에 한 번, 모두 " + FAKES + "번까지"); }
    static boolean limited(int status) { return status == 429 || status == 503; }
    private static Host of(String url) { String h = U.of(url).host; return HOSTS.computeIfAbsent(h, k -> { Host x = new Host(); x.host = k; return x; }); }
    private static String key(String m, String url) { U u = U.of(url); return m + " " + u.origin() + u.pathname; }

    /** 속도 제한이 없는 대상에서 시험할 때, 이 요청을 서버로 보내지 않고 429 로 답할 차례인가 */
    static boolean fake(String m, String url) {
        if (fake <= 0 || !READ.contains(m)) return false;
        Host h = of(url); synchronized (h) { if (h.fakes >= FAKES || ++h.sent % fake != 0) return false; h.fakes++; h.simulated = true; return true; }
    }
    /** 막힌 응답. 막힌 동안 함께 돌아온 응답은 간격을 또 늘리지 않는다. 계속 503 만 주는 주소는 세기만 한다. 다시 해 볼 것이면 true */
    static boolean blocked(String who, String m, String url, int status, String after) {
        Host h = of(url); String k = key(m, url); long now = System.currentTimeMillis();
        synchronized (h) {
            if (status == 429) h.count429++; else h.count503++;
            h.good = 0; h.left.put(who + " " + k, k);
            int n = h.tries.merge(k, 1, Integer::sum); boolean dead = n > RETRIES + 1;
            if (dead && status == 503) return false;
            long ra = after(after, now), wait;
            if (now >= h.until) { h.back = h.back == 0 ? FIRST : Math.min(MAX, h.back * 2); h.gap = h.gap == 0 ? MIN_GAP : Math.min(GAP, h.gap * 2); }
            wait = ra >= 0 ? Math.min(MAX_AFTER, ra) : h.back;
            if (now + wait > h.until) { h.until = now + wait; log("[throttle] " + h.host + " 가 " + status + " 로 막음 → " + wait + "ms 기다림: " + cut(k, 100)); }
            h.maxDelayMs = Math.max(h.maxDelayMs, wait);
            return READ.contains(m) && n <= RETRIES;
        }
    }
    /** 막히지 않은 응답. 20번 이어지면 간격을 절반으로 줄인다 */
    static void passed(String who, String m, String url) {
        Host h = HOSTS.get(U.of(url).host); if (h == null) return;
        synchronized (h) {
            String k = key(m, url); h.tries.remove(k); if (READ.contains(m)) h.left.remove(who + " " + k); // 막힌 저장 요청은 뒤에 성공해도 막힌 기록을 남긴다
            h.back = 0; if (h.gap > 0 && ++h.good >= EASE) { h.good = 0; h.gap = h.gap / 2 < MIN_GAP ? 0 : h.gap / 2; }
        }
    }
    static void retried(String url) { Host h = of(url); synchronized (h) { h.retries++; } }
    /** 막힌 시간이 지날 때까지 기다리고, 기다린 시간을 돌려준다. 그동안에도 status.json 을 고쳐 쓴다. 브라우저를 쓰는 스레드는 page 를 준다. 그냥 자면 밀린 응답을 처리하다 멈춘다 */
    static long hold(String url, Page page) {
        Host h = isHttp(url) ? HOSTS.get(U.of(url).host) : null; if (h == null) return 0;
        long t0 = System.currentTimeMillis(), end = until(h), beat = 0; // 기다리는 동안 또 막혀도 이번 기다림은 늘리지 않는다
        for (long left; (left = end - System.currentTimeMillis()) > 0; rest(page, (int) Math.min(left, 500)))
            if (System.currentTimeMillis() - beat > 5000) { beat = System.currentTimeMillis(); Progress.put("throttle", Map.of("host", h.host, "waitMs", left)); }
        long d = System.currentTimeMillis() - t0;
        if (beat > 0) synchronized (h) { h.waitedMs += d; }
        return beat > 0 ? d : 0;
    }
    private static void rest(Page page, int ms) { if (page == null) nap(ms); else sleep(page, ms); }
    private static long until(Host h) { synchronized (h) { return h.until; } }
    /** 간격이 늘어난 동안 브라우저 없이 보내는 요청 사이를 띄운다 */
    private static void space(String url) {
        Host h = isHttp(url) ? HOSTS.get(U.of(url).host) : null; if (h == null) return;
        long wait; synchronized (h) { if (h.gap == 0) return; long now = System.currentTimeMillis(), at = Math.max(now, h.slot); h.slot = at + h.gap; wait = at - now; }
        nap((int) wait);
    }
    /** 브라우저 없이 보내는 요청. 조회만 3번까지 다시 보낸다 */
    static Res send(String m, String url, Supplier<Res> go) {
        if (!isHttp(url)) return go.get();
        for (int n = 0; ; n++) {
            hold(url, null); Host h = of(url); Res r; boolean slow; synchronized (h) { slow = h.gap > 0; }
            if (fake(m, url)) r = new Res(429, Map.of(), "");
            else if (slow) synchronized (h.turn) { hold(url, null); space(url); r = go.get(); }
            else r = go.get();
            if (!limited(r.status())) { if (r.status() > 0) passed("", m, url); return r; }
            if (!blocked("", m, url, r.status(), r.h("retry-after")) || n >= RETRIES) return r;
            retried(url);
        }
    }
    /** Retry-After 를 밀리초로. 초나 날짜로 온다. 없거나 읽을 수 없으면 -1 */
    static long after(String v, long now) {
        if (v == null) return -1;
        if (v.trim().matches("\\d{1,9}")) return Long.parseLong(v.trim()) * 1000;
        return or(() -> Math.max(0, ZonedDateTime.parse(v.trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() - now), -1L);
    }
    static List<Host> rows() {
        List<Host> o = new ArrayList<>();
        for (Host h : HOSTS.values()) synchronized (h) { if (h.count429 + h.count503 > 0) { h.gaveUp = new LinkedHashSet<>(h.left.values()); o.add(h); } }
        o.sort(Comparator.comparing(h -> h.host)); return o;
    }
}
