import java.util.List;

public class SpeedTraceTest {
    public static void main(String[] args) {
        SpeedTrace trace = new SpeedTrace();
        trace.record(500, 5);
        trace.record(1500, 10);
        List<SpeedTrace.Point> points = trace.points(2500);
        if (points.size() != 4 || points.get(0).wpm() != 0 || points.get(1).wpm() != 60 || points.get(2).wpm() != 60 || points.get(3).seconds() != 2.5) {
            throw new AssertionError("speed graph samples: " + points);
        }
        trace.record(2500, 5);
        if (trace.points(3000).get(3).wpm() != 20) throw new AssertionError("corrections should lower rolling speed");
        System.out.println("PASS speed graph samples and corrections");
    }
}
