import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpContext;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpPrincipal;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

final class LocalApi {
    record Response(int status, String body, String cookie) {}

    static Response call(String method, String path, Map<String, String> fields, String cookie) {
        String body = fields == null ? "" : fields.entrySet().stream()
            .map(entry -> URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8))
            .reduce((first, second) -> first + "&" + second).orElse("");
        Exchange exchange = new Exchange(method, path, body, cookie);
        try { Hacktype.handle(exchange); }
        catch (Exception error) { throw new IllegalStateException("Local request failed", error); }
        return new Response(exchange.status, exchange.output.toString(StandardCharsets.UTF_8), exchange.responseHeaders.getFirst("Set-Cookie"));
    }

    private static final class Exchange extends HttpExchange {
        final Headers requestHeaders = new Headers();
        final Headers responseHeaders = new Headers();
        final URI uri;
        final String method;
        final ByteArrayInputStream input;
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        int status;

        Exchange(String method, String path, String body, String cookie) {
            this.method = method;
            uri = URI.create(path);
            input = new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
            requestHeaders.set("Host", "localhost");
            if (cookie != null) requestHeaders.set("Cookie", cookie);
            if (method.equals("POST")) requestHeaders.set("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8");
        }

        public Headers getRequestHeaders() { return requestHeaders; }
        public Headers getResponseHeaders() { return responseHeaders; }
        public URI getRequestURI() { return uri; }
        public String getRequestMethod() { return method; }
        public HttpContext getHttpContext() { return null; }
        public void close() {}
        public InputStream getRequestBody() { return input; }
        public OutputStream getResponseBody() { return output; }
        public void sendResponseHeaders(int code, long length) { status = code; }
        public InetSocketAddress getRemoteAddress() { return new InetSocketAddress("127.0.0.1", 0); }
        public int getResponseCode() { return status; }
        public InetSocketAddress getLocalAddress() { return new InetSocketAddress("127.0.0.1", 0); }
        public String getProtocol() { return "HTTP/1.1"; }
        public Object getAttribute(String name) { return null; }
        public void setAttribute(String name, Object value) {}
        public void setStreams(InputStream input, OutputStream output) {}
        public HttpPrincipal getPrincipal() { return null; }
    }
}
