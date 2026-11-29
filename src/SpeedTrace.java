import java.util.ArrayList;
import java.util.List;

final class SpeedTrace {
    record Point(double seconds, double wpm) {}
    private record Entry(long elapsedMillis, int correctChars) {}

    private final List<Entry> entries = new ArrayList<>();

    SpeedTrace() { entries.add(new Entry(0, 0)); }

    void record(long elapsedMillis, int correctChars) {
        entries.add(new Entry(Math.max(1, elapsedMillis), Math.max(0, correctChars)));
    }

    List<Point> points(long elapsedMillis) {
        long end = Math.max(1000, elapsedMillis);
        List<Point> points = new ArrayList<>();
        points.add(new Point(0, 0));
        for (long second = 1; second * 1000 <= end; second++) {
            points.add(new Point(second, speedAt(second * 1000)));
        }
        if (end % 1000 != 0) points.add(new Point(end / 1000.0, speedAt(end)));
        return points;
    }

    private double speedAt(long elapsedMillis) {
        long window = Math.min(5000, elapsedMillis);
        int change = Math.max(0, correctAt(elapsedMillis) - correctAt(elapsedMillis - window));
        return Math.round(change / 5.0 / (window / 60000.0) * 10.0) / 10.0;
    }

    private int correctAt(long elapsedMillis) {
        for (int i = entries.size() - 1; i >= 0; i--) {
            if (entries.get(i).elapsedMillis <= elapsedMillis) return entries.get(i).correctChars;
        }
        return 0;
    }
}
