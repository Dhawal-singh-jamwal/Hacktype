import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.PauseTransition;
import javafx.animation.ScaleTransition;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.Node;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.input.KeyCombination;
import javafx.scene.text.Font;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.stage.Stage;

public class HacktypeFx extends Application {
    private volatile String cookie;
    private String username;
    private String profileUsername;
    private Map<String, Object> profileData;
    private final List<Map<String, Object>> profileHistory = new ArrayList<>();
    private final List<Map<String, Object>> profileTrend = new ArrayList<>();
    private boolean profileHasMore;
    private boolean profileLoadingMore;
    private int duration = 30;
    private int boardDuration = 30;
    private int profileDuration = 30;
    private String profileSearchTerm = "";
    private boolean punctuation;
    private boolean numbers;
    private int requestId;
    private int testGeneration;
    private String view = "test";
    private ScrollPane testPage;
    private Map<String, Object> pendingResult;
    private List<SpeedTrace.Point> pendingTrace;
    private Map<String, Object> challenge;
    private long startedAt;
    private long deadline;
    private boolean started;
    private boolean done;
    private CompletableFuture<Map<String, Object>> startRequest;
    private Timeline timer;
    private BorderPane root;
    private HBox account;
    private Button testNav;
    private Button leaderboardNav;
    private Button profileNav;
    private Button searchNav;
    private Button settingsNav;
    private Button coachNav;
    private Button dailyNav;
    private String challengeSource = "normal";
    private int targetWpm = 60;
    private Label paceStatus;
    private final Path settingsFile = Path.of("data/settings.properties");
    private SettingsStore.Settings appearance;
    private TextFlow prompt;
    private Pane promptViewport;
    private Rectangle caret;
    private FadeTransition blink;
    private Timeline movement;
    private Timeline caretMovement;
    private double previousCaretLine = Double.NaN;
    private double scrollDestination;
    private SpeedTrace speedTrace;
    private final List<Text> glyphs = new ArrayList<>();
    private final StringBuilder typedText = new StringBuilder();
    private int renderedLength;
    private Label timeLabel;
    private Label wpmLabel;
    private Label accuracyLabel;
    private Label hint;
    private HBox liveStats;
    private final Map<Integer, Button> timeButtons = new java.util.HashMap<>();
    private static final Map<String, String> SHORTCUTS = Map.of(
        "restart", "Ctrl+R", "settings", "Ctrl+Comma",
        "15s", "Alt+1", "30s", "Alt+2", "60s", "Alt+3");
    private final java.util.concurrent.ThreadPoolExecutor soundPlayer = new java.util.concurrent.ThreadPoolExecutor(
        1, 1, 0, java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.SynchronousQueue<>(),
        task -> { Thread thread = new Thread(task, "typing-sound"); thread.setDaemon(true); return thread; },
        new java.util.concurrent.ThreadPoolExecutor.DiscardPolicy());


    @Override public void start(Stage stage) {
        appearance = SettingsStore.load(settingsFile);
        duration = appearance.number("duration", 30, 15, 60);
        if (duration != 15 && duration != 60) duration = 30;
        punctuation = appearance.enabled("punctuation");
        numbers = appearance.enabled("numbers");
        root = new BorderPane();
        root.getStyleClass().add("app");
        applyAppearance();
        VBox header = new VBox(10);
        header.setAlignment(Pos.CENTER);
        header.getStyleClass().add("header");
        Label brand = new Label("hacktype.");
        brand.getStyleClass().add("brand");
        Label phrase = label("find your rhythm.", "brand-phrase");
        VBox identity = new VBox(1, brand, phrase);
        identity.setAlignment(Pos.CENTER);
        testNav = nav("Test", () -> {
            if (!challengeSource.equals("normal")) { challengeSource = "normal"; if (view.equals("test")) newTest(); else showTest(); }
            else showTest();
        });
        dailyNav = nav("Daily", this::showDaily);
        coachNav = nav("Coach", this::showCoach);
        leaderboardNav = nav("Leaderboard", () -> showLeaderboard());
        profileNav = nav("Profile", () -> showHistory());
        searchNav = nav("Search", () -> showProfiles());
        settingsNav = nav("⚙ Settings", this::showSettings);
        account = new HBox(8);
        account.setAlignment(Pos.CENTER_RIGHT);
        HBox navigation = new HBox(6, testNav, dailyNav, coachNav, leaderboardNav, profileNav, searchNav, settingsNav);
        navigation.setAlignment(Pos.CENTER);
        Pane navigationRow = new Pane(navigation, account);
        navigation.layoutXProperty().bind(navigationRow.widthProperty().subtract(navigation.widthProperty()).divide(2));
        account.layoutXProperty().bind(navigationRow.widthProperty().subtract(account.widthProperty()));
        navigationRow.setMinHeight(44);
        navigationRow.setPrefHeight(44);
        navigationRow.setMaxWidth(Double.MAX_VALUE);
        header.getChildren().addAll(identity, navigationRow);
        root.setTop(header);
        accountView();

        Scene scene = new Scene(root, 1080, 800);
        scene.getStylesheets().add(Path.of("web/desktop.css").toUri().toString());
        stage.setTitle("Hacktype desktop v" + DesktopMain.VERSION);
        stage.setMinWidth(920);
        stage.setMinHeight(620);
        scene.addEventFilter(KeyEvent.KEY_PRESSED, this::handleShortcut);
        stage.setScene(scene);
        stage.show();
        showTest();
        asyncGet("/api/me").thenAccept(data -> Platform.runLater(() -> {
            username = Json.string(data, "user");
            accountView();
        })).exceptionally(error -> null);
    }

    private Button nav(String text, Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().add("nav-button");
        button.setOnAction(event -> action.run());
        ScaleTransition hover = new ScaleTransition(javafx.util.Duration.millis(140), button);
        hover.setInterpolator(Interpolator.EASE_BOTH);
        button.setOnMouseEntered(event -> { if (appearance.enabled("reducedMotion")) return; hover.stop(); hover.setToX(1.04); hover.setToY(1.04); hover.playFromStart(); });
        button.setOnMouseExited(event -> { hover.stop(); hover.setToX(1); hover.setToY(1); hover.playFromStart(); });
        return button;
    }

    private void setPage(Node content) {
        root.setCenter(content);
        for (Button button : new Button[] {testNav, dailyNav, coachNav, leaderboardNav, profileNav, searchNav, settingsNav}) button.getStyleClass().remove("selected");
        Button active = switch (view) {
            case "test", "result" -> testNav;
            case "leaderboard" -> leaderboardNav;
            case "profiles" -> searchNav;
            case "profile" -> profileNav;
            case "settings" -> settingsNav;
            case "coach" -> coachNav;
            case "daily" -> dailyNav;
            default -> testNav;
        };
        active.getStyleClass().add("selected");
        if (appearance.enabled("reducedMotion")) {
            content.setOpacity(1);
            content.setTranslateY(0);
            return;
        }
        content.setOpacity(0);
        content.setTranslateY(12);
        new Timeline(new KeyFrame(javafx.util.Duration.millis(260),
            new KeyValue(content.opacityProperty(), 1, Interpolator.EASE_OUT),
            new KeyValue(content.translateYProperty(), 0, Interpolator.EASE_OUT))).play();
    }

    private void applyAppearance() {
        root.getStyleClass().removeAll("theme-light", "theme-dark", "theme-midnight");
        root.getStyleClass().add("theme-" + appearance.theme().name().toLowerCase(Locale.ROOT));
        if (prompt != null) {
            prompt.setStyle(typingFontStyle());
            prompt.setLineSpacing(appearance.number("lineSpacing", 7, 0, 20));
        }
        updateLiveStats();
        if (promptViewport != null) promptViewport.setPrefHeight(Math.max(152, appearance.fontSize() * 4.5 + 2 * (appearance.number("lineSpacing", 7, 0, 20) - 7)));
        if (caret != null) caret.setHeight(appearance.fontSize() + 5);
    }

