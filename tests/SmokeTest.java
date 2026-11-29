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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

public class SmokeTest {
    static class Exchange extends HttpExchange {
        final Headers requestHeaders = new Headers(), responseHeaders = new Headers();
        final URI uri;
        final String method;
        final ByteArrayInputStream input;
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        int status;
        Exchange(String method, String path, String body, String cookie) {
            this.method = method; this.uri = URI.create(path);
            this.input = new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
            requestHeaders.set("Host", "localhost:8080");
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
        public InetSocketAddress getRemoteAddress() { return new InetSocketAddress("127.0.0.1", 12345); }
        public int getResponseCode() { return status; }
        public InetSocketAddress getLocalAddress() { return new InetSocketAddress("127.0.0.1", 8080); }
        public String getProtocol() { return "HTTP/1.1"; }
        public Object getAttribute(String name) { return null; }
        public void setAttribute(String name, Object value) {}
        public void setStreams(InputStream input, OutputStream output) {}
        public HttpPrincipal getPrincipal() { return null; }
        String body() { return output.toString(StandardCharsets.UTF_8); }
    }
    static Exchange call(String method, String path, String body, String cookie) throws Exception {
        Exchange exchange = new Exchange(method, path, body, cookie);
        var handle = Hacktype.class.getDeclaredMethod("handle", HttpExchange.class);
        handle.setAccessible(true);
        handle.invoke(null, exchange);
        return exchange;
    }
    static String field(String json, String key) {
        var match = java.util.regex.Pattern.compile("\"" + key + "\":\"([^\"]*)\"").matcher(json);
        if (!match.find()) throw new AssertionError("Missing " + key + " in " + json);
        return match.group(1);
    }
    static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    static void checkNoAdjacentWords(String prompt) {
        String[] words = prompt.split(" ");
        for (int i = 1; i < words.length; i++) {
            String previous = words[i - 1].replaceAll("[,.?!]$", "");
            String current = words[i].replaceAll("[,.?!]$", "");
            check(!previous.equals(current), "adjacent repeated word: " + previous);
        }
    }
    public static void main(String[] args) throws Exception {
        Files.createDirectories(Path.of("data"));
        Process init = new ProcessBuilder("sqlite3", "data/hacktype.sqlite", "CREATE TABLE users(id INTEGER PRIMARY KEY,username TEXT NOT NULL UNIQUE COLLATE NOCASE,password_hash TEXT NOT NULL,created_at TEXT NOT NULL); CREATE TABLE results(id INTEGER PRIMARY KEY,user_id INTEGER NOT NULL,duration INTEGER NOT NULL,wpm REAL NOT NULL,accuracy REAL NOT NULL,correct_chars INTEGER NOT NULL,total_chars INTEGER NOT NULL,created_at TEXT NOT NULL);").inheritIO().start();
        check(init.waitFor() == 0, "database init failed");
        Hacktype.initialize();
        check(Hacktype.wordPoolSize() > 500, "word pool is too small");
        Exchange register = call("POST", "/api/register", "username=smoke_user&password=supersecret123", null);
        check(register.status == 200, "registration: " + register.body());
        String cookie = register.responseHeaders.getFirst("Set-Cookie").split(";", 2)[0];
        check(call("POST", "/api/start", "", cookie).status == 400, "missing start token should be rejected");
        check(call("POST", "/api/results", "typed=hello", cookie).status == 400, "missing result token should be rejected");
        Exchange practice = call("GET", "/api/challenge?duration=15&punctuation=1&numbers=1", "", cookie);
        String practiceText = Json.string(Json.object(Json.parse(practice.body())), "text");
        check(practice.status == 200 && practice.body().contains("(") && practice.body().matches(".*[0-9].*"), "practice options: " + practice.body());
        checkNoAdjacentWords(practiceText);
        String practiceToken = field(practice.body(), "token");
        check(call("POST", "/api/start", "token=" + practiceToken, cookie).status == 200, "practice start failed");
        Thread.sleep(1100);
        String mistyped = (practiceText.charAt(0) == 'x' ? "z" : "x") + practiceText.substring(1, 25);
        Exchange practiceResult = call("POST", "/api/results", "token=" + practiceToken + "&typed=" + java.net.URLEncoder.encode(mistyped, StandardCharsets.UTF_8), cookie);
        check(practiceResult.status == 200 && practiceResult.body().contains("\"ranked\":false"), "practice result: " + practiceResult.body());
        check(call("GET", "/api/leaderboard?duration=15", "", null).body().equals("[]"), "practice result entered leaderboard");
        check(call("GET", "/api/bests", "", cookie).body().equals("[]"), "practice result entered personal bests");
        check(call("GET", "/api/history?duration=15", "", cookie).body().contains("\"ranked\":0"), "practice result missing from history");
        Map<String, Object> coach = Json.object(Json.parse(call("GET", "/api/coach", "", cookie).body()));
        check(!Json.array(coach.get("keys")).isEmpty() && !Json.array(coach.get("words")).isEmpty(), "coach did not record mistakes");
        check(call("GET", "/api/coach/drill", "", cookie).status == 200, "targeted drill unavailable");
        Exchange challenge = call("GET", "/api/challenge?duration=15", "", cookie);
        check(challenge.status == 200 && challenge.body().contains("\"duration\":15"), "challenge: " + challenge.body());
        String token = field(challenge.body(), "token"), text = field(challenge.body(), "text");
        checkNoAdjacentWords(text);
        for (int i = 0; i < 8; i++) checkNoAdjacentWords(field(call("GET", "/api/challenge?duration=60", "", cookie).body(), "text"));
        Exchange start = call("POST", "/api/start", "token=" + token, cookie);
        check(start.status == 200, "start: " + start.body());
        Thread.sleep(1100);
        String typed = text.substring(0, 25);
        Exchange result = call("POST", "/api/results", "token=" + token + "&typed=" + java.net.URLEncoder.encode(typed, StandardCharsets.UTF_8), cookie);
        check(result.status == 200 && result.body().contains("\"saved\":true"), "result: " + result.body());
        Exchange board = call("GET", "/api/leaderboard?duration=15", "", null);
        check(board.status == 200 && board.body().contains("smoke_user"), "leaderboard: " + board.body());
        Exchange history = call("GET", "/api/history?duration=15", "", cookie);
        check(history.status == 200 && history.body().contains("\"duration\":15"), "history: " + history.body());
        Exchange bests = call("GET", "/api/bests", "", cookie);
        check(bests.status == 200 && bests.body().contains("\"duration\":15") && bests.body().contains("\"wpm\":"), "bests: " + bests.body());
        Exchange publicProfile = call("GET", "/api/users/profile?username=smoke_user&duration=15", "", null);
        check(publicProfile.status == 200, "public profile: " + publicProfile.body());
        Map<String, Object> profileData = Json.object(Json.parse(publicProfile.body()));
        double expectedAverage = (Json.decimal(Json.object(Json.parse(practiceResult.body())), "wpm") + Json.decimal(Json.object(Json.parse(result.body())), "wpm")) / 2;
        check(Math.abs(Json.decimal(profileData, "averageWpm") - expectedAverage) < 0.11, "average WPM: " + publicProfile.body());
        java.util.List<Object> profileHistory = Json.array(profileData.get("history"));
        check(Json.integer(profileData, "testsCompleted") == 2 && profileHistory.size() == 2, "profile history: " + publicProfile.body());
        check(Json.integer(Json.object(profileHistory.get(0)), "testNumber") == 2
            && Math.abs(Json.decimal(Json.object(profileHistory.get(0)), "averageWpm") - expectedAverage) < 0.11, "average graph point: " + publicProfile.body());
        check(Json.array(profileData.get("trend")).size() == 2, "15s trend missing tests");
        Exchange search = call("GET", "/api/users/search?q=smoke&duration=15", "", null);
        check(search.status == 200 && search.body().contains("smoke_user") && search.body().contains("\"averageWpm\":"), "user search failed");
        check(call("POST", "/api/me/about", "about=hello", null).status == 401, "guest edited about");
        check(call("POST", "/api/me/about", "about=typing+is+fun", cookie).status == 200, "about update failed");
        Map<String, Object> olderPage = Json.object(Json.parse(call("GET", "/api/users/profile?username=smoke_user&duration=15&offset=1", "", null).body()));
        check("typing is fun".equals(Json.string(olderPage, "about")) && Json.array(olderPage.get("history")).size() == 1, "public about or history paging failed");
        Exchange longChallenge = call("GET", "/api/challenge?duration=30", "", cookie);
        String longToken = field(longChallenge.body(), "token");
        String longText = field(longChallenge.body(), "text");
        check(call("POST", "/api/start", "token=" + longToken, cookie).status == 200, "30s start failed");
        Thread.sleep(1100);
        Exchange longResult = call("POST", "/api/results", "token=" + longToken + "&typed=" + java.net.URLEncoder.encode(longText.substring(0, 25), StandardCharsets.UTF_8), cookie);
        check(longResult.status == 200, "30s result failed");
        Map<String, Object> shortProfile = Json.object(Json.parse(call("GET", "/api/users/profile?username=smoke_user&duration=15", "", null).body()));
        Map<String, Object> longProfile = Json.object(Json.parse(call("GET", "/api/users/profile?username=smoke_user&duration=30", "", null).body()));
        Map<String, Object> emptyProfile = Json.object(Json.parse(call("GET", "/api/users/profile?username=smoke_user&duration=60", "", null).body()));
        check(Json.integer(shortProfile, "testsCompleted") == 2 && Json.integer(longProfile, "testsCompleted") == 1, "profile durations mixed");
        check(Json.integer(emptyProfile, "testsCompleted") == 0 && Json.array(emptyProfile.get("history")).isEmpty()
            && Json.array(emptyProfile.get("trend")).isEmpty(), "empty duration mixed with saved results");
        check(Math.abs(Json.decimal(longProfile, "averageWpm") - Json.decimal(Json.object(Json.parse(longResult.body())), "wpm")) < 0.11, "30s average incorrect");
        check(Json.array(longProfile.get("history")).size() == 1 && Json.integer(Json.object(Json.array(longProfile.get("history")).get(0)), "duration") == 30, "30s profile history mixed");
        check(Json.array(longProfile.get("trend")).size() == 1 && Json.array(shortProfile.get("trend")).size() == 2, "profile graphs mixed durations");
        check(Json.array(Json.parse(call("GET", "/api/history?duration=30", "", cookie).body())).size() == 1, "history durations mixed");
        Map<String, Object> longSearch = Json.object(Json.array(Json.parse(call("GET", "/api/users/search?q=smoke&duration=30", "", null).body())).get(0));
        check(Json.integer(longSearch, "testsCompleted") == 1, "search averages mixed durations");
        Map<String, Object> dailyBefore = Json.object(Json.parse(call("GET", "/api/daily", "", cookie).body()));
        check(dailyBefore.get("today") == null && Json.integer(dailyBefore, "streak") == 0, "daily should start empty");
        Exchange dailyOne = call("GET", "/api/daily/challenge", "", cookie);
        Exchange dailyTwo = call("GET", "/api/daily/challenge", "", cookie);
        Map<String, Object> firstDaily = Json.object(Json.parse(dailyOne.body()));
        Map<String, Object> secondDaily = Json.object(Json.parse(dailyTwo.body()));
        check(Json.string(firstDaily, "text").equals(Json.string(secondDaily, "text")), "daily prompt changed for same day");
        String dailyToken = Json.string(firstDaily, "token");
        check(call("POST", "/api/start", "token=" + dailyToken, cookie).status == 200, "daily start failed");
        Thread.sleep(1100);
        Exchange dailyResult = call("POST", "/api/results", "token=" + dailyToken + "&typed=" + java.net.URLEncoder.encode(Json.string(firstDaily, "text").substring(0, 25), StandardCharsets.UTF_8), cookie);
        check(dailyResult.status == 200 && dailyResult.body().contains("\"mode\":\"daily\""), "daily result failed: " + dailyResult.body());
        Map<String, Object> dailyAfter = Json.object(Json.parse(call("GET", "/api/daily", "", cookie).body()));
        check(dailyAfter.get("today") != null && Json.integer(dailyAfter, "streak") == 1 && Json.integer(dailyAfter, "bestStreak") == 1, "daily progress missing");
        check(!Json.array(dailyAfter.get("leaderboard")).isEmpty() && !Json.array(dailyAfter.get("seasonal")).isEmpty(), "daily rankings missing");
        check(call("GET", "/api/daily/challenge", "", cookie).status == 409, "second daily challenge allowed");
        String secondDailyToken = Json.string(secondDaily, "token");
        check(call("POST", "/api/start", "token=" + secondDailyToken, cookie).status == 200, "second daily token could not start");
        Thread.sleep(1100);
        check(call("POST", "/api/results", "token=" + secondDailyToken + "&typed=hello", cookie).status == 409, "second daily result allowed");
        String beforeCustom = call("GET", "/api/users/profile?username=smoke_user&duration=15", "", null).body();
        Exchange custom = call("GET", "/api/challenge?duration=15&custom=1", "", cookie);
        String customToken = field(custom.body(), "token");
        check(call("POST", "/api/start", "token=" + customToken, cookie).status == 200, "custom start failed");
        Thread.sleep(1100);
        Exchange customResult = call("POST", "/api/results", "token=" + customToken + "&typed=hello", cookie);
        check(customResult.status == 200 && customResult.body().contains("\"saved\":false")
            && customResult.body().contains("\"ranked\":false"), "custom result was saved or ranked");
        check(beforeCustom.equals(call("GET", "/api/users/profile?username=smoke_user&duration=15", "", null).body()),
            "custom practice changed the profile history, average, or graph");
        Exchange logout = call("POST", "/api/logout", "", cookie);
        check(logout.status == 200, "logout failed");
        Exchange login = call("POST", "/api/login", "username=smoke_user&password=supersecret123", null);
        check(login.status == 200, "login: " + login.body());
        System.out.println("PASS accounts, challenge, scoring, leaderboard, public profiles, average WPM, search, history paging, about, logout");
    }
}
