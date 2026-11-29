import java.nio.file.Files;
import java.nio.file.Path;

public class SettingsStoreTest {
    public static void main(String[] args) throws Exception {
        Path file = Path.of("data/settings.properties");
        if (!SettingsStore.load(file).equals(SettingsStore.defaults())) throw new AssertionError("default settings");
        SettingsStore.Settings selected = new SettingsStore.Settings(SettingsStore.Theme.LIGHT, 40)
            .with("duration", "60").with("reducedMotion", "true").with("shortcut.restart", "");
        SettingsStore.save(file, selected);
        if (!SettingsStore.load(file).equals(selected)) throw new AssertionError("settings persistence");
        Files.writeString(file, "theme=MIDNIGHT\nfontSize=200\n");
        if (!SettingsStore.load(file).equals(new SettingsStore.Settings(SettingsStore.Theme.DARK, 44))) throw new AssertionError("font size limit");
        System.out.println("PASS appearance settings persistence and limits");
    }
}
