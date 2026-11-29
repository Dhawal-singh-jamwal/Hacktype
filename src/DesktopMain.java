import javafx.application.Application;

public class DesktopMain {
    static final String VERSION = "2.3";

    public static void main(String[] args) throws Exception {
        Hacktype.initialize();
        System.out.println("Hacktype desktop v" + VERSION + " — launching JavaFX window");
        Application.launch(HacktypeFx.class, args);
    }
}
