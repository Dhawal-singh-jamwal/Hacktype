import java.util.List;
import java.util.Map;

public class JsonTest {
    public static void main(String[] args) {
        Map<String, Object> result = Json.object(Json.parse("{\"text\":\"a \\\"word\\\"\\n\",\"scores\":[15,30.5],\"saved\":true,\"user\":null}"));
        if (!"a \"word\"\n".equals(Json.string(result, "text"))) throw new AssertionError("JSON string decoding");
        List<Object> scores = Json.array(result.get("scores"));
        if (scores.size() != 2 || ((Number) scores.get(1)).doubleValue() != 30.5) throw new AssertionError("JSON number decoding");
        if (!Boolean.TRUE.equals(result.get("saved")) || result.get("user") != null) throw new AssertionError("JSON literals");
        System.out.println("PASS desktop JSON response parsing");
    }
}
