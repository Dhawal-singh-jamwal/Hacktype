import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

final class SettingsStore {
    enum Theme { LIGHT, DARK }
    record Settings(Theme theme, int fontSize, java.util.Map<String, String> options) {
        Settings(Theme theme, int fontSize) { this(theme, fontSize, java.util.Map.of()); }

        String option(String key, String fallback) { return options.getOrDefault(key, fallback); }
        boolean enabled(String key) { return Boolean.parseBoolean(option(key, "false")); }
        int number(String key, int fallback, int min, int max) {
            try { return Math.clamp(Integer.parseInt(option(key, "")), min, max); }
            catch (NumberFormatException ignored) { return fallback; }
        }
        Settings with(String key, String value) {
            var updated = new java.util.HashMap<>(options);
            updated.put(key, value);
            return new Settings(theme, fontSize, java.util.Map.copyOf(updated));
        }
    }

    static Settings load(Path file) {
        Properties values = new Properties();
        if (Files.exists(file)) {
            try (InputStream input = Files.newInputStream(file)) { values.load(input); }
            catch (IOException | IllegalArgumentException exception) { return defaults(); }
        }
        Theme theme;
        int fontSize;
        try { theme = Theme.valueOf(values.getProperty("theme", "DARK")); }
        catch (IllegalArgumentException exception) { theme = Theme.DARK; }
        try { fontSize = Integer.parseInt(values.getProperty("fontSize", "32")); }
        catch (NumberFormatException exception) { fontSize = 32; }
        var options = new java.util.HashMap<String, String>();
        for (String key : values.stringPropertyNames()) {
            if (key.startsWith("option.")) options.put(key.substring(7), values.getProperty(key));
        }
        return new Settings(theme, Math.max(24, Math.min(44, fontSize)), java.util.Map.copyOf(options));
    }

    static void save(Path file, Settings settings) throws IOException {
        Files.createDirectories(file.getParent());
        Properties values = new Properties();
        settings.options().forEach((key, value) -> values.setProperty("option." + key, value));
        values.setProperty("theme", settings.theme().name());
        values.setProperty("fontSize", String.valueOf(settings.fontSize()));
        try (OutputStream output = Files.newOutputStream(file)) { values.store(output, "Hacktype appearance"); }
    }

    static Settings defaults() { return new Settings(Theme.DARK, 32); }
}
