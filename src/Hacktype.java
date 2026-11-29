import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Random;
import java.util.ArrayList;
import java.util.List;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public class Hacktype {
    private static final Path DB = Path.of("data/hacktype.sqlite");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Map<String, Session> SESSIONS = new ConcurrentHashMap<>();
    private static final Map<String, Challenge> CHALLENGES = new ConcurrentHashMap<>();
    private static final Map<String, String> CHALLENGE_MODES = new ConcurrentHashMap<>();
    private static final String[] WORDS = loadWords();

    private static String[] loadWords() {
        try (InputStream words = Hacktype.class.getResourceAsStream("/words.txt")) {
            if (words == null) throw new IllegalStateException("Bundled word list is missing");
            return new String(words.readAllBytes(), StandardCharsets.UTF_8).trim().split("\\s+");
        } catch (IOException exception) { throw new IllegalStateException("Unable to read word list", exception); }
    }

    static int wordPoolSize() { return WORDS.length; }

    record Session(long userId, String username, long expiresAt) {}
    record Challenge(String text, int duration, long issuedAt, long startedAt, long userId, boolean ranked) {}

    private static int duration(String value) {
        return "15".equals(value) ? 15 : "60".equals(value) ? 60 : 30;
    }

    private static String dailyPrompt(String day) {
        Random random = new Random(day.hashCode());
        StringBuilder prompt = new StringBuilder();
        int previous = -1;
        for (int i = 0; i < 65; i++) {
            int next;
            do { next = random.nextInt(WORDS.length); } while (next == previous);
            if (i > 0) prompt.append(' ');
            prompt.append(WORDS[next]);
            previous = next;
        }
        return prompt.toString();
    }

    private static int dailyStreak(String days, LocalDate today) {
        if (days.isBlank()) return 0;
        List<String> completed = Arrays.asList(days.split("\\R"));
        LocalDate expected = completed.contains(today.toString()) ? today : today.minusDays(1);
        int streak = 0;
        for (String day : completed) {
            if (!day.equals(expected.toString())) break;
            streak++;
            expected = expected.minusDays(1);
        }
        return streak;
    }

    private static int bestStreak(String days) {
        if (days.isBlank()) return 0;
        int best = 0, current = 0;
        LocalDate previous = null;
        for (String day : days.split("\\R")) {
            LocalDate date = LocalDate.parse(day);
            current = previous != null && date.equals(previous.minusDays(1)) ? current + 1 : 1;
            best = Math.max(best, current);
            previous = date;
        }
        return best;
    }

    public static void main(String[] args) throws Exception {
        initialize();

        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext("/", Hacktype::handle);
        server.setExecutor(Executors.newFixedThreadPool(12));
        server.start();
        System.out.println("Hacktype ready at http://localhost:" + port);
    }

    static void initialize() throws Exception {
        if (!Files.isExecutable(Path.of("/usr/bin/sqlite3")) && !commandExists("sqlite3")) {
            throw new IllegalStateException("sqlite3 command is required");
        }
        Files.createDirectories(DB.getParent());
        sql("PRAGMA journal_mode=WAL; CREATE TABLE IF NOT EXISTS users (id INTEGER PRIMARY KEY, username TEXT NOT NULL UNIQUE COLLATE NOCASE, password_hash TEXT NOT NULL, created_at TEXT NOT NULL, about TEXT NOT NULL DEFAULT ''); " +
            "CREATE TABLE IF NOT EXISTS results (id INTEGER PRIMARY KEY, user_id INTEGER NOT NULL REFERENCES users(id), duration INTEGER NOT NULL, wpm REAL NOT NULL, accuracy REAL NOT NULL, correct_chars INTEGER NOT NULL, total_chars INTEGER NOT NULL, created_at TEXT NOT NULL, ranked INTEGER NOT NULL DEFAULT 1);");
        if (sql("SELECT COUNT(*) FROM pragma_table_info('users') WHERE name='about';").trim().equals("0")) {
            sql("ALTER TABLE users ADD COLUMN about TEXT NOT NULL DEFAULT '';");
        }
        if (sql("SELECT COUNT(*) FROM pragma_table_info('results') WHERE name='ranked';").trim().equals("0")) {
            sql("ALTER TABLE results ADD COLUMN ranked INTEGER NOT NULL DEFAULT 1;");
        }
        if (sql("SELECT COUNT(*) FROM pragma_table_info('results') WHERE name='mode';").trim().equals("0")) {
            sql("ALTER TABLE results ADD COLUMN mode TEXT NOT NULL DEFAULT 'normal';");
        }
        sql("CREATE TABLE IF NOT EXISTS coach_errors (result_id INTEGER NOT NULL, user_id INTEGER NOT NULL, expected_key TEXT NOT NULL, word TEXT NOT NULL); " +
            "CREATE TABLE IF NOT EXISTS daily_results (user_id INTEGER NOT NULL, day TEXT NOT NULL, result_id INTEGER NOT NULL, PRIMARY KEY(user_id,day));");
    }

    private static boolean commandExists(String name) {
        try { return new ProcessBuilder("which", name).start().waitFor() == 0; }
        catch (Exception e) { return false; }
    }

    static void handle(HttpExchange x) throws IOException {
        try {
            String path = x.getRequestURI().getPath();
            if (path.startsWith("/api/")) {
                api(x, path);
            } else {
                staticFile(x, path);
            }
        } catch (Exception e) {
            e.printStackTrace();
            send(x, 500, "{\"error\":\"Server error\"}", "application/json; charset=utf-8");
        } finally { x.close(); }
    }

    private static void api(HttpExchange x, String path) throws Exception {
        String method = x.getRequestMethod();
        if (method.equals("POST")) {
            String origin = x.getRequestHeaders().getFirst("Origin");
            String host = x.getRequestHeaders().getFirst("Host");
            if (origin != null && (host == null || !origin.equals("http://" + host))) { error(x, 403, "Invalid origin"); return; }
        }
        Session session = currentSession(x);
        if (path.equals("/api/me") && method.equals("GET")) {
            sendJson(x, 200, session == null ? "{\"user\":null}" : "{\"user\":\"" + json(session.username) + "\"}");
        } else if (path.equals("/api/register") && method.equals("POST")) {
            credentials(x, true);
        } else if (path.equals("/api/login") && method.equals("POST")) {
            credentials(x, false);
        } else if (path.equals("/api/logout") && method.equals("POST")) {
            String token = cookie(x, "hacktype_session");
            if (token != null) SESSIONS.remove(token);
            x.getResponseHeaders().add("Set-Cookie", "hacktype_session=; HttpOnly; SameSite=Lax; Path=/; Max-Age=0");
            sendJson(x, 200, "{\"ok\":true}");
        } else if (path.equals("/api/coach") && method.equals("GET")) {
            if (session == null) { error(x, 401, "Login required"); return; }
            String keys = sql("SELECT json_group_array(json_object('key',expected_key,'errors',mistakes)) FROM (SELECT expected_key,COUNT(*) AS mistakes FROM coach_errors WHERE user_id=" + session.userId + " GROUP BY expected_key ORDER BY mistakes DESC,expected_key LIMIT 12);").trim();
            String words = sql("SELECT json_group_array(json_object('word',word,'errors',mistakes)) FROM (SELECT word,COUNT(*) AS mistakes FROM coach_errors WHERE user_id=" + session.userId + " AND word<>'' GROUP BY word ORDER BY mistakes DESC,word LIMIT 12);").trim();
            String summary = sql("SELECT json_object('tests',COUNT(*),'averageAccuracy',COALESCE(ROUND(AVG(accuracy),1),0)) FROM results WHERE user_id=" + session.userId + ";").trim();
            sendJson(x, 200, "{\"keys\":" + keys + ",\"words\":" + words + ",\"summary\":" + summary + "}");
        } else if (path.equals("/api/daily") && method.equals("GET")) {
            if (session == null) { error(x, 401, "Login required"); return; }
            String today = LocalDate.now().toString();
            String todayResult = sql("SELECT json_object('wpm',r.wpm,'accuracy',r.accuracy) FROM daily_results d JOIN results r ON r.id=d.result_id WHERE d.user_id=" + session.userId + " AND d.day=" + quote(today) + ";").trim();
            String days = sql("SELECT day FROM daily_results WHERE user_id=" + session.userId + " ORDER BY day DESC;").trim();
            int streak = dailyStreak(days, LocalDate.now());
            int completed = Integer.parseInt(sql("SELECT COUNT(*) FROM daily_results WHERE user_id=" + session.userId + ";").trim());
            String leaders = sql("SELECT json_group_array(json_object('username',username,'wpm',wpm,'accuracy',accuracy)) FROM (SELECT u.username,r.wpm,r.accuracy FROM daily_results d JOIN users u ON u.id=d.user_id JOIN results r ON r.id=d.result_id WHERE d.day=" + quote(today) + " ORDER BY r.wpm DESC,r.accuracy DESC LIMIT 20);").trim();
            String season = today.substring(0, 7);
            String seasonal = sql("SELECT json_group_array(json_object('username',username,'days',days,'averageWpm',average_wpm)) FROM (SELECT u.username,COUNT(*) AS days,ROUND(AVG(r.wpm),1) AS average_wpm FROM daily_results d JOIN users u ON u.id=d.user_id JOIN results r ON r.id=d.result_id WHERE substr(d.day,1,7)=" + quote(season) + " GROUP BY u.id ORDER BY days DESC,average_wpm DESC LIMIT 20);").trim();
            sendJson(x, 200, "{\"day\":\"" + today + "\",\"streak\":" + streak + ",\"bestStreak\":" + bestStreak(days) + ",\"completed\":" + completed + ",\"today\":" + (todayResult.isEmpty() ? "null" : todayResult) + ",\"leaderboard\":" + leaders + ",\"season\":\"" + season + "\",\"seasonal\":" + seasonal + "}");
        } else if (path.equals("/api/daily/challenge") && method.equals("GET")) {
            if (session == null) { error(x, 401, "Login required"); return; }
            String today = LocalDate.now().toString();
            if (!sql("SELECT result_id FROM daily_results WHERE user_id=" + session.userId + " AND day=" + quote(today) + ";").trim().isEmpty()) { error(x, 409, "Today's challenge is complete"); return; }
            String prompt = dailyPrompt(today);
            String token = token();
            CHALLENGES.put(token, new Challenge(prompt, 30, System.currentTimeMillis(), 0, session.userId, false));
            CHALLENGE_MODES.put(token, "daily:" + today);
            sendJson(x, 200, "{\"token\":\"" + token + "\",\"duration\":30,\"text\":\"" + json(prompt) + "\"}");
        } else if (path.equals("/api/coach/drill") && method.equals("GET")) {
            if (session == null) { error(x, 401, "Login required"); return; }
            String words = sql("SELECT word FROM coach_errors WHERE user_id=" + session.userId + " AND word<>'' GROUP BY word ORDER BY COUNT(*) DESC,word LIMIT 8;").trim();
            if (words.isEmpty()) { error(x, 409, "Complete a test with errors to unlock a drill"); return; }
            String[] focus = words.split("\\R");
            StringBuilder prompt = new StringBuilder();
            for (int i = 0; i < 48; i++) {
                if (i > 0) prompt.append(' ');
                prompt.append(i % 3 == 2 ? WORDS[RANDOM.nextInt(WORDS.length)] : focus[i % focus.length]);
            }
            String token = token();
            CHALLENGES.put(token, new Challenge(prompt.toString(), 30, System.currentTimeMillis(), 0, session.userId, false));
            CHALLENGE_MODES.put(token, "drill");
            sendJson(x, 200, "{\"token\":\"" + token + "\",\"duration\":30,\"text\":\"" + json(prompt.toString()) + "\"}");
        } else if (path.equals("/api/challenge") && method.equals("GET")) {
            Map<String, String> query = parse(x.getRequestURI().getRawQuery());
            int duration = duration(query.get("duration"));
            boolean punctuation = "1".equals(query.get("punctuation"));
            boolean numbers = "1".equals(query.get("numbers"));
            long now = System.currentTimeMillis();
            CHALLENGES.entrySet().removeIf(entry -> now - entry.getValue().issuedAt > TimeUnit.MINUTES.toMillis(10));
            StringBuilder prompt = new StringBuilder();
            int words = duration == 15 ? 45 : duration == 30 ? 75 : 120;
            int previousWord = -1;
            for (int i = 0; i < words; i++) {
                if (i > 0) prompt.append(' ');
                int wordIndex;
                do { wordIndex = RANDOM.nextInt(WORDS.length); } while (wordIndex == previousWord);
                previousWord = wordIndex;
                String word = numbers && i % 10 == 4 ? String.valueOf(10 + RANDOM.nextInt(90)) : WORDS[wordIndex];
                if (punctuation && i % 11 == 3) prompt.append('"');
                else if (punctuation && i % 13 == 5) prompt.append('(');
                prompt.append(word);
                if (punctuation && i % 11 == 3) prompt.append('"');
                else if (punctuation && i % 13 == 5) prompt.append(')');
                else if (punctuation && i % 3 == 2) prompt.append(new char[] {',', '.', '?', '!', ';', ':'}[RANDOM.nextInt(6)]);
            }
            String token = token();
            boolean custom = "1".equals(query.get("custom"));
            CHALLENGES.put(token, new Challenge(prompt.toString(), duration, now, 0, session == null ? 0 : session.userId, !custom && !punctuation && !numbers));
            if (custom) CHALLENGE_MODES.put(token, "custom");
            sendJson(x, 200, "{\"token\":\"" + token + "\",\"duration\":" + duration + ",\"text\":\"" + json(prompt.toString()) + "\"}");
        } else if (path.equals("/api/start") && method.equals("POST")) {
            String token = form(x).get("token");
            Challenge challenge = token == null ? null : CHALLENGES.get(token);
            if (challenge == null || System.currentTimeMillis() - challenge.issuedAt > TimeUnit.MINUTES.toMillis(10) || challenge.userId != (session == null ? 0 : session.userId)) { error(x, 400, "Test expired; start a new one"); return; }
            CHALLENGES.computeIfPresent(token, (key, old) -> old.startedAt == 0 ? new Challenge(old.text, old.duration, old.issuedAt, System.currentTimeMillis(), old.userId, old.ranked) : old);
            sendJson(x, 200, "{\"ok\":true}");
        } else if (path.equals("/api/results") && method.equals("POST")) {
            Map<String, String> form = form(x);
            String token = form.get("token");
            Challenge challenge = token == null ? null : CHALLENGES.remove(token);
            String challengeMode = token == null ? null : CHALLENGE_MODES.remove(token);
            if (challenge == null) { error(x, 400, "Test expired; start a new one"); return; }
            long elapsed = System.currentTimeMillis() - challenge.startedAt;
            if (challenge.startedAt == 0 || System.currentTimeMillis() - challenge.issuedAt > TimeUnit.MINUTES.toMillis(10) || elapsed < 1000 || elapsed > (challenge.duration + 30L) * 1000) { error(x, 400, "Test timing invalid"); return; }
            if (challenge.userId != (session == null ? 0 : session.userId)) { error(x, 403, "Account changed during test"); return; }
            if (challengeMode != null && challengeMode.startsWith("daily:")) {
                String day = challengeMode.substring(6);
                if (!day.equals(LocalDate.now().toString())) { error(x, 400, "Daily challenge expired at midnight"); return; }
                if (!sql("SELECT result_id FROM daily_results WHERE user_id=" + session.userId + " AND day=" + quote(day) + ";").trim().isEmpty()) { error(x, 409, "Today's challenge is complete"); return; }
            }
            String typed = form.getOrDefault("typed", "");
            if (typed.length() > challenge.text.length() || typed.length() > 5000) { error(x, 400, "Invalid text length"); return; }
            int correct = 0;
            for (int i = 0; i < typed.length(); i++) if (typed.charAt(i) == challenge.text.charAt(i)) correct++;
            double minutes = Math.min(elapsed, challenge.duration * 1000L) / 60000.0;
            double wpm = Math.round((correct / 5.0 / minutes) * 10.0) / 10.0;
            double accuracy = typed.isEmpty() ? 0 : Math.round((correct * 1000.0 / typed.length())) / 10.0;
            boolean saved = session != null && !"custom".equals(challengeMode);
            String resultMode = challengeMode == null ? "normal" : challengeMode.startsWith("daily:") ? "daily" : challengeMode;
            if (saved) sql("INSERT INTO results(user_id,duration,wpm,accuracy,correct_chars,total_chars,created_at,ranked,mode) VALUES(" +
                session.userId + "," + challenge.duration + "," + wpm + "," + accuracy + "," + correct + "," + typed.length() + "," + quote(Instant.now().toString()) + "," + (challenge.ranked ? 1 : 0) + "," + quote(resultMode) + ");");
            if (saved) {
                String resultId = sql("SELECT MAX(id) FROM results WHERE user_id=" + session.userId + ";").trim();
                StringBuilder errors = new StringBuilder();
                for (int i = 0; i < typed.length(); i++) if (typed.charAt(i) != challenge.text.charAt(i)) {
                    int start = challenge.text.lastIndexOf(' ', i - 1) + 1;
                    int end = challenge.text.indexOf(' ', i);
                    if (end < 0) end = challenge.text.length();
                    String word = challenge.text.substring(start, end).replaceAll("[^A-Za-z]", "").toLowerCase();
                    errors.append("INSERT INTO coach_errors(result_id,user_id,expected_key,word) VALUES(").append(resultId).append(',').append(session.userId).append(',').append(quote(String.valueOf(challenge.text.charAt(i)))).append(',').append(quote(word)).append(");");
                }
                if (!errors.isEmpty()) sql(errors.toString());
                if (challengeMode != null && challengeMode.startsWith("daily:")) {
                    String day = challengeMode.substring(6);
                    sql("INSERT OR IGNORE INTO daily_results(user_id,day,result_id) VALUES(" + session.userId + "," + quote(day) + "," + resultId + ");");
                }
            }
            sendJson(x, 200, "{\"wpm\":" + wpm + ",\"accuracy\":" + accuracy + ",\"correct\":" + correct + ",\"total\":" + typed.length() + ",\"saved\":" + saved + ",\"ranked\":" + challenge.ranked + ",\"mode\":\"" + resultMode + "\"}");
        } else if (path.equals("/api/history") && method.equals("GET")) {
            if (session == null) { error(x, 401, "Login required"); return; }
            int historyDuration = duration(parse(x.getRequestURI().getRawQuery()).get("duration"));
            String rows = sql("SELECT json_group_array(json_object('wpm',wpm,'accuracy',accuracy,'duration',duration,'createdAt',created_at,'ranked',ranked,'mode',mode)) FROM (SELECT * FROM results WHERE user_id=" + session.userId + " AND duration=" + historyDuration + " ORDER BY id DESC LIMIT 12);").trim();
            sendJson(x, 200, rows.isEmpty() ? "[]" : rows);
        } else if (path.equals("/api/bests") && method.equals("GET")) {
            if (session == null) { error(x, 401, "Login required"); return; }
            String rows = sql("SELECT json_group_array(json_object('duration',duration,'wpm',wpm,'accuracy',accuracy)) FROM (SELECT duration,wpm,accuracy FROM (" +
                "SELECT duration,wpm,accuracy,ROW_NUMBER() OVER(PARTITION BY duration ORDER BY wpm DESC,accuracy DESC,id DESC) AS rank " +
                "FROM results WHERE user_id=" + session.userId + " AND ranked=1) WHERE rank=1 ORDER BY duration);").trim();
            sendJson(x, 200, rows.isEmpty() ? "[]" : rows);
        } else if (path.equals("/api/users/search") && method.equals("GET")) {
            Map<String, String> parameters = parse(x.getRequestURI().getRawQuery());
            String query = parameters.getOrDefault("q", "").trim();
            int searchDuration = duration(parameters.get("duration"));
            if (query.length() > 40) { error(x, 400, "Search is too long"); return; }
            String rows = sql("SELECT json_group_array(json_object('username',username,'averageWpm',average_wpm,'testsCompleted',tests_completed)) FROM (" +
                "SELECT u.username,COALESCE(ROUND(AVG(r.wpm),1),0) AS average_wpm,COUNT(r.id) AS tests_completed " +
                "FROM users u LEFT JOIN results r ON r.user_id=u.id AND r.duration=" + searchDuration + " WHERE instr(lower(u.username),lower(" + quote(query) + "))>0 " +
                "GROUP BY u.id ORDER BY CASE WHEN lower(u.username)=lower(" + quote(query) + ") THEN 0 ELSE 1 END,u.username COLLATE NOCASE LIMIT 20);").trim();
            sendJson(x, 200, rows.isEmpty() ? "[]" : rows);
        } else if (path.equals("/api/users/profile") && method.equals("GET")) {
            Map<String, String> query = parse(x.getRequestURI().getRawQuery());
            String requested = query.getOrDefault("username", "");
            int profileDuration = duration(query.get("duration"));
            if (!requested.matches("[A-Za-z0-9_]{3,20}")) { error(x, 400, "Invalid username"); return; }
            int offset;
            try { offset = Math.max(0, Math.min(1000000, Integer.parseInt(query.getOrDefault("offset", "0")))); }
            catch (NumberFormatException exception) { error(x, 400, "Invalid offset"); return; }
            String userId = sql("SELECT id FROM users WHERE username=" + quote(requested) + " COLLATE NOCASE LIMIT 1;").trim();
            if (userId.isEmpty()) { error(x, 404, "User not found"); return; }
            String profile = sql("SELECT json_object('username',u.username,'about',u.about,'joinedAt',u.created_at," +
                "'averageWpm',COALESCE(ROUND(AVG(r.wpm),1),0),'bestWpm',COALESCE(MAX(r.wpm),0)," +
                "'testsCompleted',COUNT(r.id),'duration'," + profileDuration + ") FROM users u LEFT JOIN results r ON r.user_id=u.id AND r.duration=" + profileDuration + " WHERE u.id=" + userId + " GROUP BY u.id;").trim();
            String rows = sql("SELECT json_group_array(json_object('testNumber',test_number,'wpm',wpm,'averageWpm',running_average," +
                "'accuracy',accuracy,'duration',duration,'createdAt',created_at,'ranked',ranked,'mode',mode)) FROM (SELECT * FROM (" +
                "SELECT id,wpm,accuracy,duration,created_at,ranked,mode,ROW_NUMBER() OVER(ORDER BY id) AS test_number," +
                "ROUND(AVG(wpm) OVER(ORDER BY id ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW),1) AS running_average " +
                "FROM results WHERE user_id=" + userId + " AND duration=" + profileDuration + ") ORDER BY id DESC LIMIT 20 OFFSET " + offset + ");").trim();
            String trend = offset == 0 ? sql("SELECT json_group_array(json_object('testNumber',test_number,'wpm',wpm,'averageWpm',running_average)) FROM (" +
                "SELECT ROW_NUMBER() OVER(ORDER BY id) AS test_number,wpm," +
                "ROUND(AVG(wpm) OVER(ORDER BY id ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW),1) AS running_average " +
                "FROM results WHERE user_id=" + userId + " AND duration=" + profileDuration + " ORDER BY id);").trim() : "[]";
            int total = Integer.parseInt(sql("SELECT COUNT(*) FROM results WHERE user_id=" + userId + " AND duration=" + profileDuration + ";").trim());
            sendJson(x, 200, profile.substring(0, profile.length() - 1) + ",\"history\":" + (rows.isEmpty() ? "[]" : rows) +
                ",\"trend\":" + (trend.isEmpty() ? "[]" : trend) + ",\"hasMore\":" + (offset + 20 < total) + "}");
        } else if (path.equals("/api/me/about") && method.equals("POST")) {
            if (session == null) { error(x, 401, "Login required"); return; }
            String about = form(x).getOrDefault("about", "").trim();
            if (about.length() > 280) { error(x, 400, "About must be 280 characters or less"); return; }
            sql("UPDATE users SET about=" + quote(about) + " WHERE id=" + session.userId + ";");
            sendJson(x, 200, "{\"about\":\"" + json(about) + "\"}");
        } else if (path.equals("/api/leaderboard") && method.equals("GET")) {
            int duration = duration(parse(x.getRequestURI().getRawQuery()).get("duration"));
            String rows = sql("SELECT json_group_array(json_object('username',username,'wpm',wpm,'accuracy',accuracy,'createdAt',created_at)) FROM (SELECT username,wpm,accuracy,created_at FROM (" +
                "SELECT u.username,r.wpm,r.accuracy,r.created_at,ROW_NUMBER() OVER(PARTITION BY r.user_id ORDER BY r.wpm DESC,r.accuracy DESC) AS rank " +
                "FROM results r JOIN users u ON u.id=r.user_id WHERE r.duration=" + duration + " AND r.ranked=1) WHERE rank=1 ORDER BY wpm DESC,accuracy DESC LIMIT 20);").trim();
            sendJson(x, 200, rows.isEmpty() ? "[]" : rows);
        } else error(x, 404, "Not found");
    }

    private static void credentials(HttpExchange x, boolean register) throws Exception {
        Map<String, String> data = form(x);
        String username = data.getOrDefault("username", "").trim();
        String password = data.getOrDefault("password", "");
        if (!username.matches("[A-Za-z0-9_]{3,20}") || password.length() < 8 || password.length() > 128) {
            error(x, 400, "Use a 3–20 character username and an 8–128 character password"); return;
        }
        String existing = sql("SELECT id || '|' || password_hash FROM users WHERE username=" + quote(username) + " COLLATE NOCASE LIMIT 1;").trim();
        long userId;
        if (register) {
            if (!existing.isEmpty()) { error(x, 409, "Username already taken"); return; }
            sql("INSERT INTO users(username,password_hash,created_at) VALUES(" + quote(username) + "," + quote(hash(password)) + "," + quote(Instant.now().toString()) + ");");
            userId = Long.parseLong(sql("SELECT id FROM users WHERE username=" + quote(username) + ";").trim());
        } else {
            if (existing.isEmpty() || !verify(password, existing.substring(existing.indexOf('|') + 1))) { error(x, 401, "Invalid username or password"); return; }
            userId = Long.parseLong(existing.substring(0, existing.indexOf('|')));
        }
        String token = token();
        SESSIONS.put(token, new Session(userId, username, System.currentTimeMillis() + TimeUnit.DAYS.toMillis(7)));
        x.getResponseHeaders().add("Set-Cookie", "hacktype_session=" + token + "; HttpOnly; SameSite=Lax; Path=/; Max-Age=604800");
        sendJson(x, 200, "{\"user\":\"" + json(username) + "\"}");
    }

    private static String hash(String password) throws Exception {
        byte[] salt = new byte[16]; RANDOM.nextBytes(salt);
        return toHex(salt) + ":" + toHex(derive(password, salt));
    }
    private static boolean verify(String password, String stored) throws Exception {
        String[] parts = stored.split(":", 2);
        return parts.length == 2 && MessageDigest.isEqual(fromHex(parts[1]), derive(password, fromHex(parts[0])));
    }
    private static byte[] derive(String password, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, 210_000, 256);
        try { return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(); }
        finally { spec.clearPassword(); }
    }
    private static String toHex(byte[] bytes) { return java.util.HexFormat.of().formatHex(bytes); }
    private static byte[] fromHex(String hex) { return java.util.HexFormat.of().parseHex(hex); }
    private static String token() { byte[] bytes = new byte[24]; RANDOM.nextBytes(bytes); return toHex(bytes); }

    private static Session currentSession(HttpExchange x) {
        String key = cookie(x, "hacktype_session");
        Session s = key == null ? null : SESSIONS.get(key);
        if (s != null && s.expiresAt < System.currentTimeMillis()) { SESSIONS.remove(key); return null; }
        return s;
    }
    private static String cookie(HttpExchange x, String name) {
        String header = x.getRequestHeaders().getFirst("Cookie");
        if (header == null) return null;
        for (String part : header.split(";")) {
            String[] pair = part.trim().split("=", 2);
            if (pair.length == 2 && pair[0].equals(name)) return pair[1];
        }
        return null;
    }
    private static Map<String, String> form(HttpExchange x) throws IOException {
        String contentType = x.getRequestHeaders().getFirst("Content-Type");
        if (contentType == null || !contentType.startsWith("application/x-www-form-urlencoded")) throw new IOException("Expected form body");
        byte[] body = x.getRequestBody().readNBytes(16_001);
        if (body.length > 16_000) throw new IOException("Body too large");
        return parse(new String(body, StandardCharsets.UTF_8));
    }
    private static Map<String, String> parse(String raw) {
        Map<String, String> map = new HashMap<>();
        if (raw == null || raw.isEmpty()) return map;
        for (String part : raw.split("&")) {
            String[] pair = part.split("=", 2);
            map.put(URLDecoder.decode(pair[0], StandardCharsets.UTF_8), pair.length > 1 ? URLDecoder.decode(pair[1], StandardCharsets.UTF_8) : "");
        }
        return map;
    }
    private static synchronized String sql(String query) throws Exception {
        Process p = new ProcessBuilder("sqlite3", "-batch", DB.toString(), query).redirectErrorStream(true).start();
        String output = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (!p.waitFor(5, TimeUnit.SECONDS)) { p.destroyForcibly(); throw new IOException("Database timeout"); }
        if (p.exitValue() != 0) throw new IOException("Database error: " + output);
        return output;
    }
    private static String quote(String s) { return "'" + s.replace("'", "''") + "'"; }
    private static String json(String s) {
        StringBuilder out = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c < 32) out.append(String.format("\\u%04x", (int)c));
            else out.append(c);
        }
        return out.toString();
    }
    private static void staticFile(HttpExchange x, String path) throws IOException {
        String name = path.equals("/") ? "index.html" : path.substring(1);
        if (!Arrays.asList("index.html", "app.css", "app.js").contains(name)) { error(x, 404, "Not found"); return; }
        Path file = Path.of("web", name);
        String type = name.endsWith(".html") ? "text/html" : name.endsWith(".css") ? "text/css" : "application/javascript";
        send(x, 200, Files.readString(file), type + "; charset=utf-8");
    }
    private static void error(HttpExchange x, int code, String message) throws IOException { sendJson(x, code, "{\"error\":\"" + json(message) + "\"}"); }
    private static void sendJson(HttpExchange x, int code, String body) throws IOException { send(x, code, body, "application/json; charset=utf-8"); }
    private static void send(HttpExchange x, int code, String body, String type) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().set("Content-Type", type);
        x.getResponseHeaders().set("Cache-Control", "no-store");
        x.sendResponseHeaders(code, bytes.length);
        x.getResponseBody().write(bytes);
    }
}
