package plmux;

import io.javalin.http.ForbiddenResponse;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RequestGuardTest {

    private final RequestGuard guard = new RequestGuard("plmux.example.com");

    @Test
    void allowsLanHostNames() {
        for (String h : new String[]{"localhost:8080", "127.0.0.1:8080", "192.168.1.20", "[::1]:8080",
                "booth-pc:8080", "plmux.local", "PLMUX.Example.com", "app.localhost:5173", null, ""}) {
            assertTrue(guard.hostAllowed(h), h);
        }
    }

    @Test
    void rejectsOtherDomainNames() {
        // DNS リバインディングで攻撃者のドメインが自分の IP を指していても、Host ヘッダーは攻撃者のドメインのまま
        for (String h : new String[]{"evil.example:8080", "plmux.example.com.evil.example", "1.2.3.4.nip.io"}) {
            assertFalse(guard.hostAllowed(h), h);
        }
    }

    @Test
    void wildcardAllowsAnyHost() {
        assertTrue(new RequestGuard(" * ").hostAllowed("evil.example"));
    }

    @Test
    void comparesOriginWithHost() {
        assertTrue(RequestGuard.sameOrigin("http://localhost:8080", "localhost:8080"));
        assertTrue(RequestGuard.sameOrigin("http://plmux.local", "plmux.local:80"));
        assertTrue(RequestGuard.sameOrigin("https://plmux.example.com", "plmux.example.com"));
        assertTrue(RequestGuard.sameOrigin("http://[::1]:8080", "[::1]:8080"));
        assertFalse(RequestGuard.sameOrigin("https://evil.example", "localhost:8080"));
        assertFalse(RequestGuard.sameOrigin("http://localhost:5173", "localhost:8080"));
        assertFalse(RequestGuard.sameOrigin("null", "localhost:8080"));
        assertFalse(RequestGuard.sameOrigin("http://localhost:8080", null));
    }

    @Test
    void rejectsCrossOriginWritesOnly() {
        guard.check("GET", "localhost:8080", "https://evil.example");     // 読み取りは CORS が守る
        guard.check("POST", "localhost:8080", null);                       // curl など
        guard.check("PUT", "localhost:8080", "http://localhost:8080");
        assertThrows(ForbiddenResponse.class, () -> guard.check("POST", "localhost:8080", "https://evil.example"));
        assertThrows(ForbiddenResponse.class, () -> guard.check("DELETE", "localhost:8080", "https://evil.example"));
        assertThrows(ForbiddenResponse.class, () -> guard.check("GET", "evil.example:8080", null));
    }

    @Test
    void neutralizesCsvFormulas() {
        assertEquals("'=HYPERLINK(\"x\")", Main.csv("=HYPERLINK(\"x\")").replace("\"\"", "\"").replaceAll("^\"|\"$", ""));
        assertEquals("'+1", Main.csv("+1"));
        assertEquals("'-Remix", Main.csv("-Remix"));
        assertEquals("'@foo", Main.csv("@foo"));
        assertEquals("Daft Punk", Main.csv("Daft Punk"));
        assertEquals("\"a, b\"", Main.csv("a, b"));
        assertEquals("", Main.csv(null));
    }
}
