package apimapper;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.*;

/** 비밀번호 가리기 (3.4.4): 파일에 쓰기 직전에 값을 지우고 종류와 길이만 남긴다. 토큰과 쿠키는 가리지 않는다 */
final class Mask {
    private static final Set<String> STRONG = ConcurrentHashMap.newKeySet();
    private static final Map<String, Pattern> WEAK = new ConcurrentHashMap<>();
    private static final Map<String, Integer> LEN = new ConcurrentHashMap<>();
    private static final String NAME = "[\\w.\\[\\]-]*(?:password|passwd|pwd)(?:[_-]?(?:confirm(?:ation)?|check|again|repeat|new|current|old|re|hash))?\\d?\\]?";
    private static final Pattern HINT = Util.rx("passw|pwd");
    private static final Pattern JSON = Util.rx("(\"" + NAME + "\"\\s*:\\s*)(?:\"((?:[^\"\\\\]|\\\\.)*+)\"|(\\d+))");
    private static final Pattern FORM = Util.rx("((?:^|[?&#;\\s])" + NAME + "=)([^&\\s\"'<>;#]+)");
    private static final Pattern PART = Util.rx("(name=\"" + NAME + "\"[^\\r\\n]*(?:\\r?\\n[^\\r\\n]+)*\\r?\\n\\r?\\n)([^\\r\\n]+)");

    /** 등록한 비밀번호, 엔진이 새로 만들거나 바꾼 비밀번호 */
    static void add(String pw) {
        if (pw == null || pw.isBlank()) return;
        Set<String> forms = new LinkedHashSet<>();
        String enc = URLEncoder.encode(pw, StandardCharsets.UTF_8), json = pw.replace("\\", "\\\\").replace("\"", "\\\"");
        for (String f : List.of(pw, json, json.replace("/", "\\/"), Report.esc(pw), enc, enc.replace("+", "%20"), U.encodeComponent(pw), U.of("/?" + pw, "http://x").search.replaceFirst("\\?", ""))) { forms.add(f); forms.add(lowerHex(f)); }
        // 글자만 있거나 짧은 값은 다른 낱말의 일부일 수 있어 홀로 쓰인 자리만 가린다 (주소의 경로와 JSON 이름은 그대로)
        boolean strong = pw.length() >= 8 && !pw.matches("[A-Za-z]+|\\d+");
        for (String f : forms) {
            if (f.isEmpty()) continue;
            LEN.put(f, pw.length());
            if (strong) STRONG.add(f); else WEAK.put(f, Pattern.compile("(?<![\\p{Alnum}/_-])" + Pattern.quote(f) + "(?![\\p{Alnum}/_-]|\"\\s*:|=)"));
        }
    }
    private static String lowerHex(String s) { return Pattern.compile("%[0-9A-F]{2}").matcher(s).replaceAll(m -> m.group().toLowerCase(Locale.ROOT)); }
    static String tag(int len) { return "[가림:비밀번호:" + len + "]"; }

    /** 구조를 나타내는 값(역할 이름, 경로)과 로그: 확실한 비밀번호만 */
    static String text(String s) {
        if (s == null || s.isEmpty()) return s;
        List<String> l = new ArrayList<>(STRONG); l.sort(Comparator.comparingInt(x -> -x.length())); // 긴 것부터. 앞부분이 같은 비밀번호가 반만 가려지지 않게
        for (String f : l) if (s.contains(f)) s = s.replace(f, tag(LEN.get(f)));
        return fields(s);
    }
    /** 요청과 응답의 내용: 짧은 비밀번호까지 */
    static String content(String s) {
        s = text(s);
        if (s == null || s.isEmpty()) return s;
        for (var e : WEAK.entrySet()) if (s.contains(e.getKey())) s = e.getValue().matcher(s).replaceAll(Matcher.quoteReplacement(tag(LEN.get(e.getKey()))));
        return s;
    }
    private static String fields(String s) {
        if (!Util.has(HINT, s)) return s;
        s = JSON.matcher(s).replaceAll(m -> { String v = m.group(2) != null ? m.group(2) : m.group(3); return Matcher.quoteReplacement(v.isEmpty() || v.startsWith("[가림:") ? m.group() : m.group(1) + "\"" + tag(v.length()) + "\""); });
        s = FORM.matcher(s).replaceAll(m -> Matcher.quoteReplacement(m.group(2).startsWith("[가림:") ? m.group() : m.group(1) + tag(decoded(m.group(2)).length())));
        return PART.matcher(s).replaceAll(m -> Matcher.quoteReplacement(m.group(2).startsWith("[가림:") ? m.group() : m.group(1) + tag(m.group(2).length())));
    }
    private static String decoded(String s) { try { return U.decodeComponent(s.replace("+", " ")); } catch (RuntimeException e) { return s; } }
}
