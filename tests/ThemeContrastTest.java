import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ThemeContrastTest {
    private static String color(String block, String name) {
        Matcher match = Pattern.compile(Pattern.quote(name) + ":\\s*(#[0-9a-fA-F]{6})").matcher(block);
        if (!match.find()) throw new AssertionError("Missing " + name);
        return match.group(1);
    }

    private static double luminance(String hex) {
        double[] channel = new double[3];
        for (int i = 0; i < 3; i++) {
            double value = Integer.parseInt(hex.substring(i * 2 + 1, i * 2 + 3), 16) / 255.0;
            channel[i] = value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * channel[0] + 0.7152 * channel[1] + 0.0722 * channel[2];
    }

    private static double contrast(String first, String second) {
        double a = luminance(first), b = luminance(second);
        return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    }

    public static void main(String[] args) throws Exception {
        String css = Files.readString(Path.of(args[0]));
        for (String theme : new String[] {"dark", "light"}) {
            Matcher match = Pattern.compile("\\.theme-" + theme + "\\s*\\{([^}]*)}", Pattern.DOTALL).matcher(css);
            if (!match.find()) throw new AssertionError("Missing " + theme + " theme");
            String block = match.group(1);
            if (theme.equals("light") && !color(block, "-fx-app-bg").equalsIgnoreCase("#ffffff"))
                throw new AssertionError("Light background must be white");
            if (theme.equals("dark") && !color(block, "-fx-app-bg").equalsIgnoreCase("#000000"))
                throw new AssertionError("Dark background must be black");
            if (contrast(color(block, "-fx-app-text"), color(block, "-fx-app-bg")) < 4.5
                || contrast(color(block, "-fx-app-muted"), color(block, "-fx-app-bg")) < 4.5
                || contrast(color(block, "-fx-app-prompt"), color(block, "-fx-app-surface")) < 4.5
                || contrast(color(block, "-fx-app-accent"), color(block, "-fx-app-accent-soft")) < 4.5
                || contrast(color(block, "-fx-app-secondary"), color(block, "-fx-app-secondary-soft")) < 4.5
                || contrast(color(block, "-fx-app-error"), color(block, "-fx-app-surface")) < 4.5
                || contrast(color(block, "-fx-app-text"), color(block, "-fx-app-input")) < 4.5) {
                throw new AssertionError("Low text contrast in " + theme + " theme");
            }
        }
        System.out.println("PASS light and dark text contrast");
    }
}
