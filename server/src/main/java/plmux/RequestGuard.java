package plmux;

import io.javalin.http.Context;
import io.javalin.http.ForbiddenResponse;

import java.net.URI;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * GUI と API には認証がないので、ほかのサイトを開いているブラウザから操作されないようにする。
 *
 * <ul>
 *   <li>DNS リバインディング対策: Host ヘッダーが IP アドレス、localhost、ドットのない名前、.local の名前、
 *       または {@code PLMUX_ALLOWED_HOSTS} に挙げた名前のときだけ受け付ける。</li>
 *   <li>CSRF / Cross-Site WebSocket Hijacking 対策: 状態を変えるリクエストと WebSocket の接続は、
 *       Origin ヘッダーがあればその Host と一致するときだけ受け付ける (curl など Origin のないクライアントは通す)。</li>
 * </ul>
 */
public final class RequestGuard {
    private static final Pattern IPV4 = Pattern.compile("\\d{1,3}(\\.\\d{1,3}){3}");
    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS");

    private final boolean allowAnyHost;
    private final Set<String> allowedHosts;

    /** @param allowedHosts {@code PLMUX_ALLOWED_HOSTS} の値 (カンマ区切り)。{@code *} ならどの Host でも受け付ける */
    public RequestGuard(String allowedHosts) {
        Set<String> hosts = Arrays.stream((allowedHosts == null ? "" : allowedHosts).split(","))
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
        this.allowAnyHost = hosts.contains("*");
        this.allowedHosts = hosts;
    }

    /** HTTP リクエストの前に呼ぶ。 */
    public void checkHttp(Context ctx) {
        check(ctx.method().name(), ctx.header("Host"), ctx.header("Origin"));
    }

    /** WebSocket へのアップグレードの前に呼ぶ。読み取りだけでも、ほかのサイトからは接続させない。 */
    public void checkWebSocket(Context ctx) {
        check("POST", ctx.header("Host"), ctx.header("Origin"));
    }

    void check(String method, String host, String origin) {
        if (!hostAllowed(host)) {
            throw new ForbiddenResponse("Host not allowed; add it to PLMUX_ALLOWED_HOSTS");
        }
        if (!SAFE_METHODS.contains(method) && origin != null && !sameOrigin(origin, host)) {
            throw new ForbiddenResponse("Cross-origin request rejected");
        }
    }

    boolean hostAllowed(String hostHeader) {
        if (allowAnyHost || hostHeader == null || hostHeader.isBlank()) return true;
        String name = hostName(hostHeader);
        if (name.isEmpty()) return false;
        if (name.startsWith("[") || IPV4.matcher(name).matches()) return true;  // IP アドレスはリバインディングできない
        if (name.equals("localhost") || name.endsWith(".localhost")) return true;
        if (!name.contains(".") || name.endsWith(".local")) return true;  // LAN 内の名前 (mDNS / 検索ドメイン)
        return allowedHosts.contains(name);
    }

    /** Origin (scheme://host[:port]) と Host ヘッダー (host[:port]) が同じ相手を指すか。 */
    static boolean sameOrigin(String origin, String hostHeader) {
        if (hostHeader == null) return false;
        URI uri;
        try {
            uri = URI.create(origin);
        } catch (IllegalArgumentException e) {
            return false;
        }
        if (uri.getScheme() == null || uri.getHost() == null) return false;  // "null" など
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        int defaultPort = scheme.equals("https") ? 443 : 80;
        int originPort = uri.getPort() == -1 ? defaultPort : uri.getPort();
        String originHost = uri.getHost().toLowerCase(Locale.ROOT);

        String name = hostName(hostHeader);
        int hostPort = hostPort(hostHeader, defaultPort);
        return originHost.equals(name) && originPort == hostPort;
    }

    /** Host ヘッダーから名前の部分を取り出す (IPv6 は角かっこ付きのまま)。 */
    static String hostName(String hostHeader) {
        String h = hostHeader.trim().toLowerCase(Locale.ROOT);
        if (h.startsWith("[")) {
            int end = h.indexOf(']');
            return end < 0 ? "" : h.substring(0, end + 1);
        }
        int colon = h.lastIndexOf(':');
        return colon < 0 ? h : h.substring(0, colon);
    }

    private static int hostPort(String hostHeader, int defaultPort) {
        String h = hostHeader.trim();
        int colon = h.lastIndexOf(':');
        if (colon < 0 || colon < h.lastIndexOf(']')) return defaultPort;
        try {
            return Integer.parseInt(h.substring(colon + 1));
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