    private void saveAppearance() {
        try { SettingsStore.save(settingsFile, appearance); }
        catch (Exception error) { showError("Could not save settings: " + error.getMessage()); }
    }

    private Label label(String text, String style) {
        Label label = new Label(text);
        label.getStyleClass().add(style);
        return label;
    }

    private Label metric(double target, String suffix, boolean whole, boolean animate) {
        Label value = label(whole ? "0" + suffix : "0.0" + suffix, "result-title");
        if (!animate || appearance.enabled("reducedMotion")) {
            value.setText(whole ? Math.round(target) + suffix : String.format(Locale.ROOT, "%.1f%s", target, suffix));
            return value;
        }
        SimpleDoubleProperty display = new SimpleDoubleProperty();
        display.addListener((property, oldValue, newValue) -> value.setText(whole
            ? Math.round(newValue.doubleValue()) + suffix
            : String.format(Locale.ROOT, "%.1f%s", newValue.doubleValue(), suffix)));
        new Timeline(new KeyFrame(javafx.util.Duration.millis(620),
            new KeyValue(display, target, Interpolator.EASE_OUT))).play();
        return value;
    }

    private VBox page(String eyebrow, String title, String subtitle) {
        VBox page = new VBox(20);
        page.setPadding(new Insets(38, 56, 40, 56));
        page.getStyleClass().add("page");
        page.getChildren().addAll(label(eyebrow, "eyebrow"), label(title, "title"), label(subtitle, "subtitle"));
        return page;
    }

    private void accountView() {
        account.getChildren().clear();
        if (username == null) {
            account.getChildren().addAll(nav("Sign in", () -> auth(false)), nav("Register", () -> auth(true)));
        } else {
            account.getChildren().add(nav(username, this::showHistory));
            account.getChildren().add(nav("Sign out", () -> asyncPost("/api/logout", Map.of()).thenAccept(data -> Platform.runLater(() -> {
                username = null;
                cookie = null;
                accountView();
                showTest();
            })).exceptionally(error -> { Platform.runLater(() -> showError(message(error))); return null; })));
        }
    }

    private void auth(boolean register) {
        view = "auth";
        ++requestId;
        VBox page = page("ACCOUNT", register ? "Create account" : "Sign in", "");
        TextField name = new TextField();
        name.setPromptText("Username");
        PasswordField password = new PasswordField();
        password.setPromptText("Password");
        Label error = label("", "error");
        Button submit = nav(register ? "Create account" : "Sign in", () -> {
            asyncPost(register ? "/api/register" : "/api/login", Map.of("username", name.getText(), "password", password.getText()))
                .thenAccept(data -> Platform.runLater(() -> {
                    username = Json.string(data, "user");
                    accountView();
                    showTest();
                })).exceptionally(failure -> { Platform.runLater(() -> error.setText(message(failure))); return null; });
        });
        password.setOnAction(event -> submit.fire());
        VBox fields = new VBox(12, label("Username", "form-label"), name, label("Password", "form-label"), password,
            submit, error, nav(register ? "Already have an account? Sign in" : "Need an account? Register", () -> auth(!register)));
        fields.getStyleClass().add("card");
        fields.setMaxWidth(420);
        page.getChildren().add(fields);
        setPage(page);
        name.requestFocus();
    }

