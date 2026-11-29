import java.util.Map;

public class LocalApiTest {
    public static void main(String[] args) throws Exception {
        Hacktype.initialize();
        LocalApi.Response registration = LocalApi.call("POST", "/api/register", Map.of("username", "desktop_user", "password", "supersecret123"), null);
        if (registration.status() != 200 || registration.cookie() == null) throw new AssertionError("desktop registration: " + registration.body());
        String cookie = registration.cookie().split(";", 2)[0];
        LocalApi.Response challenge = LocalApi.call("GET", "/api/challenge?duration=15", null, cookie);
        if (challenge.status() != 200) throw new AssertionError("desktop challenge: " + challenge.body());
        Map<String, Object> data = Json.object(Json.parse(challenge.body()));
        if (Json.integer(data, "duration") != 15 || Json.string(data, "text").isEmpty()) throw new AssertionError("desktop challenge data");
        LocalApi.Response start = LocalApi.call("POST", "/api/start", Map.of("token", Json.string(data, "token")), cookie);
        if (start.status() != 200) throw new AssertionError("desktop start: " + start.body());
        System.out.println("PASS desktop local API registration and challenge");
    }
}
