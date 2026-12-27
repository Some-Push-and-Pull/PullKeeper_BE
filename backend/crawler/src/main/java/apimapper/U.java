package apimapper;

import java.net.IDN;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** 브라우저와 같은 규칙(WHATWG)으로 주소를 다루는 작은 URL 클래스. java.net.URI 는 {}, 한글이 든 주소를 거부해서 따로 둔다. */
public final class U {
    public String scheme = "", host = "", hostname = "", pathname = "", search = "", hash = "";

    public static U of(String url) { return of(url, (U) null); }
    public static U of(String url, String base) { return of(url, base == null ? null : of(base)); }

    public static U of(String raw, U base) {
        String s = raw.strip().replaceAll("[\\t\\n\\r]", "");
        U u = new U();
        String frag = null, query = null;
        int h = s.indexOf('#');
        if (h >= 0) { frag = s.substring(h + 1); s = s.substring(0, h); }
        var m = java.util.regex.Pattern.compile("^([A-Za-z][A-Za-z0-9+.-]*):(.*)$", java.util.regex.Pattern.DOTALL).matcher(s);
        String rest;
        if (m.find()) {
            u.scheme = m.group(1).toLowerCase(Locale.ROOT);
            rest = m.group(2);
            if (!u.scheme.equals("http") && !u.scheme.equals("https")) { // about:blank, data: 등
                int q = rest.indexOf('?');
                u.pathname = q >= 0 ? rest.substring(0, q) : rest;
                u.search = q >= 0 ? rest.substring(q) : "";
                u.hash = frag == null || frag.isEmpty() ? "" : "#" + frag;
                return u;
            }
            rest = rest.replaceFirst("^[/\\\\]*", "//");
        } else {
            if (base == null) throw new IllegalArgumentException("Invalid URL: " + raw);
            u.scheme = base.scheme; rest = s;
        }
        int q = rest.indexOf('?');
        if (q >= 0) { query = rest.substring(q + 1); rest = rest.substring(0, q); }
        rest = rest.replace('\\', '/');
        String path;
        if (rest.startsWith("//")) {
            int sl = rest.indexOf('/', 2);
            String auth = sl < 0 ? rest.substring(2) : rest.substring(2, sl);
            path = sl < 0 ? "/" : rest.substring(sl);
            auth = auth.substring(auth.lastIndexOf('@') + 1).toLowerCase(Locale.ROOT);
            if (auth.isEmpty() || auth.matches(".*[\\s<>^|%{}].*")) throw new IllegalArgumentException("Invalid URL: " + raw);
            String port = "";
            int c = auth.lastIndexOf(':');
            if (c >= 0 && c > auth.lastIndexOf(']')) { port = auth.substring(c + 1); auth = auth.substring(0, c); }
            if (!port.matches("\\d*")) throw new IllegalArgumentException("Invalid URL: " + raw);
            try { if (!auth.startsWith("[")) auth = IDN.toASCII(auth); } catch (Exception e) { throw new IllegalArgumentException("Invalid URL: " + raw); }
            if (port.equals(u.scheme.equals("http") ? "80" : "443")) port = "";
            u.hostname = auth; u.host = port.isEmpty() ? auth : auth + ":" + port;
        } else {
            u.hostname = base.hostname; u.host = base.host;
            if (rest.isEmpty()) { path = base.pathname; if (query == null && !base.search.isEmpty()) query = base.search.substring(1); }
            else if (rest.startsWith("/")) path = rest;
            else path = base.pathname.substring(0, base.pathname.lastIndexOf('/') + 1) + rest;
        }
        u.pathname = enc(dots(path), " \"<>`{}^");
        u.search = query == null || query.isEmpty() ? "" : "?" + enc(query, " \"<>'");
        u.hash = frag == null || frag.isEmpty() ? "" : "#" + enc(frag, " \"<>`");
        return u;
    }

    private static String dots(String p) {
        String[] segs = p.split("/", -1);
        ArrayList<String> out = new ArrayList<>();
        for (int i = 1; i < segs.length; i++) {
            String s = segs[i]; boolean last = i == segs.length - 1;
            String d = s.replaceAll("(?i)%2e", ".");
            if (d.equals("..")) { if (!out.isEmpty()) out.remove(out.size() - 1); if (last) out.add(""); }
            else if (d.equals(".")) { if (last) out.add(""); }
            else out.add(s);
        }
        return "/" + String.join("/", out);
    }

    private static String enc(String s, String set) {
        StringBuilder b = new StringBuilder();
        for (byte x : s.getBytes(StandardCharsets.UTF_8)) {
            int c = x & 0xff;
            if (c <= 0x1f || c > 0x7e || set.indexOf(c) >= 0) b.append(String.format("%%%02X", c)); else b.append((char) c);
        }
        return b.toString();
    }

    public String origin() { return scheme + "://" + host; }
    public String href() { return host.isEmpty() ? scheme + ":" + pathname + search + hash : origin() + pathname + search + hash; }

    public List<String[]> params() { return params(search.isEmpty() ? "" : search.substring(1)); }
    public static List<String[]> params(String q) {
        List<String[]> out = new ArrayList<>();
        for (String p : q.split("&")) {
            if (p.isEmpty()) continue;
            int e = p.indexOf('=');
            out.add(new String[]{dec(e < 0 ? p : p.substring(0, e)), e < 0 ? "" : dec(p.substring(e + 1))});
        }
        return out;
    }
    private static String dec(String s) { try { return URLDecoder.decode(s, StandardCharsets.UTF_8); } catch (Exception e) { return s; } }

    /** decodeURIComponent: 잘못된 % 는 예외 */
    public static String decodeComponent(String s) { return URLDecoder.decode(s.replace("+", "%2B"), StandardCharsets.UTF_8); }
    /** encodeURIComponent */
    public static String encodeComponent(String s) {
        StringBuilder b = new StringBuilder();
        for (byte x : s.getBytes(StandardCharsets.UTF_8)) {
            int c = x & 0xff;
            if (c < 128 && (Character.isLetterOrDigit(c) || "-_.!~*'()".indexOf(c) >= 0)) b.append((char) c); else b.append(String.format("%%%02X", c));
        }
        return b.toString();
    }

    /** 자바 HTTP 클라이언트로 보낼 때: URI 가 거부하는 글자까지 인코딩 */
    public static URI uri(String url) {
        U u = of(url);
        String s = u.origin() + strict(u.pathname) + strict(u.search);
        return URI.create(s);
    }
    private static String strict(String s) {
        return enc(s, "|\\[]^{}`").replaceAll("%(?![0-9A-Fa-f]{2})", "%25");
    }
}