    private void showTest() {
        if (view.equals("test") && testPage != null && root.getCenter() == testPage) return;
        if (pendingResult != null) {
            Map<String, Object> result = pendingResult;
            List<SpeedTrace.Point> trace = pendingTrace;
            pendingResult = null;
            pendingTrace = null;
            showResults(result, trace);
            return;
        }
        view = "test";
        if (testPage != null) {
            setPage(testPage);
            if (challenge == null) newTest();
            else if (!done) {
                if (!appearance.enabled("reducedMotion")) blink.play();
                promptViewport.requestFocus();
            }
            return;
        }
        VBox page = new VBox(20);
        page.setPadding(new Insets(38, 56, 40, 56));
        page.getStyleClass().add("page");
        page.getStyleClass().add("test-page");
        HBox modes = new HBox(8, label("Time", "muted"));
        modes.setAlignment(Pos.CENTER_LEFT);
        for (int seconds : new int[] {15, 30, 60}) {
            Button button = nav(seconds + "s", () -> {
                if (duration == seconds && !challengeSource.equals("custom")) return;
                duration = seconds;
                challengeSource = "normal";
                modes.getChildren().forEach(node -> node.getStyleClass().remove("selected"));
                modes.getChildren().stream().filter(node -> node instanceof Button selected && selected.getText().equals(seconds + "s"))
                    .findFirst().ifPresent(node -> node.getStyleClass().add("selected"));
                newTest();
            });
            if (seconds == duration) button.getStyleClass().add("selected");
            timeButtons.put(seconds, button);
            modes.getChildren().add(button);
        }
        CheckBox punctuationToggle = new CheckBox("Punctuation");
        punctuationToggle.setSelected(punctuation);
        punctuationToggle.setOnAction(event -> { punctuation = punctuationToggle.isSelected(); challengeSource = "normal"; newTest(); });
        CheckBox numberToggle = new CheckBox("Numbers");
        numberToggle.setSelected(numbers);
        numberToggle.setOnAction(event -> { numbers = numberToggle.isSelected(); challengeSource = "normal"; newTest(); });
        HBox options = new HBox(18, punctuationToggle, numberToggle);
        options.setAlignment(Pos.CENTER_LEFT);
        Button restart = nav("↻  New test", this::newTest);
        HBox spacer = new HBox();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox modesAndRestart = new HBox(16, modes, spacer, restart);
        modesAndRestart.setAlignment(Pos.CENTER_LEFT);

        timeLabel = label(String.valueOf(duration), "stat-value");
        wpmLabel = label("0", "stat-value");
        accuracyLabel = label("100%", "stat-value");
        HBox stats = new HBox(14, stat(timeLabel, "seconds left"), stat(wpmLabel, "wpm"), stat(accuracyLabel, "accuracy"));
        liveStats = stats;
        stats.getStyleClass().add("test-stats");
        stats.getChildren().forEach(tile -> {
            tile.getStyleClass().add("stat-tile");
            HBox.setHgrow(tile, Priority.ALWAYS);
            ((VBox) tile).setMaxWidth(Double.MAX_VALUE);
        });
        prompt = new TextFlow();
        prompt.getStyleClass().add("prompt");
        prompt.setStyle("-fx-font-size: " + appearance.fontSize() + "px;");
        promptViewport = new Pane(prompt);
        promptViewport.getStyleClass().add("prompt-viewport");
        promptViewport.setFocusTraversable(true);
        promptViewport.setPrefHeight(Math.max(152, appearance.fontSize() * 4.5 + 2 * (appearance.number("lineSpacing", 7, 0, 20) - 7)));
        prompt.prefWidthProperty().bind(promptViewport.widthProperty().subtract(12));
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(promptViewport.widthProperty());
        clip.heightProperty().bind(promptViewport.heightProperty());
        promptViewport.setClip(clip);
        caret = new Rectangle(3, appearance.fontSize() + 5);
        caret.getStyleClass().add("caret");
        caret.setMouseTransparent(true);
        promptViewport.getChildren().add(0, caret);
        applyAppearance();
        blink = new FadeTransition(javafx.util.Duration.millis(560), caret);
        blink.setFromValue(1);
        blink.setToValue(0.2);
        blink.setAutoReverse(true);
        blink.setCycleCount(Timeline.INDEFINITE);
        promptViewport.setOnMouseClicked(event -> promptViewport.requestFocus());
        promptViewport.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.BACK_SPACE && !typedText.isEmpty() && !done) {
                typedText.deleteCharAt(typedText.length() - 1);
                typed();
                event.consume();
            }
        });
        promptViewport.setOnKeyTyped(event -> {
            if (challenge == null || done || event.isShortcutDown() || typedText.length() >= Json.string(challenge, "text").length()) return;
            String character = event.getCharacter();
            if (character.length() != 1 || Character.isISOControl(character.charAt(0))) return;
            boolean mistake = character.charAt(0) != Json.string(challenge, "text").charAt(typedText.length());
            playTypingSound(mistake);
            if (blocksInput(character.charAt(0), mistake)) {
                event.consume();
                return;
            }
            typedText.append(character);
            typed();
            event.consume();
        });
        hint = label("Loading words…", "muted");
        TextField target = new TextField(Integer.toString(targetWpm));
        target.setAccessibleText("Target WPM");
        target.setPrefColumnCount(4);
        Label targetError = label("", "error");
        paceStatus = label("", "muted");
        paceStatus.managedProperty().bind(paceStatus.visibleProperty());
        Button practice = nav("Start custom practice", () -> {
            try {
                int value = Integer.parseInt(target.getText().trim());
                if (value < 1 || value > 400) throw new NumberFormatException();
                targetWpm = value;
                challengeSource = "custom";
                targetError.setText("");
                newTest();
            } catch (NumberFormatException ignored) {
                targetError.setText("Enter a target from 1 to 400 WPM.");
            }
        });
        target.setOnAction(event -> practice.fire());
        HBox custom = settingRow("Target WPM", new HBox(8, target, practice, targetError));
        VBox card = new VBox(22, modesAndRestart, options, custom, paceStatus, stats, promptViewport, hint);
        card.getStyleClass().add("card");
        card.getStyleClass().add("typing-card");
        page.getChildren().add(card);
        ScrollPane scroll = new ScrollPane(page);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("results-scroll");
        testPage = scroll;
        setPage(scroll);
        newTest();
    }

    private VBox stat(Label value, String name) { return new VBox(3, value, label(name, "muted")); }

    private void newTest() {
        ++testGeneration;
        pendingResult = null;
        pendingTrace = null;
        int current = ++requestId;
        if (timer != null) timer.stop();
        if (movement != null) movement.stop();
        blink.stop();
        challenge = null;
        started = false;
        done = false;
        startRequest = null;
        speedTrace = new SpeedTrace();
        typedText.setLength(0);
        renderedLength = 0;
        glyphs.clear();
        if (caretMovement != null) caretMovement.stop();
        previousCaretLine = Double.NaN;
        caret.layoutYProperty().unbind();
        prompt.setTranslateY(0);
        prompt.getChildren().setAll(new Text("Loading words…"));
        caret.setVisible(false);
        hint.setText("Loading words…");
        timeLabel.setText(String.valueOf(duration));
        wpmLabel.setText("0");
        accuracyLabel.setText("100%");
        paceStatus.setVisible(challengeSource.equals("custom"));
        paceStatus.setText("Target: " + targetWpm + " WPM · Unsaved practice");
        String path = switch (challengeSource) {
            case "daily" -> "/api/daily/challenge";
            case "drill" -> "/api/coach/drill";
            default -> "/api/challenge?duration=" + duration + "&punctuation=" + (punctuation ? 1 : 0) + "&numbers=" + (numbers ? 1 : 0) + (challengeSource.equals("custom") ? "&custom=1" : "");
        };
        asyncGet(path).thenAccept(data -> Platform.runLater(() -> {
            if (current != requestId || !view.equals("test")) return;
            challenge = data;
            hint.setText("");
            buildPrompt();
            promptViewport.requestFocus();
        })).exceptionally(error -> { Platform.runLater(() -> {
            if (current == requestId) hint.setText(message(error));
        }); return null; });
    }

    private void typed() {
        if (challenge == null || done) return;
        if (!started && !typedText.isEmpty()) {
            started = true;
            startedAt = System.currentTimeMillis();
            deadline = startedAt + duration * 1000L;
            startRequest = asyncPost("/api/start", Map.of("token", Json.string(challenge, "token")));
            startRequest.exceptionally(error -> null);
            timer = new Timeline(new KeyFrame(javafx.util.Duration.millis(100), event -> {
                updateStats();
                if (System.currentTimeMillis() >= deadline) finishTest();
            }));
            timer.setCycleCount(Timeline.INDEFINITE);
            timer.play();
            hint.setText("");
        }
        renderPrompt();
        updateStats();
        if (typedText.length() >= Json.string(challenge, "text").length()) finishTest();
    }

    private void buildPrompt() {
        String source = Json.string(challenge, "text");
        glyphs.clear();
        prompt.getChildren().clear();
        for (int i = 0; i < source.length(); i++) {
            Text letter = new Text(String.valueOf(source.charAt(i)));
            letter.getStyleClass().add("remaining");
            letter.setMouseTransparent(true);
            glyphs.add(letter);
        }
        prompt.getChildren().addAll(glyphs);
        caret.setVisible(true);
        Platform.runLater(() -> {
            if (challenge != null) {
                moveCaret(false);
                if (!appearance.enabled("reducedMotion")) blink.play();
            }
        });
    }

    private void renderPrompt() {
        String source = Json.string(challenge, "text");
        int length = Math.min(typedText.length(), glyphs.size());
        for (int i = renderedLength; i < length; i++) {
            glyphs.get(i).getStyleClass().setAll(typedText.charAt(i) == source.charAt(i) ? "correct" : "incorrect");
        }
        for (int i = length; i < renderedLength; i++) glyphs.get(i).getStyleClass().setAll("remaining");
        renderedLength = length;
        moveCaret(true);
    }

    private void moveCaret(boolean animate) {
        if (glyphs.isEmpty()) return;
        promptViewport.applyCss();
        promptViewport.layout();
        int index = Math.min(typedText.length(), glyphs.size() - 1);
        Bounds position = glyphs.get(index).getBoundsInParent();
        double targetX = position.getMinX();
        double lineY = position.getMinY();
        if (typedText.length() == glyphs.size()) targetX = position.getMaxX();
        double lowestScroll = Math.min(0, promptViewport.getHeight() - prompt.getBoundsInLocal().getHeight());
        double targetScroll = Math.max(lowestScroll, Math.min(0, 76 - lineY));
        String shape = appearance.option("caret", "Line");
        caret.setWidth(shape.equals("Line") ? 3 : Math.max(4, position.getWidth()));
        caret.setHeight(shape.equals("Underline") ? 3 : appearance.fontSize() + 5);
        caret.setFill(appearance.theme() == SettingsStore.Theme.LIGHT
            ? javafx.scene.paint.Color.rgb(20, 20, 20, shape.equals("Block") ? 0.28 : 1)
            : javafx.scene.paint.Color.rgb(255, 255, 255, shape.equals("Block") ? 0.28 : 1));
        double caretY = lineY + (shape.equals("Underline") ? position.getHeight() - 3 : 0);
        blink.stop();
        caret.setOpacity(1);
        if (caretMovement != null) caretMovement.stop();
        int smoothness = appearance.number("caretSmoothness", 0, 0, 100);
        boolean sameLine = Math.abs(previousCaretLine - lineY) < 0.5;
        previousCaretLine = lineY;
        if (!animate || !sameLine || smoothness == 0 || appearance.enabled("reducedMotion")) {
            caret.setLayoutX(targetX);
        } else {
            caretMovement = new Timeline(new KeyFrame(javafx.util.Duration.millis(0.8 * smoothness),
                new KeyValue(caret.layoutXProperty(), targetX, Interpolator.EASE_OUT)));
            caretMovement.play();
        }
        caret.layoutYProperty().bind(prompt.translateYProperty().add(caretY));
        if (!animate || appearance.enabled("reducedMotion")) {
            if (movement != null) movement.stop();
            prompt.setTranslateY(targetScroll);
        } else if (movement == null || movement.getStatus() != javafx.animation.Animation.Status.RUNNING
            || Math.abs(scrollDestination - targetScroll) > 0.5) {
            if (movement != null) movement.stop();
            scrollDestination = targetScroll;
            movement = new Timeline(new KeyFrame(javafx.util.Duration.millis(75),
                new KeyValue(prompt.translateYProperty(), targetScroll, Interpolator.EASE_OUT)));
            movement.play();
        }
        if (!appearance.enabled("reducedMotion")) blink.playFromStart();
    }

    private void updateStats() {
        if (challenge == null) return;
        String source = Json.string(challenge, "text");
        String typed = typedText.toString();
        int correct = 0;
        for (int i = 0; i < Math.min(typed.length(), source.length()); i++) if (typed.charAt(i) == source.charAt(i)) correct++;
        if (started && !challengeSource.equals("custom")) speedTrace.record(Math.min(duration * 1000L, System.currentTimeMillis() - startedAt), correct);
        long elapsed = started ? Math.max(1, duration * 1000L - Math.max(0, deadline - System.currentTimeMillis())) : 1;
        timeLabel.setText(String.valueOf(started ? Math.max(0, (int) Math.ceil((deadline - System.currentTimeMillis()) / 1000.0)) : duration));
        wpmLabel.setText(String.valueOf(started ? Math.round(correct / 5.0 / (elapsed / 60000.0)) : 0));
        accuracyLabel.setText((typed.isEmpty() ? 100 : Math.round(correct * 100.0 / typed.length())) + "%");
    }

    private void finishTest() {
        if (done || challenge == null) return;
        done = true;
        timer.stop();
        blink.stop();
        caret.setVisible(false);
        int current = testGeneration;
        String token = Json.string(challenge, "token");
        String typed = typedText.toString();
        List<SpeedTrace.Point> trace = speedTrace.points(Math.min(duration * 1000L, System.currentTimeMillis() - startedAt));
        hint.setText("Calculating result…");
        startRequest.thenCompose(ignored -> asyncPost("/api/results", Map.of("token", token, "typed", typed)))
            .thenAccept(result -> Platform.runLater(() -> {
                if (current != testGeneration) return;
                if (view.equals("test")) showResults(result, trace);
                else { pendingResult = result; pendingTrace = trace; }
            })).exceptionally(error -> { Platform.runLater(() -> {
                if (current == testGeneration) hint.setText(message(error));
            }); return null; });
    }

    private void showResults(Map<String, Object> result, List<SpeedTrace.Point> trace) {
        view = "result";
        testPage = null;
        String mode = Json.string(result, "mode");
        VBox page = page("YOUR RESULT", mode.equals("daily") ? "Daily complete." : mode.equals("drill") ? "Drill complete." : "Test complete.", duration + " second test");
        HBox summary = new HBox(46,
            stat(metric(Json.decimal(result, "wpm"), "", false, true), "wpm"),
            stat(metric(Json.decimal(result, "accuracy"), "%", false, true), "accuracy"),
            stat(label(Json.integer(result, "correct") + "/" + Json.integer(result, "total"), "result-title"), "correct characters"));
        summary.getStyleClass().add("card");

        if (mode.equals("custom")) {
            double wpm = Json.decimal(result, "wpm");
            page.getChildren().addAll(summary,
                label("Target: " + targetWpm + " WPM · " + (wpm >= targetWpm ? "Target reached" : "Below target") + " · Unsaved practice", "muted"),
                new HBox(12, nav("Retry custom practice", this::showTest),
                    nav("Back to standard test", () -> { challengeSource = "normal"; showTest(); })));
            setPage(page);
            return;
        }

        NumberAxis timeAxis = new NumberAxis(0, duration, duration == 15 ? 3 : duration == 30 ? 5 : 10);
        timeAxis.setLabel("Time (seconds)");
        NumberAxis speedAxis = new NumberAxis();
        speedAxis.setLabel("WPM");
        speedAxis.setForceZeroInRange(true);
        LineChart<Number, Number> chart = new LineChart<>(timeAxis, speedAxis);
        chart.setAnimated(false);
        chart.setLegendVisible(false);
        chart.setCreateSymbols(true);
        chart.setVerticalGridLinesVisible(false);
        chart.setPrefHeight(280);
        chart.setMinHeight(240);
        chart.getStyleClass().add("speed-chart");
        XYChart.Series<Number, Number> series = new XYChart.Series<>();
        for (SpeedTrace.Point point : trace) {
            XYChart.Data<Number, Number> item = new XYChart.Data<>(point.seconds(), point.wpm());
            item.nodeProperty().addListener((property, oldNode, node) -> {
                if (node != null) Tooltip.install(node, new Tooltip(String.format("%.1fs · %.1f WPM", point.seconds(), point.wpm())));
            });
            series.getData().add(item);
        }
        chart.getData().add(series);
        VBox graph = new VBox(8, label("TYPING SPEED · 5 SECOND ROLLING WPM", "eyebrow"), chart);
        graph.getStyleClass().add("card");

        String saved = Boolean.TRUE.equals(result.get("saved"))
            ? Boolean.TRUE.equals(result.get("ranked")) ? "Saved to your profile · eligible for leaderboard" : "Practice result saved to your profile"
            : "Sign in to save results";
        HBox footer = new HBox(20, label(saved, "muted"), nav("New test ↗", () -> { challengeSource = "normal"; showTest(); }));
        if (mode.equals("daily")) footer.getChildren().add(nav("Daily progress", this::showDaily));
        if (mode.equals("drill")) footer.getChildren().add(nav("Coach", this::showCoach));
        if (username != null) footer.getChildren().add(nav("View my profile", this::showHistory));
        footer.setAlignment(Pos.CENTER_LEFT);
        page.getChildren().addAll(summary, graph, footer);
        ScrollPane scroll = new ScrollPane(page);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("results-scroll");
        setPage(scroll);
    }

    private void showLeaderboard() {
        if (view.equals("leaderboard")) return;
        view = "leaderboard";
        ++requestId;
        if (blink != null) blink.stop();
        VBox page = page("THE FASTEST FINGERS", "Leaderboard.", "Best result per typist for each time mode.");
        HBox modes = new HBox(8);
        for (int seconds : new int[] {15, 30, 60}) {
            Button button = nav(seconds + "s", () -> {
                if (boardDuration == seconds) return;
                boardDuration = seconds;
                view = "";
                showLeaderboard();
            });
            if (seconds == boardDuration) button.getStyleClass().add("selected");
            modes.getChildren().add(button);
        }
        VBox rows = new VBox(8, label("Loading leaderboard…", "muted"));
        rows.getStyleClass().add("card");
        page.getChildren().addAll(modes, rows);
        ScrollPane scroll = new ScrollPane(page);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("results-scroll");
        setPage(scroll);
        int selected = boardDuration;
        asyncGet("/api/leaderboard?duration=" + selected).thenAccept(data -> Platform.runLater(() -> {
            if (!view.equals("leaderboard") || selected != boardDuration) return;
            List<Object> results = Json.array(data.get("rows"));
            rows.getChildren().clear();
            if (results.isEmpty()) rows.getChildren().add(label("No scores yet. Be the first on the board.", "muted"));
            for (int i = 0; i < results.size(); i++) {
                Map<String, Object> row = Json.object(results.get(i));
                HBox entry = row("#" + (i + 1), Json.string(row, "username"), Json.decimal(row, "wpm") + " wpm", Json.decimal(row, "accuracy") + "%");
                entry.getStyleClass().add("clickable-row");
                entry.setOnMouseClicked(event -> { profileDuration = boardDuration; showProfile(Json.string(row, "username")); });
                rows.getChildren().add(entry);
            }
        })).exceptionally(error -> { Platform.runLater(() -> rows.getChildren().setAll(label(message(error), "error"))); return null; });
    }

    private void showHistory() {
        if (view.equals("profile") && username != null && username.equalsIgnoreCase(profileUsername)) return;
        if (username != null) { showProfile(username); return; }
        view = "profile";
        ++requestId;
        if (blink != null) blink.stop();
        VBox page = page("YOUR PROFILE", "Sign in to see your progress.", "Your saved tests and average speed will appear here.");
        page.getChildren().add(nav("Sign in", () -> auth(false)));
        setPage(page);
    }

    private void showProfiles() {
        if (view.equals("profiles")) return;
        view = "profiles";
        ++requestId;
        if (blink != null) blink.stop();
        VBox page = page("THE COMMUNITY", "Find typists.", "Search a username to see their profile and test history.");
        TextField search = new TextField();
        search.setPromptText("Search usernames");
        search.setText(profileSearchTerm);
        HBox.setHgrow(search, Priority.ALWAYS);
        VBox matches = new VBox(7, label("Searching…", "muted"));
        matches.getStyleClass().add("card");
        ScrollPane searchScroll = new ScrollPane(page);
        searchScroll.setFitToWidth(true);
        searchScroll.getStyleClass().add("results-scroll");
        Runnable lookup = () -> {
            if (root.getCenter() != searchScroll) return;
            int current = ++requestId;
            String query = search.getText().trim();
            profileSearchTerm = query;
            matches.getChildren().setAll(label("Searching…", "muted"));
            asyncGet("/api/users/search?q=" + URLEncoder.encode(query, StandardCharsets.UTF_8) + "&duration=" + profileDuration).thenAccept(data -> Platform.runLater(() -> {
                if (current != requestId || !view.equals("profiles")) return;
                matches.getChildren().clear();
                List<Object> users = Json.array(data.get("rows"));
                if (users.isEmpty()) matches.getChildren().add(label("No users found.", "muted"));
                for (Object item : users) {
                    Map<String, Object> user = Json.object(item);
                    Button match = nav(Json.string(user, "username") + "     ·     " + Json.decimal(user, "averageWpm") + " average WPM     ·     " + Json.integer(user, "testsCompleted") + " tests", () -> showProfile(Json.string(user, "username")));
                    match.getStyleClass().add("profile-match");
                    match.setMaxWidth(Double.MAX_VALUE);
                    matches.getChildren().add(match);
                }
            })).exceptionally(error -> { Platform.runLater(() -> {
                if (current == requestId) matches.getChildren().setAll(label(message(error), "error"));
            }); return null; });
        };
        search.setOnAction(event -> lookup.run());
        PauseTransition searchDelay = new PauseTransition(javafx.util.Duration.millis(260));
        searchDelay.setOnFinished(event -> lookup.run());
        search.textProperty().addListener((property, oldText, newText) -> searchDelay.playFromStart());
        HBox modes = new HBox(8, label("Test time", "muted"));
        modes.setAlignment(Pos.CENTER_LEFT);
        for (int seconds : new int[] {15, 30, 60}) {
            Button button = nav(seconds + "s", () -> {
                if (profileDuration == seconds) return;
                profileSearchTerm = search.getText().trim();
                profileDuration = seconds;
                view = "";
                showProfiles();
            });
            if (seconds == profileDuration) button.getStyleClass().add("selected");
            modes.getChildren().add(button);
        }
        HBox searchBar = new HBox(10, search, nav("Search", lookup));
        page.getChildren().addAll(modes, searchBar, matches);
        setPage(searchScroll);
        lookup.run();
    }

    private void launchSpecial(String mode) {
        challengeSource = mode;
        duration = 30;
        testPage = null;
        showTest();
    }

    private void showCoach() {
        if (view.equals("coach")) return;
        view = "coach";
        int current = ++requestId;
        VBox page = page("PERSONAL COACH", "Practice what slows you down.", "Your saved tests reveal the keys and words worth practicing.");
        ScrollPane scroll = new ScrollPane(page);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("results-scroll");
        setPage(scroll);
        if (username == null) { page.getChildren().add(nav("Sign in to see your coach", () -> auth(false))); return; }
        page.getChildren().add(label("Analyzing your tests…", "muted"));
        asyncGet("/api/coach").thenAccept(data -> Platform.runLater(() -> {
            if (current != requestId || !view.equals("coach")) return;
            page.getChildren().remove(page.getChildren().size() - 1);
            Map<String, Object> summary = Json.object(data.get("summary"));
            HBox totals = new HBox(35, stat(label(String.valueOf(Json.integer(summary, "tests")), "result-title"), "saved tests"),
                stat(label(Json.decimal(summary, "averageAccuracy") + "%", "result-title"), "average accuracy"));
            totals.getStyleClass().add("card");
            page.getChildren().add(totals);
            List<Object> keys = Json.array(data.get("keys"));
            List<Object> words = Json.array(data.get("words"));
            if (keys.isEmpty()) {
                page.getChildren().add(label("No errors recorded yet. Complete a test to build your practice map.", "muted"));
                return;
            }
            int max = Json.integer(Json.object(keys.get(0)), "errors");
            FlowPane keyMap = new FlowPane(10, 10);
            for (Object item : keys) {
                Map<String, Object> key = Json.object(item);
                String name = Json.string(key, "key");
                if (name.equals(" ")) name = "space";
                VBox tile = new VBox(7, label(name, "heat-key"), label(Json.integer(key, "errors") + " errors", "muted"));
                tile.getStyleClass().add("heat-tile");
                tile.setOpacity(0.55 + 0.45 * Json.integer(key, "errors") / Math.max(1.0, max));
                keyMap.getChildren().add(tile);
            }
            VBox keyCard = new VBox(15, label("KEY ERROR MAP", "eyebrow"), keyMap);
            keyCard.getStyleClass().add("card");
            page.getChildren().add(keyCard);
            FlowPane wordMap = new FlowPane(10, 10);
            for (Object item : words) {
                Map<String, Object> word = Json.object(item);
                VBox tile = new VBox(7, label(Json.string(word, "word"), "heat-key"), label(Json.integer(word, "errors") + " errors", "muted"));
                tile.getStyleClass().add("heat-tile");
                wordMap.getChildren().add(tile);
            }
            VBox wordCard = new VBox(15, label("WORD ERROR MAP", "eyebrow"), wordMap);
            wordCard.getStyleClass().add("card");
            page.getChildren().addAll(wordCard, nav("Start a targeted 30s drill ↗", () -> launchSpecial("drill")));
        })).exceptionally(error -> { Platform.runLater(() -> { if (current == requestId) page.getChildren().add(label(message(error), "error")); }); return null; });
    }

    private void showDaily() {
        if (view.equals("daily")) return;
        view = "daily";
        int current = ++requestId;
        VBox page = page("DAILY CHALLENGE", "One prompt, every day.", "A shared 30 second prompt for every local account.");
        ScrollPane scroll = new ScrollPane(page);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("results-scroll");
        setPage(scroll);
        if (username == null) { page.getChildren().add(nav("Sign in to play daily", () -> auth(false))); return; }
        page.getChildren().add(label("Loading today's challenge…", "muted"));
        asyncGet("/api/daily").thenAccept(data -> Platform.runLater(() -> {
            if (current != requestId || !view.equals("daily")) return;
            page.getChildren().remove(page.getChildren().size() - 1);
            int streak = Json.integer(data, "streak");
            int completed = Json.integer(data, "completed");
            int bestStreak = Json.integer(data, "bestStreak");
            HBox totals = new HBox(35, stat(label(streak + "", "result-title"), "day streak"),
                stat(label(completed + "", "result-title"), "daily challenges"));
            totals.getStyleClass().add("card");
            page.getChildren().add(totals);
            if (data.get("today") == null) page.getChildren().add(nav("Start today's 30s challenge ↗", () -> launchSpecial("daily")));
            else {
                Map<String, Object> today = Json.object(data.get("today"));
                page.getChildren().add(label("Today's result · " + Json.decimal(today, "wpm") + " WPM · " + Json.decimal(today, "accuracy") + "% accuracy", "settings-heading"));
            }
            FlowPane badges = new FlowPane(10, 10);
            for (int milestone : new int[] {1, 3, 7, 30}) {
                Label badge = label(milestone + (milestone == 1 ? " day starter" : " day streak"), "achievement");
                if (bestStreak < milestone) badge.setOpacity(0.45);
                badges.getChildren().add(badge);
            }
            VBox achievements = new VBox(13, label("ACHIEVEMENTS", "eyebrow"), badges);
            achievements.getStyleClass().add("card");
            page.getChildren().add(achievements);
            VBox leaders = new VBox(8, label("TODAY'S LEADERBOARD", "eyebrow"));
            leaders.getStyleClass().add("card");
            for (Object item : Json.array(data.get("leaderboard"))) {
                Map<String, Object> row = Json.object(item);
                leaders.getChildren().add(row("", Json.string(row, "username"), Json.decimal(row, "wpm") + " WPM", Json.decimal(row, "accuracy") + "%"));
            }
            if (leaders.getChildren().size() == 1) leaders.getChildren().add(label("No daily results yet.", "muted"));
            page.getChildren().add(leaders);
            VBox season = new VBox(8, label("SEASON · " + Json.string(data, "season"), "eyebrow"));
            season.getStyleClass().add("card");
            for (Object item : Json.array(data.get("seasonal"))) {
                Map<String, Object> row = Json.object(item);
                season.getChildren().add(row("", Json.string(row, "username"), Json.integer(row, "days") + " days", Json.decimal(row, "averageWpm") + " avg WPM"));
            }
            if (season.getChildren().size() == 1) season.getChildren().add(label("No results this month yet.", "muted"));
            page.getChildren().add(season);
        })).exceptionally(error -> { Platform.runLater(() -> { if (current == requestId) page.getChildren().add(label(message(error), "error")); }); return null; });
    }

    private String typingFontStyle() {
        String font = appearance.option("font", "Monospaced");
        if (!List.of("Monospaced", "DejaVu Sans Mono", "Liberation Mono", "Courier New").contains(font)
            || !Font.getFamilies().contains(font)) font = "Monospaced";
        return "-fx-font-family: '" + font + "'; -fx-font-size: " + appearance.fontSize() + "px;";
    }

    private void updateLiveStats() {
        if (liveStats == null) return;
        String[] flags = {"hideTimer", "hideWpm", "hideAccuracy"};
        for (int i = 0; i < flags.length; i++) {
            Node tile = liveStats.getChildren().get(i);
            tile.setVisible(!appearance.enabled(flags[i]));
            tile.setManaged(tile.isVisible());
        }
        liveStats.setManaged(liveStats.getChildren().stream().anyMatch(Node::isVisible));
        liveStats.setVisible(liveStats.isManaged());
    }

    private boolean blocksInput(char character, boolean mistake) {
        String mode = appearance.option("mistakes", "Allow mistakes");
        if (mode.equals("Stop on incorrect letter")) return mistake;
        if (!mode.equals("Require correct word")) return false;
        String source = Json.string(challenge, "text");
        int position = typedText.length();
        if (character != ' ' && position < source.length() - 1) return false;
        if (mistake) return true;
        int start = source.lastIndexOf(' ', position - 1) + 1;
        return !source.substring(start, position).contentEquals(typedText.subSequence(start, position));
    }

    private void playTypingSound(boolean mistake) {
        boolean errorCue = mistake && appearance.enabled("errorSound");
        if (!errorCue && !appearance.enabled("keySound")) return;
        int volume = appearance.number("volume", 50, 0, 100);
        if (volume == 0) return;
        soundPlayer.execute(() -> {
            int rate = 16000;
            byte[] samples = new byte[errorCue ? 720 : 240];
            for (int i = 0; i < samples.length; i++) {
                double phase = 2 * Math.PI * (errorCue ? 250 : 1100) * i / rate;
                samples[i] = (byte) (Math.sin(phase) * 90 * volume / 100 * (1.0 - (double) i / samples.length));
            }
            var format = new javax.sound.sampled.AudioFormat(rate, 8, 1, true, false);
            try (var line = javax.sound.sampled.AudioSystem.getSourceDataLine(format)) {
                line.open(format);
                line.start();
                line.write(samples, 0, samples.length);
                line.drain();
            } catch (javax.sound.sampled.LineUnavailableException | IllegalArgumentException ignored) {
                // Some desktop sessions have no audio output.
            }
        });
    }

    private void changeSetting(String key, String value) {
        appearance = appearance.with(key, value);
        applyAppearance();
        saveAppearance();
    }

    private VBox settingsCard(String title, Node... controls) {
        VBox card = new VBox(12, label(title, "settings-heading"));
        card.getStyleClass().add("card");
        card.getChildren().addAll(controls);
        return card;
    }

    private HBox settingRow(String title, Node control) {
        HBox row = new HBox(12, label(title, "form-label"), control);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private CheckBox settingToggle(String key, String title) {
        CheckBox toggle = new CheckBox(title);
        toggle.setSelected(appearance.enabled(key));
        toggle.setOnAction(event -> changeSetting(key, Boolean.toString(toggle.isSelected())));
        return toggle;
    }

    private ComboBox<String> settingChoice(String key, String fallback, String... choices) {
        ComboBox<String> box = new ComboBox<>();
        box.getItems().setAll(choices);
        String value = appearance.option(key, fallback);
        box.setValue(box.getItems().contains(value) ? value : fallback);
        box.setOnAction(event -> changeSetting(key, box.getValue()));
        return box;
    }

    private Slider settingSlider(String key, int fallback, int min, int max) {
        Slider slider = new Slider(min, max, appearance.number(key, fallback, min, max));
        slider.setShowTickLabels(true);
        slider.setMajorTickUnit(max / 4.0);
        PauseTransition delay = new PauseTransition(javafx.util.Duration.millis(300));
        delay.setOnFinished(event -> saveAppearance());
        slider.valueProperty().addListener((property, oldValue, value) -> {
            appearance = appearance.with(key, Integer.toString((int) Math.round(value.doubleValue())));
            applyAppearance();
            delay.playFromStart();
        });
        return slider;
    }

    private KeyCombination shortcut(String action) {
        String value = appearance.option("shortcut." + action, SHORTCUTS.get(action));
        if (value.isBlank()) return null;
        try { return KeyCombination.valueOf(value); }
        catch (IllegalArgumentException ignored) { return KeyCombination.valueOf(SHORTCUTS.get(action)); }
    }

    private void handleShortcut(KeyEvent event) {
        for (String action : SHORTCUTS.keySet()) {
            KeyCombination key = shortcut(action);
            if (key == null || !key.match(event)) continue;
            if (action.equals("settings")) showSettings();
            else if (!view.equals("test")) return;
            else if (action.equals("restart")) newTest();
            else timeButtons.get(Integer.parseInt(action.substring(0, 2))).fire();
            event.consume();
            return;
        }
    }

    private VBox shortcutSettings() {
        VBox card = settingsCard("Keyboard shortcuts");
        Label status = label("", "muted");
        for (String action : List.of("restart", "settings", "15s", "30s", "60s")) {
            String title = switch (action) {
                case "restart" -> "Restart test";
                case "settings" -> "Open settings";
                default -> "Switch to " + action;
            };
            TextField field = new TextField(appearance.option("shortcut." + action, SHORTCUTS.get(action)));
            Button save = nav("Set", () -> {
                String value = field.getText().trim();
                try {
                    if (!value.isEmpty()) {
                        KeyCombination key = KeyCombination.valueOf(value);
                        if (key.getControl() != KeyCombination.ModifierValue.DOWN
                            && key.getAlt() != KeyCombination.ModifierValue.DOWN
                            && key.getMeta() != KeyCombination.ModifierValue.DOWN
                            && key.getShortcut() != KeyCombination.ModifierValue.DOWN) {
                            status.setText("Use Ctrl, Alt, Meta, or Shortcut with a key.");
                            return;
                        }
                        for (String other : SHORTCUTS.keySet()) {
                            if (!other.equals(action) && key.equals(shortcut(other))) {
                                status.setText("That shortcut is already assigned.");
                                return;
                            }
                        }
                    }
                    changeSetting("shortcut." + action, value);
                    status.setText(title + (value.isEmpty() ? " shortcut disabled." : " shortcut saved."));
                } catch (IllegalArgumentException ignored) {
                    status.setText("Enter a shortcut such as Ctrl+R or Alt+1.");
                }
            });
            field.setOnAction(event -> save.fire());
            card.getChildren().add(settingRow(title, new HBox(8, field, save)));
        }
        card.getChildren().addAll(label("Leave blank and select Set to disable a shortcut.", "muted"), status);
        return card;
    }

    private void showSettings() {
        if (view.equals("settings")) return;
        view = "settings";
        ++requestId;
        if (blink != null) blink.stop();
        VBox page = page("PERSONALIZE HACKTYPE", "Make it yours.", "Choose a comfortable reading size and a theme that feels right.");

        VBox themeCard = new VBox(17, label("BACKGROUND", "eyebrow"), label("Select a color theme", "settings-heading"));
        themeCard.getStyleClass().add("card");
        HBox themes = new HBox(12);
        for (SettingsStore.Theme theme : SettingsStore.Theme.values()) {
            String name = switch (theme) {
                case LIGHT -> "☀  Light";
                case DARK -> "◐  Dark";
            };
            Button option = nav(name, () -> {
                appearance = new SettingsStore.Settings(theme, appearance.fontSize(), appearance.options());
                applyAppearance();
                saveAppearance();
                themes.getChildren().forEach(node -> node.getStyleClass().remove("selected"));
                themes.getChildren().stream().filter(node -> node instanceof Button selected && selected.getText().equals(name))
                    .findFirst().ifPresent(node -> node.getStyleClass().add("selected"));
            });
            option.getStyleClass().add("theme-option");
            if (theme == appearance.theme()) option.getStyleClass().add("selected");
            HBox.setHgrow(option, Priority.ALWAYS);
            option.setMaxWidth(Double.MAX_VALUE);
            themes.getChildren().add(option);
        }
        themeCard.getChildren().add(themes);

        Label sizeValue = label(appearance.fontSize() + " px", "settings-value");
        HBox sizeHeader = new HBox(12, label("Typing text size", "settings-heading"), sizeValue);
        sizeHeader.setAlignment(Pos.CENTER_LEFT);
        Slider size = new Slider(24, 44, appearance.fontSize());
        size.setShowTickMarks(true);
        size.setShowTickLabels(true);
        size.setMajorTickUnit(4);
        Label preview = label("the quick brown fox jumps over the lazy dog", "settings-preview");
        preview.setWrapText(true);
        preview.setStyle("-fx-font-size: " + appearance.fontSize() + "px;");
        PauseTransition saveDelay = new PauseTransition(javafx.util.Duration.millis(350));
        saveDelay.setOnFinished(event -> saveAppearance());
        size.valueProperty().addListener((property, oldValue, newValue) -> {
            int selected = Math.max(24, Math.min(44, (int) Math.round(newValue.doubleValue())));
            appearance = new SettingsStore.Settings(appearance.theme(), selected, appearance.options());
            sizeValue.setText(selected + " px");
            preview.setStyle(typingFontStyle());
            applyAppearance();
            saveDelay.playFromStart();
        });
        VBox fontCard = new VBox(20, label("TYPOGRAPHY", "eyebrow"), sizeHeader, size, preview);
        fontCard.getStyleClass().add("card");
        Slider spacing = settingSlider("lineSpacing", 7, 0, 20);
        ComboBox<String> fonts = settingChoice("font", "Monospaced", "Monospaced", "DejaVu Sans Mono", "Liberation Mono", "Courier New");
        fonts.valueProperty().addListener((property, oldFont, newFont) -> preview.setStyle(typingFontStyle()));
        preview.setStyle(typingFontStyle());
        fontCard.getChildren().addAll(settingRow("Typing font", fonts),
            settingRow("Line spacing", spacing),
            settingRow("Caret shape", settingChoice("caret", "Line", "Line", "Block", "Underline")),
            settingRow("Caret smoothness", settingSlider("caretSmoothness", 0, 0, 100)),
            label("0 moves instantly. Reduced motion overrides this setting.", "muted"));
        page.getChildren().addAll(themeCard, fontCard,
            settingsCard("Default test preset",
                settingRow("Duration", settingChoice("duration", "30", "15", "30", "60")),
                settingToggle("punctuation", "Include punctuation"),
                settingToggle("numbers", "Include numbers")),
            settingsCard("Focus and motion",
                settingToggle("hideTimer", "Hide timer"),
                settingToggle("hideWpm", "Hide live WPM"),
                settingToggle("hideAccuracy", "Hide live accuracy"),
                settingToggle("reducedMotion", "Reduce motion")),
            settingsCard("Typing behavior", settingChoice("mistakes", "Allow mistakes",
                "Allow mistakes", "Stop on incorrect letter", "Require correct word")),
            shortcutSettings(),
            settingsCard("Sound", settingToggle("keySound", "Typing sounds"),
                settingToggle("errorSound", "Error cue"),
                settingRow("Volume", settingSlider("volume", 50, 0, 100))),
            nav("Back to test ↗", this::showTest));
        ScrollPane scroll = new ScrollPane(page);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("results-scroll");
        setPage(scroll);
    }

    private void showProfile(String name) {
        view = "profile";
        int current = ++requestId;
        if (blink != null) blink.stop();
        profileUsername = name;
        profileData = null;
        profileHistory.clear();
        profileTrend.clear();
        profileLoadingMore = false;
        setPage(page("PROFILE", name, "Loading profile…"));
        asyncGet("/api/users/profile?username=" + URLEncoder.encode(name, StandardCharsets.UTF_8) + "&duration=" + profileDuration).thenAccept(data -> Platform.runLater(() -> {
            if (current != requestId || !view.equals("profile")) return;
            profileData = data;
            profileUsername = Json.string(data, "username");
            for (Object item : Json.array(data.get("history"))) profileHistory.add(Json.object(item));
            for (Object item : Json.array(data.get("trend"))) profileTrend.add(Json.object(item));
            profileHasMore = Boolean.TRUE.equals(data.get("hasMore"));
            renderProfile(0);
        })).exceptionally(error -> { Platform.runLater(() -> {
            if (current == requestId) setPage(page("PROFILE", name, message(error)));
        }); return null; });
    }

    private void renderProfile(double scrollPosition) {
        Map<String, Object> data = profileData;
        LocalDate joined = Instant.parse(Json.string(data, "joinedAt")).atZone(ZoneId.systemDefault()).toLocalDate();
        VBox page = page("TYPING PROFILE", Json.string(data, "username"), "Joined " + joined);
        HBox modes = new HBox(8, label("Test time", "muted"));
        modes.setAlignment(Pos.CENTER_LEFT);
        for (int seconds : new int[] {15, 30, 60}) {
            Button button = nav(seconds + "s", () -> {
                if (profileDuration == seconds) return;
                profileDuration = seconds;
                showProfile(profileUsername);
            });
            if (seconds == profileDuration) button.getStyleClass().add("selected");
            modes.getChildren().add(button);
        }
        page.getChildren().add(modes);
        HBox summary = new HBox(42,
            stat(metric(Json.decimal(data, "averageWpm"), "", false, scrollPosition == 0), "average WPM"),
            stat(metric(Json.decimal(data, "bestWpm"), "", false, scrollPosition == 0), "best WPM"),
            stat(metric(Json.integer(data, "testsCompleted"), "", true, scrollPosition == 0), "tests completed"));
        summary.getStyleClass().add("card");
        page.getChildren().add(summary);

        VBox about = new VBox(10, label("ABOUT", "eyebrow"));
        String description = Json.string(data, "about");
        Label aboutText = label(description.isBlank() ? "No about text yet." : description, "profile-about");
        aboutText.setWrapText(true);
        about.getChildren().add(aboutText);
        if (username != null && username.equalsIgnoreCase(profileUsername)) about.getChildren().add(nav("Edit about", this::editAbout));
        about.getStyleClass().add("card");
        page.getChildren().add(about);

        VBox history = new VBox(7, label("TEST HISTORY", "eyebrow"));
        history.getStyleClass().add("card");
        if (profileHistory.isEmpty()) history.getChildren().add(label("No tests yet.", "muted"));
        for (Map<String, Object> result : profileHistory) {
            LocalDate date = Instant.parse(Json.string(result, "createdAt")).atZone(ZoneId.systemDefault()).toLocalDate();
            String mode = Json.string(result, "mode");
            String kind = mode.equals("daily") ? "daily" : mode.equals("drill") ? "drill" : Json.integer(result, "ranked") == 0 ? "practice" : "";
            history.getChildren().add(row("#" + Json.integer(result, "testNumber"), Json.integer(result, "duration") + "s · " + date + (kind.isEmpty() ? "" : " · " + kind),
                Json.decimal(result, "wpm") + " wpm", Json.decimal(result, "accuracy") + "%"));
        }
        if (profileHasMore) history.getChildren().add(nav("Load older tests", this::loadMoreProfile));

        if (!profileTrend.isEmpty()) page.getChildren().add(profileChart());
        page.getChildren().add(history);
        ScrollPane scroll = new ScrollPane(page);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("results-scroll");
        setPage(scroll);
        Platform.runLater(() -> scroll.setVvalue(scrollPosition));
    }

    private VBox profileChart() {
        List<Map<String, Object>> ordered = new ArrayList<>(profileTrend);
        ordered.sort(Comparator.comparingInt(item -> Json.integer(item, "testNumber")));
        int first = Json.integer(ordered.get(0), "testNumber");
        int last = Json.integer(ordered.get(ordered.size() - 1), "testNumber");
        NumberAxis tests = new NumberAxis(Math.max(0, first - 1), Math.max(first + 1, last), Math.max(1, (last - first + 1) / 5));
        tests.setLabel("Test number");
        NumberAxis speed = new NumberAxis();
        speed.setLabel("WPM");
        speed.setForceZeroInRange(true);
        LineChart<Number, Number> chart = new LineChart<>(tests, speed);
        chart.setAnimated(false);
        chart.setCreateSymbols(ordered.size() <= 60);
        chart.setPrefHeight(280);
        chart.getStyleClass().add("speed-chart");
        XYChart.Series<Number, Number> scores = new XYChart.Series<>();
        scores.setName("Test WPM");
        XYChart.Series<Number, Number> averages = new XYChart.Series<>();
        averages.setName("Average WPM");
        for (Map<String, Object> result : ordered) {
            int test = Json.integer(result, "testNumber");
            XYChart.Data<Number, Number> score = new XYChart.Data<>(test, Json.decimal(result, "wpm"));
            score.nodeProperty().addListener((property, oldNode, node) -> {
                if (node != null) Tooltip.install(node, new Tooltip("Test #" + test + " · " + Json.decimal(result, "wpm") + " WPM"));
            });
            XYChart.Data<Number, Number> average = new XYChart.Data<>(test, Json.decimal(result, "averageWpm"));
            average.nodeProperty().addListener((property, oldNode, node) -> {
                if (node != null) Tooltip.install(node, new Tooltip("Test #" + test + " · " + Json.decimal(result, "averageWpm") + " average WPM"));
            });
            scores.getData().add(score);
            averages.getData().add(average);
        }
        chart.getData().add(scores);
        chart.getData().add(averages);
        VBox graph = new VBox(8, label("WPM BY TEST · RUNNING AVERAGE", "eyebrow"), chart);
        graph.getStyleClass().add("card");
        return graph;
    }

    private void loadMoreProfile() {
        if (profileLoadingMore) return;
        profileLoadingMore = true;
        int current = requestId;
        String name = profileUsername;
        int offset = profileHistory.size();
        asyncGet("/api/users/profile?username=" + URLEncoder.encode(name, StandardCharsets.UTF_8) + "&duration=" + profileDuration + "&offset=" + offset).thenAccept(data -> Platform.runLater(() -> {
            if (current != requestId || !view.equals("profile") || !name.equals(profileUsername)) return;
            profileLoadingMore = false;
            for (Object item : Json.array(data.get("history"))) profileHistory.add(Json.object(item));
            profileHasMore = Boolean.TRUE.equals(data.get("hasMore"));
            renderProfile(1);
        })).exceptionally(error -> { Platform.runLater(() -> { profileLoadingMore = false; showError(message(error)); }); return null; });
    }

    private void editAbout() {
        Dialog<ButtonType> dialog = dialog("Edit about");
        ButtonType save = new ButtonType("Save", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(save, ButtonType.CANCEL);
        TextArea text = new TextArea(Json.string(profileData, "about"));
        text.setWrapText(true);
        text.setPrefRowCount(5);
        text.setPrefColumnCount(35);
        dialog.getDialogPane().setContent(text);
        dialog.showAndWait().ifPresent(choice -> {
            if (choice != save) return;
            if (text.getText().length() > 280) { showError("About must be 280 characters or less"); return; }
            asyncPost("/api/me/about", Map.of("about", text.getText())).thenAccept(data -> Platform.runLater(() -> showProfile(username)))
                .exceptionally(error -> { Platform.runLater(() -> showError(message(error))); return null; });
        });
    }

    private HBox row(String first, String name, String speed, String accuracy) {
        Label nameLabel = label(name, "row-name");
        HBox.setHgrow(nameLabel, Priority.ALWAYS);
        HBox row = new HBox(20, label(first, "rank"), nameLabel, label(speed, "row-score"), label(accuracy, "muted"));
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("result-row");
        return row;
    }

    private CompletableFuture<Map<String, Object>> asyncGet(String path) {
        return CompletableFuture.supplyAsync(() -> request(path, null));
    }

    private CompletableFuture<Map<String, Object>> asyncPost(String path, Map<String, String> fields) {
        return CompletableFuture.supplyAsync(() -> request(path, fields));
    }

    private Map<String, Object> request(String path, Map<String, String> fields) {
        try {
            LocalApi.Response response = LocalApi.call(fields == null ? "GET" : "POST", path, fields, cookie);
            if (response.cookie() != null) cookie = response.cookie().split(";", 2)[0];
            Object parsed = Json.parse(response.body());
            if (response.status() >= 400) throw new IllegalStateException(Json.string(Json.object(parsed), "error"));
            if (parsed instanceof List<?>) return Map.of("rows", parsed);
            return Json.object(parsed);
        } catch (Exception error) { throw new RuntimeException(error); }
    }

    private String message(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null) current = current.getCause();
        return current.getMessage() == null ? "Something went wrong" : current.getMessage();
    }

    private void showError(String text) {
        Dialog<ButtonType> dialog = dialog("Hacktype");
        dialog.getDialogPane().setContentText(text);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.OK);
        dialog.show();
    }

    private Dialog<ButtonType> dialog(String title) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(title);
        dialog.getDialogPane().getStylesheets().add(Path.of("web/desktop.css").toUri().toString());
        dialog.getDialogPane().getStyleClass().add("theme-" + appearance.theme().name().toLowerCase(Locale.ROOT));
        return dialog;
    }
}
