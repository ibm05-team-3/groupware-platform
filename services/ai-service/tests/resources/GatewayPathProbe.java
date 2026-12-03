import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.web.server.util.matcher.PathPatternParserServerWebExchangeMatcher;

/** GP-103 점검: 실제 Gateway 의존성의 matcher로 기존/명시적 경로 규칙을 검증한다. */
public class GatewayPathProbe {
    static boolean matches(String pattern, String path) {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get(path).build());
        return new PathPatternParserServerWebExchangeMatcher(pattern).matches(exchange).block().isMatch();
    }

    public static void main(String[] args) {
        boolean existing = matches("*/internal/**", "/ai-service/internal/test");
        System.out.println("existing internal matcher = " + existing);
        if (!matches("/ai-service/internal/**", "/ai-service/internal/test")) throw new AssertionError("internal deny");
        if (!matches("/ai-service/mcp/**", "/ai-service/mcp/tools")) throw new AssertionError("MCP child deny");
        if (!matches("/ai-service/mcp", "/ai-service/mcp")) throw new AssertionError("MCP root deny");
        if (matches("/ai-service/mcp/**", "/ai-service/ai/chat")) throw new AssertionError("chat must not match MCP");
        System.out.println("ai-service explicit deny matchers = OK");
    }
}
