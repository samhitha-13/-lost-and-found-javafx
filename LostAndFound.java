import javafx.animation.*;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.*;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.effect.DropShadow;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.StrokeLineCap;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Findly | Campus Lost & Found
 * Single-file JavaFX 21 application. No CSS files, no database, no server.
 * Data is saved with Java object serialization to findly-data.dat.
 */
public class LostAndFound extends Application {

    // =====================================================================
    //  1. DATA MODEL (everything saved to disk implements Serializable)
    // =====================================================================

    /** A request by someone to claim a found item. */
    static class Claim implements Serializable {
        private static final long serialVersionUID = 1L;
        String id = UUID.randomUUID().toString();
        String claimantId, claimantName, claimantContact, message, answer;
        String state = "PENDING";               // PENDING, APPROVED, REJECTED
        LocalDate date = LocalDate.now();
    }

    /** One lost or found report. status moves LOST -> FOUND -> CLAIMED -> RETURNED. */
    static class Item implements Serializable {
        private static final long serialVersionUID = 1L;
        String id = UUID.randomUUID().toString();
        String name, category, description, location, contact;   // location = MAIN location
        String subcategory, specificLocation;   // added later: null in old save files
        String reporterId, reporterName, photoPath;   // photoPath is a relative file path
        String status, originalType;                   // LOST / FOUND / CLAIMED / RETURNED
        LocalDate date, returnedDate;
        long created = System.currentTimeMillis();
        String verifyQuestion, verifyAnswer;           // private verification
        String finderContact, reviewerId;              // who reviews claims
        String pin, approvedClaimId;
        ArrayList<Claim> claims = new ArrayList<>();
    }

    /** Everything that is written to findly-data.dat. */
    static class Store implements Serializable {
        private static final long serialVersionUID = 1L;
        ArrayList<Item> items = new ArrayList<>();
        String userId = UUID.randomUUID().toString();
        String userName = "Student";
        boolean dark = false;
    }

    /** Not saved. One ranked Panic Match result. */
    static class MatchResult {
        Item item;
        int percent;
        List<String> reasons = new ArrayList<>();
    }

    enum Page { DASHBOARD, BROWSE, LOST, FOUND, PANIC, MY, SETTINGS }

    // =====================================================================
    //  2. CONSTANTS
    // =====================================================================

    static final String INDIGO = "#403B80", PURPLE = "#6558A8", TEAL = "#209D91",
            CORAL = "#D96B73", BLUE = "#3E7CB1";
    static final String GRAD = "linear-gradient(to right, #403B80, #6558A8)";
    static final String GRAD_TEAL = "linear-gradient(to right, #209D91, #2BB5A6)";
    static final String GRAD_CORAL = "linear-gradient(to right, #D96B73, #E5868D)";

    static final String OTHER_LOC = "Other / Not Listed";
    static final List<String> LOCATIONS = List.of("Administrative Block", "Library", "New Block", "Degree Block",
            "Canteen", "Auditorium", "Lawn Area", "Back Gate", "Front Gate", "Parking Area", OTHER_LOC);

    /** Main category -> its subcategories (insertion order is the order shown in the dropdowns). */
    static final Map<String, List<String>> CATEGORY_MAP = new LinkedHashMap<>();
    static {
        CATEGORY_MAP.put("College Essentials", List.of("ID Cards", "College Bags", "Books", "Notebooks", "Files and Folders"));
        CATEGORY_MAP.put("Stationery", List.of("Pens", "Pencils", "Highlighters", "Geometry Boxes", "Calculators", "Other Stationery"));
        CATEGORY_MAP.put("Electronics", List.of("Phones", "Earphones and Headphones", "Chargers and Cables",
                "Laptops and Tablets", "USB Drives", "Smartwatches", "Other Electronics"));
        CATEGORY_MAP.put("Personal Items", List.of("Wallets", "Keys", "Water Bottles", "Lunch Boxes", "Watches",
                "Spectacles", "Clothing and Accessories"));
        CATEGORY_MAP.put("Documents", List.of("Certificates", "ID Documents", "Printed Notes", "Other Documents"));
        CATEGORY_MAP.put("Sports and Recreation", List.of("Sports Equipment", "Musical Instruments", "Other Recreation Items"));
        CATEGORY_MAP.put("Other", List.of());
    }
    static final List<String> CATEGORIES = new ArrayList<>(CATEGORY_MAP.keySet());

    /** Category names used by the first version of Findly -> {new category, new subcategory}. */
    static final Map<String, String[]> OLD_CATEGORIES = Map.of(
            "ID & Cards", new String[]{"College Essentials", "ID Cards"},
            "Bags", new String[]{"College Essentials", "College Bags"},
            "Books", new String[]{"College Essentials", "Books"},
            "Keys", new String[]{"Personal Items", "Keys"},
            "Clothing", new String[]{"Personal Items", "Clothing and Accessories"},
            "Accessories", new String[]{"Personal Items", "Clothing and Accessories"},
            "Bottles", new String[]{"Personal Items", "Water Bottles"});

    static final Path DATA = Paths.get("findly-data.dat");
    static final String PHOTO_DIR = "findly-photos";
    static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);
    static final SecureRandom RNG = new SecureRandom();
    static final Set<String> STOP = Set.of("the", "and", "with", "for", "has", "have", "was", "were", "this",
            "that", "its", "near", "from", "some", "are", "not", "one", "very", "lost", "found", "last",
            "saw", "see", "any");

    // =====================================================================
    //  3. APPLICATION STATE
    // =====================================================================

    Store store;
    Stage stage;
    BorderPane root;
    ScrollPane scroller;
    Label toastLabel;
    Page current = Page.DASHBOARD;

    // Browse filters are kept in fields so they survive a refresh.
    String bQuery = "", bStatus = "ALL", bCat = "All categories", bLoc = "All locations";

    public static void main(String[] args) {
        launch(args);
    }

    @Override
    public void start(Stage primaryStage) {
        stage = primaryStage;
        store = loadStore();
        stage.setTitle("Findly | Campus Lost & Found");
        stage.setMinWidth(1100);
        stage.setMinHeight(680);
        buildShell();
        stage.show();
    }

    // =====================================================================
    //  4. PERSISTENCE (Java serialization)
    // =====================================================================

    Store loadStore() {
        if (Files.exists(DATA)) {
            Store loaded = null;
            try (ObjectInputStream in = new ObjectInputStream(new BufferedInputStream(Files.newInputStream(DATA)))) {
                Object o = in.readObject();
                if (o instanceof Store s) loaded = s;
            } catch (Exception e) {
                loaded = null;
            }
            // The stream is closed here, so the file can safely be replaced below.
            if (loaded != null) {
                if (loaded.userId == null) loaded.userId = UUID.randomUUID().toString();
                if (loaded.userName == null) loaded.userName = "Student";
                if (migrate(loaded)) {
                    // Old save file detected: keep a one-time backup, then store the upgraded version.
                    try {
                        Files.copy(DATA, Paths.get("findly-data.before-upgrade.bak"), StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException ignored) { }
                    writeStore(loaded);
                }
                return loaded;
            }
            // Unreadable file: keep a backup copy and start fresh instead of crashing.
            try {
                Files.move(DATA, Paths.get("findly-data.corrupt.bak"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) { }
        }
        Store s = new Store();
        s.items = seedItems();
        writeStore(s);
        return s;
    }

    /** Upgrades records from older save files. Returns true if anything was changed. */
    static boolean migrate(Store s) {
        boolean changed = false;
        if (s.items == null) { s.items = new ArrayList<>(); changed = true; }
        for (Item it : s.items) changed |= normalizeItem(it);
        return changed;
    }

    static boolean normalizeItem(Item it) {
        boolean ch = false;
        if (it.name == null || it.name.isBlank()) { it.name = "Unnamed item"; ch = true; }
        if (it.status == null) { it.status = "LOST"; ch = true; }
        if (it.originalType == null) { it.originalType = it.status.equals("LOST") ? "LOST" : "FOUND"; ch = true; }
        if (it.description == null) { it.description = ""; ch = true; }
        if (it.date == null) { it.date = LocalDate.now(); ch = true; }
        if (it.claims == null) { it.claims = new ArrayList<>(); ch = true; }
        for (Claim c : it.claims) {
            if (c.id == null) { c.id = UUID.randomUUID().toString(); ch = true; }
            if (c.state == null) { c.state = "PENDING"; ch = true; }
            if (c.date == null) { c.date = LocalDate.now(); ch = true; }
            if (c.claimantName == null) { c.claimantName = "Unknown"; ch = true; }
            if (c.message == null) { c.message = ""; ch = true; }
            if (c.answer == null) { c.answer = ""; ch = true; }
        }

        // Location: old records used one free "location" value (e.g. "Main Block").
        // If it is not one of the new main locations, keep the old text as the specific location.
        if (it.specificLocation == null) { it.specificLocation = ""; ch = true; }
        if (it.location == null || it.location.isBlank()) {
            it.location = OTHER_LOC;
            ch = true;
        } else if (!LOCATIONS.contains(it.location)) {
            if (it.specificLocation.isBlank()) it.specificLocation = it.location;
            it.location = OTHER_LOC;
            ch = true;
        }

        // Category: map old names onto the new main category + subcategory.
        if (it.category == null || it.category.isBlank()) {
            it.category = "Other";
            ch = true;
        } else if (!CATEGORY_MAP.containsKey(it.category)) {
            String[] m = OLD_CATEGORIES.get(it.category);
            if (m != null) {
                it.category = m[0];
                if (it.subcategory == null || it.subcategory.isBlank()) it.subcategory = m[1];
            } else {
                it.description = (it.description.isBlank() ? "" : it.description + " ")
                        + "(Original category: " + it.category + ")";
                it.category = "Other";
            }
            ch = true;
        }
        if (it.subcategory != null && !CATEGORY_MAP.get(it.category).contains(it.subcategory)) {
            it.subcategory = null;
            ch = true;
        }
        return ch;
    }

    void saveStore() {
        if (!writeStore(store)) toast("Could not save data to " + DATA.toAbsolutePath());
    }

    /** Writes to a temp file first, then replaces the real file, so a crash cannot corrupt it. */
    static boolean writeStore(Store s) {
        Path tmp = Paths.get("findly-data.tmp");
        try (ObjectOutputStream out = new ObjectOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp)))) {
            out.writeObject(s);
        } catch (IOException e) {
            return false;
        }
        try {
            Files.move(tmp, DATA, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    static Item sample(String name, String cat, String sub, String desc, String loc, String spec, String type,
                       int daysAgo, String q, String a) {
        Item it = new Item();
        it.name = name; it.category = cat; it.subcategory = sub; it.description = desc;
        it.location = loc; it.specificLocation = spec;
        it.status = type; it.originalType = type;
        it.date = LocalDate.now().minusDays(daysAgo);
        it.created = System.currentTimeMillis() - daysAgo * 86_400_000L;
        it.reporterId = "sample"; it.reporterName = "Campus Desk";
        it.contact = "desk@campus.example";
        if (type.equals("FOUND")) it.reviewerId = "sample";
        it.verifyQuestion = q; it.verifyAnswer = a;
        return it;
    }

    static ArrayList<Item> seedItems() {
        ArrayList<Item> l = new ArrayList<>();
        l.add(sample("Wireless Headphones", "Electronics", "Earphones and Headphones",
                "Black over-ear wireless headphones with a small scratch on the left cup.",
                "Library", "2nd floor, near the reading section", "LOST", 5, null, null));
        l.add(sample("Blue Notebook", "College Essentials", "Notebooks",
                "Blue spiral notebook with a sticker on the cover. Notes inside.",
                "Canteen", "Near the water dispenser", "FOUND", 3, "What subject are the notes for?", "Operating Systems"));
        l.add(sample("Student ID Card", "College Essentials", "ID Cards",
                "Student ID card in a clear plastic holder.",
                "Administrative Block", "Ground floor, outside the office", "FOUND", 2,
                "Which department is printed on the card?", "Mechanical"));
        l.add(sample("Steel Water Bottle", "Personal Items", "Water Bottles",
                "Silver steel water bottle with a green cap and dents near the base.",
                "Lawn Area", "Near the benches by the tree", "LOST", 1, null, null));
        l.add(sample("Scientific Calculator", "Stationery", "Calculators",
                "Black scientific calculator, name scratched on the back.",
                "New Block", "Room 204, last bench", "FOUND", 4, "Which brand is the calculator?", "Casio"));
        l.add(sample("Car Keys with Red Tag", "Personal Items", "Keys",
                "Two keys on a ring with a red tag and a small torch.",
                "Parking Area", "Near the first row of bikes", "LOST", 6, null, null));
        Item r = sample("Black Umbrella", "Personal Items", "Clothing and Accessories",
                "Foldable black umbrella with a wooden handle.",
                "Auditorium", "Entrance lobby", "FOUND", 9, null, null);
        r.status = "RETURNED";
        r.returnedDate = LocalDate.now().minusDays(7);
        l.add(r);
        return l;
    }

    // =====================================================================
    //  5. THEME + STYLE HELPERS
    // =====================================================================

    boolean dark() { return store.dark; }
    String bg() { return dark() ? "#171827" : "#F3F4F8"; }
    String card() { return dark() ? "#222438" : "#FFFFFF"; }
    String text() { return dark() ? "#ECEBFA" : "#29264C"; }
    String muted() { return dark() ? "#A19FC2" : "#6F6C8F"; }
    String border() { return dark() ? "#34365A" : "#E3E4EE"; }
    String field() { return dark() ? "#1B1C2E" : "#F7F8FC"; }

    static String rgba(String hex, double a) {
        Color c = Color.web(hex);
        return String.format(Locale.US, "rgba(%d,%d,%d,%.2f)", (int) Math.round(c.getRed() * 255),
                (int) Math.round(c.getGreen() * 255), (int) Math.round(c.getBlue() * 255), a);
    }

    static String statusColor(String s) {
        return switch (s) {
            case "LOST" -> CORAL;
            case "FOUND" -> TEAL;
            case "CLAIMED" -> PURPLE;
            default -> BLUE;
        };
    }

    static String icon(String cat) {
        return switch (cat == null ? "" : cat) {
            case "College Essentials" -> "🎒";
            case "Stationery" -> "📏";
            case "Electronics" -> "🎧";
            case "Personal Items" -> "👜";
            case "Documents" -> "📄";
            case "Sports and Recreation" -> "⚽";
            default -> "📦";
        };
    }

    /** Null-safe string (old save files can contain nulls). */
    static String nz(String s) { return s == null ? "" : s; }

    /** "Electronics · Phones" (or just the main category). */
    static String categoryLine(Item it) {
        return nz(it.subcategory).isBlank() ? it.category : it.category + " · " + it.subcategory;
    }

    static String specificHint(String loc) {
        if (loc == null) return "Optional: floor, room or nearby landmark";
        return switch (loc) {
            case "Library" -> "e.g. 2nd floor, near the reading section";
            case "Canteen" -> "e.g. Near the water dispenser";
            case "Administrative Block" -> "e.g. Ground floor, outside the office";
            case OTHER_LOC -> "Describe where it was, e.g. behind the sports shed";
            default -> "e.g. Floor, room number or nearby landmark";
        };
    }

    Label lbl(String t, double size, boolean bold, String color) {
        Label l = new Label(t);
        l.setStyle("-fx-font-family:'Segoe UI'; -fx-font-size:" + size + "px; -fx-font-weight:"
                + (bold ? "bold" : "normal") + "; -fx-text-fill:" + color + ";");
        return l;
    }

    /** Same as lbl but wraps long text. */
    Label wl(String t, double size, boolean bold, String color) {
        Label l = lbl(t, size, bold, color);
        l.setWrapText(true);
        return l;
    }

    Label pill(String t, String color) {
        Label l = new Label(t);
        l.setStyle("-fx-background-color:" + color + "; -fx-background-radius:20; -fx-text-fill:white;"
                + "-fx-font-size:10.5px; -fx-font-weight:bold; -fx-font-family:'Segoe UI'; -fx-padding:3 10;");
        return l;
    }

    Button btn(String text, String bg, String fg, String bd) {
        Button b = new Button(text);
        b.setStyle("-fx-background-color:" + bg + "; -fx-text-fill:" + fg + "; -fx-background-radius:12;"
                + "-fx-border-radius:12; -fx-border-color:" + bd + "; -fx-padding:10 20;"
                + "-fx-font-family:'Segoe UI'; -fx-font-size:13px; -fx-font-weight:bold; -fx-cursor:hand;");
        b.setOnMouseEntered(e -> { b.setOpacity(0.88); b.setTranslateY(-1); });
        b.setOnMouseExited(e -> { b.setOpacity(1); b.setTranslateY(0); });
        return b;
    }

    String cardStyle() {
        return "-fx-background-color:" + card() + "; -fx-background-radius:18; -fx-border-radius:18;"
                + "-fx-border-color:" + border() + "; -fx-border-width:1;";
    }

    DropShadow shadow(boolean hover) {
        return new DropShadow(hover ? 22 : 12, 0, hover ? 8 : 4,
                dark() ? Color.rgb(0, 0, 0, 0.35) : Color.rgb(64, 59, 128, hover ? 0.20 : 0.09));
    }

    VBox cardBox(double spacing, Node... kids) {
        VBox v = new VBox(spacing, kids);
        v.setPadding(new Insets(20));
        v.setStyle(cardStyle());
        v.setEffect(shadow(false));
        return v;
    }

    VBox page(Node... kids) {
        VBox v = new VBox(22, kids);
        v.setPadding(new Insets(28, 32, 36, 32));
        v.setStyle("-fx-background-color:" + bg() + ";");
        return v;
    }

    Node pageHeader(String title, String sub) {
        return new VBox(4, lbl(title, 26, true, text()), wl(sub, 14, false, muted()));
    }

    VBox field(String label, Node input) {
        return new VBox(6, lbl(label, 12.5, true, muted()), input);
    }

    Label errLabel() {
        Label l = wl("", 12.5, true, CORAL);
        l.setVisible(false);
        l.setManaged(false);
        return l;
    }

    void showErr(Label l, String m) {
        l.setText("⚠  " + m);
        l.setVisible(true);
        l.setManaged(true);
    }

    Node infoBar(String t, String color) {
        Label l = wl(t, 13, false, text());
        HBox h = new HBox(l);
        h.setPadding(new Insets(12, 16, 12, 16));
        h.setStyle("-fx-background-color:" + rgba(color, 0.12) + "; -fx-background-radius:12;"
                + "-fx-border-color:" + rgba(color, 0.4) + "; -fx-border-radius:12;");
        return h;
    }

    Node emptyState(String emoji, String title, String sub, Button action) {
        VBox v = new VBox(10, lbl(emoji, 46, false, text()), lbl(title, 18, true, text()), wl(sub, 13.5, false, muted()));
        if (action != null) v.getChildren().add(action);
        v.setAlignment(Pos.CENTER);
        v.setPadding(new Insets(44));
        v.setMaxWidth(Double.MAX_VALUE);
        v.setStyle("-fx-background-color:" + rgba(PURPLE, dark() ? 0.10 : 0.06)
                + "; -fx-background-radius:18; -fx-border-color:" + border()
                + "; -fx-border-radius:18; -fx-border-style:dashed;");
        return v;
    }

    // ---------- inputs ----------

    String inputStyle(boolean focused) {
        return "-fx-control-inner-background:" + field() + "; -fx-background-color:" + field()
                + "; -fx-background-insets:0; -fx-text-fill:" + text() + "; -fx-prompt-text-fill:" + muted()
                + "; -fx-background-radius:10; -fx-border-radius:10; -fx-border-color:" + (focused ? PURPLE : border())
                + "; -fx-padding:10 12; -fx-font-size:13px; -fx-font-family:'Segoe UI';"
                + "-fx-highlight-fill:" + PURPLE + "; -fx-faint-focus-color:transparent; -fx-focus-color:transparent;";
    }

    TextField input(String prompt) {
        TextField t = new TextField();
        t.setPromptText(prompt);
        t.setStyle(inputStyle(false));
        t.focusedProperty().addListener((o, a, f) -> t.setStyle(inputStyle(f)));
        return t;
    }

    TextArea area(String prompt, int rows) {
        TextArea t = new TextArea();
        t.setPromptText(prompt);
        t.setPrefRowCount(rows);
        t.setWrapText(true);
        t.setStyle(inputStyle(false));
        t.focusedProperty().addListener((o, a, f) -> t.setStyle(inputStyle(f)));
        return t;
    }

    /** ListCell that follows the current theme (used by ComboBoxes). */
    class ThemedCell extends ListCell<String> {
        final ComboBox<String> owner;
        final boolean isButton;
        ThemedCell(ComboBox<String> owner, boolean isButton) { this.owner = owner; this.isButton = isButton; }
        @Override
        protected void updateItem(String s, boolean empty) {
            super.updateItem(s, empty);
            if (empty || s == null) {
                setText(isButton ? owner.getPromptText() : null);
                setStyle("-fx-text-fill:" + muted() + "; -fx-font-family:'Segoe UI'; -fx-font-size:13px;"
                        + (isButton ? "" : "-fx-background-color:" + card() + ";"));
            } else {
                setText(s);
                setStyle("-fx-text-fill:" + text() + "; -fx-font-family:'Segoe UI'; -fx-font-size:13px;"
                        + (isButton ? "" : "-fx-background-color:" + card() + "; -fx-padding:8 12;"));
            }
        }
    }

    ComboBox<String> combo(List<String> items, String prompt) {
        ComboBox<String> c = new ComboBox<>();
        c.getItems().addAll(items);
        c.setPromptText(prompt);
        c.setMaxWidth(Double.MAX_VALUE);
        c.setStyle("-fx-background-color:" + field() + "; -fx-background-radius:10; -fx-border-color:" + border()
                + "; -fx-border-radius:10; -fx-padding:3 4;");
        c.setButtonCell(new ThemedCell(c, true));
        c.setCellFactory(lv -> new ThemedCell(c, false));
        return c;
    }

    DatePicker datePicker() {
        DatePicker d = new DatePicker(LocalDate.now());
        d.setEditable(false);
        d.setMaxWidth(Double.MAX_VALUE);
        d.setStyle("-fx-background-color:" + field() + "; -fx-background-radius:10; -fx-border-color:" + border()
                + "; -fx-border-radius:10; -fx-padding:3 4;");
        d.getEditor().setStyle("-fx-background-color:transparent; -fx-text-fill:" + text() + "; -fx-font-size:13px;");
        d.setDayCellFactory(p -> new DateCell() {
            @Override
            public void updateItem(LocalDate item, boolean empty) {
                super.updateItem(item, empty);
                setDisable(empty || item.isAfter(LocalDate.now()));
            }
        });
        return d;
    }

    List<String> withFirst(String first, List<String> rest) {
        List<String> l = new ArrayList<>();
        l.add(first);
        l.addAll(rest);
        return l;
    }

    String contactProblem(String s) {
        if (s == null || s.isBlank()) return "Please enter contact details.";
        String digits = s.replaceAll("\\D", "");
        if (!s.contains("@") && digits.length() < 7) return "Enter a valid email address or phone number.";
        return null;
    }

    void toast(String m) {
        if (toastLabel == null) return;
        toastLabel.setText(m);
        toastLabel.setVisible(true);
        toastLabel.setOpacity(0);
        FadeTransition in = new FadeTransition(Duration.millis(200), toastLabel);
        in.setToValue(1);
        PauseTransition hold = new PauseTransition(Duration.seconds(2.6));
        FadeTransition out = new FadeTransition(Duration.millis(300), toastLabel);
        out.setToValue(0);
        out.setOnFinished(e -> toastLabel.setVisible(false));
        new SequentialTransition(in, hold, out).play();
    }

    // =====================================================================
    //  6. SHELL: SIDEBAR + NAVIGATION
    // =====================================================================

    void buildShell() {
        root = new BorderPane();
        root.setStyle("-fx-background-color:" + bg() + ";");
        scroller = new ScrollPane();
        scroller.setFitToWidth(true);
        scroller.setStyle("-fx-background:" + bg() + "; -fx-background-color:" + bg()
                + "; -fx-padding:0; -fx-focus-color:transparent; -fx-faint-focus-color:transparent;");
        toastLabel = new Label();
        toastLabel.setVisible(false);
        toastLabel.setMouseTransparent(true);
        toastLabel.setStyle("-fx-background-color:#29264C; -fx-text-fill:white; -fx-background-radius:24;"
                + "-fx-padding:11 22; -fx-font-size:13.5px; -fx-font-weight:bold; -fx-font-family:'Segoe UI';");
        toastLabel.setEffect(new DropShadow(16, Color.rgb(0, 0, 0, 0.3)));
        StackPane.setAlignment(toastLabel, Pos.BOTTOM_CENTER);
        StackPane.setMargin(toastLabel, new Insets(0, 0, 30, 0));
        root.setCenter(new StackPane(scroller, toastLabel));
        root.setLeft(buildSidebar());
        if (stage.getScene() == null) stage.setScene(new Scene(root, 1280, 800));
        else stage.getScene().setRoot(root);
        navigate(current);
    }

    void navigate(Page p) {
        current = p;
        root.setLeft(buildSidebar());
        Node content = switch (p) {
            case DASHBOARD -> pageDashboard();
            case BROWSE -> pageBrowse();
            case LOST -> pageReport("LOST");
            case FOUND -> pageReport("FOUND");
            case PANIC -> pagePanic();
            case MY -> pageMyReports();
            case SETTINGS -> pageSettings();
        };
        scroller.setContent(content);
        scroller.setVvalue(0);
    }

    /** Rebuilds the current page but keeps the scroll position. */
    void refreshCurrent() {
        double v = scroller.getVvalue();
        navigate(current);
        Platform.runLater(() -> scroller.setVvalue(v));
    }

    Node logoMark(double s) {
        Region r = new Region();
        r.setPrefSize(s, s);
        r.setMinSize(s, s);
        r.setMaxSize(s, s);
        r.setStyle("-fx-background-color: linear-gradient(to bottom right, #209D91, #6558A8); -fx-background-radius:"
                + (s * 0.3) + ";");
        Circle c = new Circle(s * 0.2);
        c.setFill(Color.TRANSPARENT);
        c.setStroke(Color.WHITE);
        c.setStrokeWidth(s * 0.075);
        c.setTranslateX(-s * 0.05);
        c.setTranslateY(-s * 0.05);
        Line h = new Line(0, 0, s * 0.16, s * 0.16);
        h.setStroke(Color.WHITE);
        h.setStrokeWidth(s * 0.085);
        h.setStrokeLineCap(StrokeLineCap.ROUND);
        h.setTranslateX(s * 0.14);
        h.setTranslateY(s * 0.14);
        return new StackPane(r, c, h);
    }

    Node buildSidebar() {
        VBox sb = new VBox(6);
        sb.setPrefWidth(250);
        sb.setMinWidth(250);
        sb.setMaxWidth(250);
        sb.setPadding(new Insets(24, 16, 20, 16));
        sb.setStyle("-fx-background-color: linear-gradient(to bottom, #403B80, #2B2863);");

        HBox brand = new HBox(12, logoMark(44),
                new VBox(0, lbl("Findly", 22, true, "white"), lbl("Campus Lost & Found", 11, false, "#B9B6E6")));
        brand.setAlignment(Pos.CENTER_LEFT);
        brand.setPadding(new Insets(0, 8, 22, 8));
        sb.getChildren().add(brand);

        sb.getChildren().addAll(
                navBtn("🏠", "Dashboard", Page.DASHBOARD),
                navBtn("🔍", "Browse Items", Page.BROWSE),
                navBtn("📣", "Report Lost Item", Page.LOST),
                navBtn("📦", "Report Found Item", Page.FOUND),
                navBtn("⚡", "Panic Match", Page.PANIC),
                navBtn("📋", "My Reports", Page.MY),
                navBtn("⚙", "Settings", Page.SETTINGS));

        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);
        sb.getChildren().add(spacer);

        long active = store.items.stream().filter(i -> !i.status.equals("RETURNED")).count();
        VBox info = new VBox(2, lbl(store.items.size() + " reports saved", 13, true, "white"),
                lbl(active + " still open · stored locally", 11.5, false, "#B9B6E6"));
        info.setPadding(new Insets(12, 14, 12, 14));
        info.setStyle("-fx-background-color:rgba(255,255,255,0.08); -fx-background-radius:12;");
        sb.getChildren().add(info);

        Button theme = btn(dark() ? "☀  Light mode" : "🌙  Dark mode", "rgba(255,255,255,0.14)", "white", "transparent");
        theme.setMaxWidth(Double.MAX_VALUE);
        theme.setOnAction(e -> {
            store.dark = !store.dark;
            saveStore();
            buildShell();
        });
        VBox.setMargin(theme, new Insets(8, 0, 0, 0));
        sb.getChildren().add(theme);
        return sb;
    }

    Button navBtn(String icon, String label, Page p) {
        boolean act = current == p;
        Button b = new Button(icon + "   " + label);
        b.setMaxWidth(Double.MAX_VALUE);
        b.setAlignment(Pos.CENTER_LEFT);
        String base = "-fx-background-radius:12; -fx-padding:11 16; -fx-font-size:14px; -fx-font-family:'Segoe UI';"
                + "-fx-cursor:hand; -fx-text-fill:" + (act ? "white" : "#CFCDEE") + "; -fx-font-weight:"
                + (act ? "bold" : "normal") + ";";
        String normal = base + "-fx-background-color:" + (act ? "rgba(255,255,255,0.20)" : "transparent") + ";";
        String hover = base + "-fx-background-color:rgba(255,255,255,0.12);";
        b.setStyle(normal);
        b.setOnMouseEntered(e -> { if (!act) b.setStyle(hover); });
        b.setOnMouseExited(e -> b.setStyle(normal));
        b.setOnAction(e -> navigate(p));
        return b;
    }

    // =====================================================================
    //  7. ITEM CARDS
    // =====================================================================

    Image loadPhoto(String rel, double size) {
        if (rel == null || rel.isBlank()) return null;
        try {
            Path p = Paths.get(rel);
            if (!Files.exists(p)) return null;
            return new Image(p.toUri().toString(), size * 2, size * 2, true, true);
        } catch (Exception e) {
            return null;
        }
    }

    Node thumb(Item it, double size) {
        String sc = statusColor(it.status);
        double arc = size * 0.26;
        StackPane sp = new StackPane();
        sp.setPrefSize(size, size);
        sp.setMinSize(size, size);
        sp.setMaxSize(size, size);
        sp.setStyle("-fx-background-color:" + (dark() ? "#2C2E4A" : "white") + "; -fx-background-radius:" + arc
                + "; -fx-border-color:" + rgba(sc, 0.35) + "; -fx-border-radius:" + arc + ";");
        Image img = loadPhoto(it.photoPath, size);
        if (img != null) {
            ImageView iv = new ImageView(img);
            iv.setFitWidth(size);
            iv.setFitHeight(size);
            iv.setPreserveRatio(true);
            sp.getChildren().add(iv);
            Rectangle clip = new Rectangle(size, size);
            clip.setArcWidth(arc * 2);
            clip.setArcHeight(arc * 2);
            sp.setClip(clip);
        } else {
            sp.getChildren().add(lbl(icon(it.category), size * 0.5, false, text()));
        }
        return sp;
    }

    Node itemCard(Item it, MatchResult m) {
        String sc = statusColor(it.status);
        StackPane banner = new StackPane(thumb(it, 84));
        banner.setPrefHeight(120);
        banner.setMinHeight(120);
        banner.setCursor(Cursor.HAND);
        banner.setStyle("-fx-background-color:" + rgba(sc, dark() ? 0.22 : 0.12) + "; -fx-background-radius:16 16 0 0;");
        Label st = pill(it.status, sc);
        StackPane.setAlignment(st, Pos.TOP_RIGHT);
        StackPane.setMargin(st, new Insets(10));
        banner.getChildren().add(st);
        banner.setOnMouseClicked(e -> openDetails(it));

        VBox body = new VBox(6);
        body.setPadding(new Insets(14));
        body.getChildren().addAll(
                wl(it.name, 15.5, true, text()),
                wl(icon(it.category) + "  " + categoryLine(it), 12.5, false, muted()),
                wl("📍  " + it.location, 12.5, false, muted()));
        if (!nz(it.specificLocation).isBlank()) {
            body.getChildren().add(wl("🧭  " + it.specificLocation, 12, false, muted()));
        }
        body.getChildren().add(lbl("📅  " + FMT.format(it.date), 12.5, false, muted()));

        if (m != null) {
            String mc = m.percent >= 70 ? TEAL : (m.percent >= 40 ? PURPLE : "#C98A2B");
            String word = m.percent >= 70 ? "Strong match" : (m.percent >= 40 ? "Possible match" : "Weak match");
            ProgressBar pb = new ProgressBar(m.percent / 100.0);
            pb.setMaxWidth(Double.MAX_VALUE);
            pb.setStyle("-fx-accent:" + mc + ";");
            HBox row = new HBox(8, lbl(m.percent + "%", 15, true, mc), pill(word, mc));
            row.setAlignment(Pos.CENTER_LEFT);
            body.getChildren().addAll(row, pb, wl("Matched on: " + String.join(", ", m.reasons), 11.5, false, muted()));
        }

        Button view = btn("View Details", "transparent", sc, sc);
        view.setMaxWidth(Double.MAX_VALUE);
        view.setOnAction(e -> openDetails(it));
        VBox.setMargin(view, new Insets(6, 0, 0, 0));
        body.getChildren().add(view);

        VBox cardNode = new VBox(banner, body);
        cardNode.setPrefWidth(250);
        cardNode.setMinWidth(250);
        cardNode.setMaxWidth(250);
        cardNode.setStyle(cardStyle());
        cardNode.setEffect(shadow(false));
        cardNode.setOnMouseEntered(e -> { cardNode.setTranslateY(-4); cardNode.setEffect(shadow(true)); });
        cardNode.setOnMouseExited(e -> { cardNode.setTranslateY(0); cardNode.setEffect(shadow(false)); });
        return cardNode;
    }

    FlowPane cardGrid(List<Item> items) {
        FlowPane fp = new FlowPane(18, 18);
        for (Item it : items) fp.getChildren().add(itemCard(it, null));
        return fp;
    }

    // =====================================================================
    //  8. DASHBOARD
    // =====================================================================

    long count(String status) {
        return store.items.stream().filter(i -> i.status.equals(status)).count();
    }

    Node heroArt() {
        StackPane s = new StackPane();
        s.setPrefSize(210, 170);
        s.setMinSize(210, 170);
        s.setMaxSize(210, 170);
        Circle c1 = new Circle(80, Color.rgb(255, 255, 255, 0.08));
        Circle c2 = new Circle(52, Color.rgb(255, 255, 255, 0.10));
        Circle lens = new Circle(30);
        lens.setFill(Color.rgb(255, 255, 255, 0.12));
        lens.setStroke(Color.WHITE);
        lens.setStrokeWidth(6);
        lens.setTranslateX(-10);
        lens.setTranslateY(-10);
        Line handle = new Line(0, 0, 26, 26);
        handle.setStroke(Color.WHITE);
        handle.setStrokeWidth(10);
        handle.setStrokeLineCap(StrokeLineCap.ROUND);
        handle.setTranslateX(24);
        handle.setTranslateY(24);
        Label e1 = lbl("🎧", 30, false, "white");
        e1.setTranslateX(-70);
        e1.setTranslateY(-48);
        Label e2 = lbl("🔑", 28, false, "white");
        e2.setTranslateX(72);
        e2.setTranslateY(-40);
        Label e3 = lbl("📓", 28, false, "white");
        e3.setTranslateX(62);
        e3.setTranslateY(58);
        s.getChildren().addAll(c1, c2, lens, handle, e1, e2, e3);
        return s;
    }

    Node statCard(String icon, String title, String value, String hint, String color, double progress) {
        StackPane bubble = new StackPane(lbl(icon, 20, false, text()));
        bubble.setPrefSize(44, 44);
        bubble.setMinSize(44, 44);
        bubble.setMaxSize(44, 44);
        bubble.setStyle("-fx-background-color:" + rgba(color, 0.16) + "; -fx-background-radius:14;");
        HBox top = new HBox(12, bubble, lbl(title, 13, true, muted()));
        top.setAlignment(Pos.CENTER_LEFT);
        VBox v = new VBox(8, top, lbl(value, 34, true, color), lbl(hint, 12, false, muted()));
        if (progress >= 0) {
            ProgressBar pb = new ProgressBar(progress);
            pb.setMaxWidth(Double.MAX_VALUE);
            pb.setStyle("-fx-accent:" + color + ";");
            v.getChildren().add(pb);
        }
        v.setPadding(new Insets(18));
        v.setStyle(cardStyle());
        v.setEffect(shadow(false));
        v.setMaxWidth(Double.MAX_VALUE);
        v.setPrefWidth(10);
        HBox.setHgrow(v, Priority.ALWAYS);
        return v;
    }

    Node lifecycleExplainer() {
        String[] st = {"LOST", "FOUND", "CLAIMED", "RETURNED"};
        String[] ds = {"The owner reports a missing item.", "Someone reports or finds it.",
                "A claim is approved and a 4-digit PIN is issued.", "The PIN is confirmed at handover."};
        HBox row = new HBox(14);
        for (int i = 0; i < 4; i++) {
            VBox b = new VBox(8, pill(st[i], statusColor(st[i])), wl(ds[i], 12.5, false, muted()));
            b.setPadding(new Insets(14));
            b.setStyle("-fx-background-color:" + rgba(statusColor(st[i]), dark() ? 0.12 : 0.07)
                    + "; -fx-background-radius:14;");
            b.setPrefWidth(10);
            HBox.setHgrow(b, Priority.ALWAYS);
            row.getChildren().add(b);
        }
        return cardBox(14, lbl("How an item moves through Findly", 16, true, text()), row);
    }

    Node pageDashboard() {
        Label hi = lbl("Welcome back, " + store.userName, 28, true, "white");
        Label sub = wl("Findly is a local lost-and-found board for your campus. Report what you lost, list what you "
                + "found, and return items safely with a claim check and a 4-digit handover PIN.", 14, false, "#DCDAF7");
        sub.setMaxWidth(560);
        Button b1 = btn("📣  Report Lost Item", "white", INDIGO, "transparent");
        b1.setOnAction(e -> navigate(Page.LOST));
        Button b2 = btn("📦  Report Found Item", TEAL, "white", "transparent");
        b2.setOnAction(e -> navigate(Page.FOUND));
        Button b3 = btn("🔍  Browse Reports", "transparent", "white", "rgba(255,255,255,0.6)");
        b3.setOnAction(e -> {
            bQuery = ""; bStatus = "ALL"; bCat = "All categories"; bLoc = "All locations";
            navigate(Page.BROWSE);
        });
        FlowPane actions = new FlowPane(10, 10, b1, b2, b3);
        VBox textBox = new VBox(12, hi, sub, actions);
        HBox hero = new HBox(20, textBox, heroArt());
        HBox.setHgrow(textBox, Priority.ALWAYS);
        hero.setAlignment(Pos.CENTER_LEFT);
        hero.setPadding(new Insets(30));
        hero.setStyle("-fx-background-color: linear-gradient(to bottom right, #403B80, #6558A8); -fx-background-radius:22;");
        hero.setEffect(shadow(false));

        long lost = count("LOST");
        long found = count("FOUND") + count("CLAIMED");
        long returned = count("RETURNED");
        int total = store.items.size();
        double rate = total == 0 ? 0 : (double) returned / total;
        HBox stats = new HBox(16,
                statCard("📣", "Lost reports", "" + lost, "still missing", CORAL, -1),
                statCard("📦", "Found reports", "" + found, "waiting for their owner", TEAL, -1),
                statCard("✅", "Returned", "" + returned, "handed over with a PIN", BLUE, -1),
                statCard("📈", "Recovery rate", Math.round(rate * 100) + "%",
                        returned + " of " + total + " reports resolved", PURPLE, rate));

        List<Item> recent = store.items.stream()
                .sorted(Comparator.comparingLong((Item i) -> i.created).reversed())
                .limit(4).collect(Collectors.toList());
        Button all = btn("View all  →", "transparent", PURPLE, "transparent");
        all.setOnAction(e -> b3.fire());
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        HBox recentHead = new HBox(lbl("Recent reports", 20, true, text()), sp, all);
        recentHead.setAlignment(Pos.CENTER_LEFT);
        Node recentBody = recent.isEmpty()
                ? emptyState("🗂", "No reports yet", "Create the first report to see it here.", null)
                : cardGrid(recent);

        return page(hero, stats, recentHead, recentBody, lifecycleExplainer());
    }

    // =====================================================================
    //  9. BROWSE ITEMS
    // =====================================================================

    void styleChip(ToggleButton t) {
        boolean s = t.isSelected();
        t.setStyle("-fx-background-radius:20; -fx-border-radius:20; -fx-padding:7 16; -fx-font-size:12.5px;"
                + "-fx-font-family:'Segoe UI'; -fx-font-weight:bold; -fx-cursor:hand; -fx-background-color:"
                + (s ? PURPLE : card()) + "; -fx-text-fill:" + (s ? "white" : muted()) + "; -fx-border-color:"
                + (s ? PURPLE : border()) + ";");
    }

    Node pageBrowse() {
        TextField search = input("🔍  Search by name, description, category or location…");
        search.setText(bQuery);
        ComboBox<String> cat = combo(withFirst("All categories", CATEGORIES), null);
        cat.setValue(bCat);
        ComboBox<String> loc = combo(withFirst("All locations", LOCATIONS), null);
        loc.setValue(bLoc);
        cat.setPrefWidth(190);
        loc.setPrefWidth(210);

        VBox results = new VBox();
        Label countLbl = lbl("", 13, false, muted());

        Runnable refresh = () -> {
            bQuery = search.getText() == null ? "" : search.getText();
            if (cat.getValue() != null) bCat = cat.getValue();
            if (loc.getValue() != null) bLoc = loc.getValue();
            String q = bQuery.trim().toLowerCase(Locale.ROOT);
            List<Item> res = store.items.stream()
                    .filter(i -> bStatus.equals("ALL") || i.status.equals(bStatus))
                    .filter(i -> bCat.startsWith("All") || i.category.equals(bCat))
                    .filter(i -> bLoc.startsWith("All") || i.location.equals(bLoc))
                    .filter(i -> q.isEmpty() || (nz(i.name) + " " + nz(i.description) + " " + nz(i.category) + " "
                            + nz(i.subcategory) + " " + nz(i.location) + " " + nz(i.specificLocation))
                            .toLowerCase(Locale.ROOT).contains(q))
                    .sorted(Comparator.comparingLong((Item i) -> i.created).reversed())
                    .collect(Collectors.toList());
            countLbl.setText(res.size() + (res.size() == 1 ? " item" : " items") + " found");
            if (res.isEmpty()) {
                Button reset = btn("Clear filters", GRAD, "white", "transparent");
                reset.setOnAction(e -> {
                    bQuery = ""; bStatus = "ALL"; bCat = "All categories"; bLoc = "All locations";
                    navigate(Page.BROWSE);
                });
                results.getChildren().setAll(emptyState("🔎", "No matching items",
                        "Try a different keyword, or clear the filters to see every report.", reset));
            } else {
                results.getChildren().setAll(cardGrid(res));
            }
        };

        String[] labels = {"All", "Lost", "Found", "Claimed", "Returned"};
        String[] values = {"ALL", "LOST", "FOUND", "CLAIMED", "RETURNED"};
        ToggleGroup tg = new ToggleGroup();
        HBox chips = new HBox(8);
        for (int i = 0; i < labels.length; i++) {
            ToggleButton tb = new ToggleButton(labels[i]);
            tb.setToggleGroup(tg);
            tb.setUserData(values[i]);
            if (values[i].equals(bStatus)) tb.setSelected(true);
            styleChip(tb);
            tb.selectedProperty().addListener((o, a, s) -> styleChip(tb));
            chips.getChildren().add(tb);
        }
        tg.selectedToggleProperty().addListener((o, oldT, newT) -> {
            if (newT == null) { if (oldT != null) oldT.setSelected(true); return; }
            bStatus = (String) newT.getUserData();
            refresh.run();
        });
        search.textProperty().addListener((o, a, b) -> refresh.run());
        cat.valueProperty().addListener((o, a, b) -> refresh.run());
        loc.valueProperty().addListener((o, a, b) -> refresh.run());

        HBox filters = new HBox(12, search, cat, loc);
        HBox.setHgrow(search, Priority.ALWAYS);
        filters.setAlignment(Pos.CENTER_LEFT);
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        HBox chipRow = new HBox(chips, sp, countLbl);
        chipRow.setAlignment(Pos.CENTER_LEFT);
        VBox filterCard = cardBox(14, filters, chipRow);

        refresh.run();
        return page(pageHeader("Browse Items", "Every lost and found report on campus. Filters update as you type."),
                filterCard, results);
    }

    // =====================================================================
    //  10. REPORT FORM (lost / found)
    // =====================================================================

    String savePhoto(File f, String id) throws IOException {
        Files.createDirectories(Paths.get(PHOTO_DIR));
        String n = f.getName();
        String ext = n.contains(".") ? n.substring(n.lastIndexOf('.')).toLowerCase(Locale.ROOT) : ".png";
        Path dest = Paths.get(PHOTO_DIR, id + ext);
        Files.copy(f.toPath(), dest, StandardCopyOption.REPLACE_EXISTING);
        return PHOTO_DIR + "/" + id + ext;
    }

    Node pageReport(String type) {
        boolean lost = type.equals("LOST");
        String accent = lost ? CORAL : TEAL;

        TextField name = input("e.g. Wireless headphones");
        ComboBox<String> cat = combo(CATEGORIES, "Select a category");
        ComboBox<String> sub = combo(new ArrayList<String>(), "Select a subcategory");
        ComboBox<String> loc = combo(LOCATIONS, "Select main location");
        TextField spec = input(specificHint(null));
        Label specLbl = lbl("Specific location (optional)", 12.5, true, muted());
        DatePicker date = datePicker();
        TextField contact = input("Email or phone (kept private)");
        TextArea desc = area("Colour, brand, marks, contents…", 4);
        TextField vq = input("e.g. What sticker is on the lid?");
        TextField va = input("Your answer (never shown publicly)");

        // Subcategory list follows the chosen category. "Other" has none, so the field is hidden.
        VBox subField = field("Subcategory (optional)", sub);
        subField.setVisible(false);
        subField.setManaged(false);
        cat.valueProperty().addListener((o, oldV, newV) -> {
            List<String> subs = newV == null ? List.of() : CATEGORY_MAP.getOrDefault(newV, List.of());
            sub.getItems().setAll(subs);
            sub.setValue(null);
            subField.setVisible(!subs.isEmpty());
            subField.setManaged(!subs.isEmpty());
        });
        // The hint text under "Specific location" follows the chosen main location.
        loc.valueProperty().addListener((o, oldV, newV) -> {
            specLbl.setText(OTHER_LOC.equals(newV) ? "Describe the location (optional)" : "Specific location (optional)");
            spec.setPromptText(specificHint(newV));
        });

        File[] photo = new File[1];
        Label photoName = lbl("No photo selected (optional)", 12, false, muted());
        Button pick = btn("📷  Choose photo", "transparent", accent, accent);
        pick.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.setTitle("Choose a photo");
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Images", "*.png", "*.jpg", "*.jpeg", "*.gif", "*.bmp"));
            File f = fc.showOpenDialog(stage);
            if (f != null) { photo[0] = f; photoName.setText(f.getName()); }
        });
        HBox photoRow = new HBox(12, pick, photoName);
        photoRow.setAlignment(Pos.CENTER_LEFT);

        Label err = errLabel();
        Button submit = btn(lost ? "Submit Lost Report" : "Submit Found Report", lost ? GRAD_CORAL : GRAD_TEAL,
                "white", "transparent");
        submit.setOnAction(e -> {
            String problem = null;
            if (name.getText().trim().length() < 2) problem = "Enter the item name.";
            else if (cat.getValue() == null) problem = "Choose a category.";
            else if (loc.getValue() == null) problem = "Choose the main location where it was " + (lost ? "lost." : "found.");
            else if (date.getValue() == null) problem = "Pick a date.";
            else if (date.getValue().isAfter(LocalDate.now())) problem = "The date cannot be in the future.";
            else if (contactProblem(contact.getText()) != null) problem = contactProblem(contact.getText());
            else if (!lost && !vq.getText().isBlank() && va.getText().isBlank())
                problem = "You added a verification question, so please add its answer too.";
            if (problem != null) { showErr(err, problem); return; }

            Item it = new Item();
            it.name = name.getText().trim();
            it.category = cat.getValue();
            it.subcategory = sub.getValue();            // may be null (optional)
            it.location = loc.getValue();                // main location
            it.specificLocation = spec.getText() == null ? "" : spec.getText().trim();   // optional
            it.date = date.getValue();
            it.description = desc.getText() == null ? "" : desc.getText().trim();
            it.contact = contact.getText().trim();
            it.status = type;
            it.originalType = type;
            it.reporterId = store.userId;
            it.reporterName = store.userName;
            if (!lost) {
                it.reviewerId = store.userId;
                it.verifyQuestion = vq.getText().trim();
                it.verifyAnswer = va.getText().trim();
            }
            if (photo[0] != null) {
                try { it.photoPath = savePhoto(photo[0], it.id); }
                catch (IOException ex) { toast("Photo could not be saved; report saved without it."); }
            }
            store.items.add(it);
            saveStore();
            toast((lost ? "Lost" : "Found") + " report submitted.");
            navigate(Page.MY);
        });

        VBox left = new VBox(14, field("Item name *", name), field("Category *", cat), subField,
                field("Main location *", loc), new VBox(6, specLbl, spec));
        VBox right = new VBox(14, field(lost ? "Date lost *" : "Date found *", date), field("Description", desc),
                field("Contact (private) *", contact), field("Photo", photoRow));
        for (VBox v : List.of(left, right)) { v.setPrefWidth(10); HBox.setHgrow(v, Priority.ALWAYS); }
        HBox cols = new HBox(24, left, right);

        VBox formCard = cardBox(16, cols);
        formCard.setMaxWidth(900);
        if (!lost) {
            formCard.getChildren().addAll(
                    new Separator(),
                    lbl("🔒  Ownership check (optional)", 14, true, text()),
                    wl("Ask something only the real owner would know. The answer stays private and is only shown to you "
                            + "when you review a claim.", 12.5, false, muted()),
                    new HBox(24, field("Question", vq), field("Answer", va)));
            for (Node n : ((HBox) formCard.getChildren().get(formCard.getChildren().size() - 1)).getChildren()) {
                HBox.setHgrow(n, Priority.ALWAYS);
                ((VBox) n).setPrefWidth(10);
            }
        }
        formCard.getChildren().addAll(err, submit);
        formCard.setStyle(cardStyle() + "-fx-border-color:" + border() + ";");

        Node header = pageHeader(lost ? "📣  Report a Lost Item" : "📦  Report a Found Item",
                lost ? "Describe what you lost so finders and Panic Match can connect the dots."
                        : "Describe what you found. Your contact details are never shown publicly.");
        return page(header, formCard);
    }

    // =====================================================================
    //  11. PANIC MATCH (local keyword matching, no AI)
    // =====================================================================

    static Set<String> tokens(String s) {
        Set<String> out = new HashSet<>();
        if (s == null) return out;
        for (String w : s.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
            if (w.length() < 3 || STOP.contains(w)) continue;
            if (w.endsWith("s") && w.length() > 3) w = w.substring(0, w.length() - 1);
            out.add(w);
        }
        return out;
    }

    static double overlap(Set<String> q, Set<String> t) {
        if (q.isEmpty()) return 0;
        int c = 0;
        for (String w : q) if (t.contains(w)) c++;
        return (double) c / q.size();
    }

    List<MatchResult> findMatches(String name, String cat, String loc, String clue) {
        Set<String> qn = tokens(name), qc = tokens(clue);
        List<MatchResult> out = new ArrayList<>();
        for (Item it : store.items) {
            if (!it.status.equals("FOUND")) continue;
            MatchResult m = new MatchResult();
            m.item = it;
            double s = 0;
            Set<String> nameT = tokens(it.name), descT = tokens(it.description);
            Set<String> allT = new HashSet<>(nameT);
            allT.addAll(descT);
            allT.addAll(tokens(it.subcategory));
            allT.addAll(tokens(it.specificLocation));
            double n = overlap(qn, nameT);
            if (n > 0) { s += n * 40; m.reasons.add("item name"); }
            double nd = overlap(qn, descT);
            if (nd > 0) { s += nd * 10; if (n == 0) m.reasons.add("description"); }
            if (cat != null && !cat.startsWith("Any") && cat.equals(it.category)) { s += 20; m.reasons.add("category"); }
            if (loc != null && loc.equals(it.location)) { s += 25; m.reasons.add("location"); }
            double cl = overlap(qc, allT);
            if (cl > 0) { s += cl * 25; m.reasons.add("clue keywords"); }
            m.percent = (int) Math.min(100, Math.round(s));
            if (m.percent >= 15) out.add(m);
        }
        out.sort((a, b) -> Integer.compare(b.percent, a.percent));
        return out;
    }

    Node stepper(int active) {
        String[] names = {"The item", "Last seen", "Unique clue"};
        HBox h = new HBox(10);
        h.setAlignment(Pos.CENTER_LEFT);
        for (int i = 0; i < 3; i++) {
            boolean done = i + 1 < active, cur = i + 1 == active;
            Circle ci = new Circle(16, Color.web(done || cur ? PURPLE : (dark() ? "#34365A" : "#DDDFEC")));
            Label n = lbl(done ? "✓" : "" + (i + 1), 13, true, done || cur ? "white" : muted());
            h.getChildren().addAll(new StackPane(ci, n), lbl(names[i], 13, cur, cur ? text() : muted()));
            if (i < 2) {
                Region line = new Region();
                line.setPrefSize(46, 2);
                line.setMinHeight(2);
                line.setMaxHeight(2);
                line.setStyle("-fx-background-color:" + (done ? PURPLE : border()) + ";");
                h.getChildren().add(line);
            }
        }
        return h;
    }

    Node navRow(Button back, Button next) {
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        HBox row = new HBox(10);
        if (back != null) row.getChildren().add(back);
        row.getChildren().addAll(sp, next);
        return row;
    }

    Node pagePanic() {
        VBox host = new VBox(20);
        String[] ans = {"", "Any category", "", ""};   // name, category, location, clue
        int[] step = {1};
        Runnable[] draw = new Runnable[1];

        draw[0] = () -> {
            Node header = pageHeader("⚡  Panic Match",
                    "Lost something? Answer three quick questions and Findly will rank the Found reports that could be it.");
            Node note = infoBar("How it works: Findly compares your answers with the name, description, category and "
                    + "location of Found reports saved on this computer. It is a simple keyword score, not AI and not an "
                    + "internet search.", PURPLE);
            VBox wiz = cardBox(16);
            wiz.setMaxWidth(760);
            wiz.getChildren().add(stepper(step[0]));
            Label err = errLabel();

            if (step[0] == 1) {
                TextField name = input("e.g. wireless headphones");
                name.setText(ans[0]);
                ComboBox<String> cat = combo(withFirst("Any category", CATEGORIES), null);
                cat.setValue(ans[1]);
                Button next = btn("Next  →", GRAD, "white", "transparent");
                next.setOnAction(e -> {
                    if (name.getText().isBlank()) { showErr(err, "Tell us what you lost first."); return; }
                    ans[0] = name.getText().trim();
                    ans[1] = cat.getValue() == null ? "Any category" : cat.getValue();
                    step[0] = 2;
                    draw[0].run();
                });
                wiz.getChildren().addAll(lbl("1.  What item did you lose?", 20, true, text()),
                        field("Item name", name), field("Category (optional)", cat), err, navRow(null, next));
            } else if (step[0] == 2) {
                ComboBox<String> loc = combo(LOCATIONS, "Choose a campus location");
                if (!ans[2].isEmpty()) loc.setValue(ans[2]);
                Button back = btn("←  Back", "transparent", muted(), border());
                back.setOnAction(e -> { step[0] = 1; draw[0].run(); });
                Button next = btn("Next  →", GRAD, "white", "transparent");
                next.setOnAction(e -> {
                    if (loc.getValue() == null) { showErr(err, "Pick the place you last saw it."); return; }
                    ans[2] = loc.getValue();
                    step[0] = 3;
                    draw[0].run();
                });
                wiz.getChildren().addAll(lbl("2.  Where did you last see it?", 20, true, text()),
                        field("Main location", loc), err, navRow(back, next));
            } else {
                TextArea clue = area("e.g. black, scratch on the left cup, sticker on the band…", 4);
                clue.setText(ans[3]);
                Button back = btn("←  Back", "transparent", muted(), border());
                back.setOnAction(e -> { ans[3] = clue.getText(); step[0] = 2; draw[0].run(); });
                Button go = btn("🔎  Find matches", GRAD_CORAL, "white", "transparent");
                go.setOnAction(e -> {
                    ans[3] = clue.getText() == null ? "" : clue.getText();
                    runPanicSearch(host, header, ans, () -> { step[0] = 1; ans[0] = ""; ans[1] = "Any category";
                        ans[2] = ""; ans[3] = ""; draw[0].run(); });
                });
                wiz.getChildren().addAll(lbl("3.  Any unique identifying clue?", 20, true, text()),
                        wl("Colour, brand, stickers, damage, what was inside. Small details rank matches higher.", 13, false, muted()),
                        clue, navRow(back, go));
            }
            host.getChildren().setAll(header, note, wiz);
        };
        draw[0].run();
        return page(host);
    }

    void runPanicSearch(VBox host, Node header, String[] ans, Runnable restart) {
        Label status = lbl("Comparing item names…", 14, false, muted());
        ProgressIndicator pi = new ProgressIndicator();
        pi.setPrefSize(64, 64);
        pi.setStyle("-fx-progress-color:" + PURPLE + ";");
        long open = count("FOUND");
        VBox load = cardBox(14, pi, lbl("Searching " + open + " Found reports…", 18, true, text()), status);
        load.setAlignment(Pos.CENTER);
        load.setPadding(new Insets(44));
        load.setMaxWidth(760);
        host.getChildren().setAll(header, load);

        Timeline tl = new Timeline(
                new KeyFrame(Duration.millis(350), e -> status.setText("Checking categories and locations…")),
                new KeyFrame(Duration.millis(800), e -> status.setText("Scoring clue keywords…")),
                new KeyFrame(Duration.millis(1200), e -> status.setText("Ranking matches…")),
                new KeyFrame(Duration.millis(1500)));
        tl.setOnFinished(e -> {
            List<MatchResult> ms = findMatches(ans[0], ans[1], ans[2], ans[3]);
            host.getChildren().setAll(header, panicResults(ms, restart));
        });
        tl.play();
    }

    Node panicResults(List<MatchResult> ms, Runnable restart) {
        Button again = btn("↺  Start over", "transparent", PURPLE, PURPLE);
        again.setOnAction(e -> restart.run());
        VBox v = new VBox(18);
        if (ms.isEmpty()) {
            Button rep = btn("📣  Report it as lost", GRAD_CORAL, "white", "transparent");
            rep.setOnAction(e -> navigate(Page.LOST));
            v.getChildren().addAll(
                    emptyState("🔎", "No Found report looks like your item yet",
                            "Nothing scored high enough. File a lost report so finders can see it, and try Panic Match again later.", rep),
                    again);
            return v;
        }
        FlowPane fp = new FlowPane(18, 18);
        for (MatchResult m : ms) fp.getChildren().add(itemCard(m.item, m));
        v.getChildren().addAll(
                cardBox(6, lbl(ms.size() + (ms.size() == 1 ? " possible match" : " possible matches"), 20, true, text()),
                        wl("Ranked by how closely each Found report matches your answers. Open one to start a claim.", 13, false, muted())),
                fp, again);
        return v;
    }

    // =====================================================================
    //  12. MY REPORTS + SETTINGS
    // =====================================================================

    Node pageMyReports() {
        List<Item> mine = store.items.stream().filter(i -> store.userId.equals(i.reporterId))
                .sorted(Comparator.comparingLong((Item i) -> i.created).reversed()).collect(Collectors.toList());
        long open = mine.stream().filter(i -> !i.status.equals("RETURNED")).count();
        long done = mine.stream().filter(i -> i.status.equals("RETURNED")).count();
        HBox stats = new HBox(16,
                statCard("🗂", "My reports", "" + mine.size(), "created on this computer", PURPLE, -1),
                statCard("⏳", "Still open", "" + open, "lost, found or claimed", TEAL, -1),
                statCard("✅", "Returned", "" + done, "completed handovers", BLUE, -1));
        Node body;
        if (mine.isEmpty()) {
            Button b = btn("📣  Report an item", GRAD, "white", "transparent");
            b.setOnAction(e -> navigate(Page.LOST));
            body = emptyState("📋", "You have not reported anything yet",
                    "Reports you create appear here with their current status.", b);
        } else {
            body = cardGrid(mine);
        }
        VBox p = page(pageHeader("My Reports", "Reports created by " + store.userName + ". Open one to see details or manage claims."),
                stats, body);
        List<Item> claims = store.items.stream()
                .filter(i -> !store.userId.equals(i.reporterId))
                .filter(i -> i.claims.stream().anyMatch(c -> store.userId.equals(c.claimantId)))
                .collect(Collectors.toList());
        if (!claims.isEmpty()) {
            p.getChildren().addAll(lbl("Claims you submitted", 20, true, text()), cardGrid(claims));
        }
        return p;
    }

    Node pageSettings() {
        TextField nameF = input("Your display name");
        nameF.setText(store.userName);
        nameF.setMaxWidth(320);
        Button save = btn("Save name", GRAD, "white", "transparent");
        save.setOnAction(e -> {
            String n = nameF.getText().trim();
            if (n.isEmpty()) { toast("Name cannot be empty."); return; }
            store.userName = n;
            saveStore();
            toast("Name updated.");
            refreshCurrent();
        });
        VBox profile = cardBox(12, lbl("Profile", 16, true, text()), field("Display name", nameF), save,
                lbl("Local user id: " + store.userId.substring(0, 8) + "…", 12, false, muted()));

        Button theme = btn(dark() ? "☀  Switch to light theme" : "🌙  Switch to dark theme", GRAD, "white", "transparent");
        theme.setOnAction(e -> { store.dark = !store.dark; saveStore(); buildShell(); });
        VBox look = cardBox(12, lbl("Appearance", 16, true, text()),
                wl("Your theme choice is saved and restored the next time you open Findly.", 13, false, muted()), theme);

        Button reset = btn("Reset to sample data", "transparent", CORAL, CORAL);
        reset.setOnAction(e -> {
            Alert a = new Alert(Alert.AlertType.CONFIRMATION,
                    "This deletes all reports and restores the sample reports. Continue?", ButtonType.OK, ButtonType.CANCEL);
            a.initOwner(stage);
            a.setHeaderText("Reset Findly data");
            a.showAndWait().ifPresent(bt -> {
                if (bt == ButtonType.OK) {
                    store.items = seedItems();
                    saveStore();
                    toast("Sample data restored.");
                    navigate(Page.SETTINGS);
                }
            });
        });
        VBox data = cardBox(12, lbl("Data", 16, true, text()),
                wl("Reports are saved automatically with Java serialization to:", 13, false, muted()),
                wl(DATA.toAbsolutePath().toString(), 12.5, true, text()),
                wl("Photos are copied into the " + PHOTO_DIR + " folder next to it. " + store.items.size()
                        + " reports are stored.", 13, false, muted()), reset);
        for (VBox v : List.of(profile, look, data)) v.setMaxWidth(720);
        return page(pageHeader("Settings", "Profile, theme and local data."), profile, look, data);
    }

    // =====================================================================
    //  13. ITEM DETAILS + CLAIM / PIN WORKFLOW
    // =====================================================================

    void openDetails(Item it) {
        Stage d = new Stage();
        d.initOwner(stage);
        d.initModality(Modality.WINDOW_MODAL);
        d.setTitle(it.name + " | Findly");
        d.setMinWidth(560);
        renderDetails(d, it);
        d.setOnHidden(e -> refreshCurrent());
        d.show();
    }

    void renderDetails(Stage d, Item it) {
        Runnable again = () -> renderDetails(d, it);
        String sc = statusColor(it.status);
        VBox c = new VBox(16);
        c.setPadding(new Insets(24));
        c.setStyle("-fx-background-color:" + bg() + ";");

        FlowPane pills = new FlowPane(8, 6, pill(it.status, sc), pill(it.category, PURPLE));
        if (!nz(it.subcategory).isBlank()) pills.getChildren().add(pill(it.subcategory, "#8A87A8"));
        VBox titleBox = new VBox(8, wl(it.name, 24, true, text()), pills,
                lbl("📅  " + FMT.format(it.date), 13, false, muted()));
        HBox head = new HBox(18, thumb(it, 104), titleBox);
        head.setAlignment(Pos.CENTER_LEFT);

        String descText = it.description == null || it.description.isBlank() ? "No description provided." : it.description;
        VBox descCard = cardBox(8, lbl("Description", 13, true, muted()), wl(descText, 14, false, text()));

        Button close = btn("Close", "transparent", text(), border());
        close.setOnAction(e -> d.close());
        String specText = nz(it.specificLocation).isBlank() ? "Not specified" : it.specificLocation;
        VBox locCard = cardBox(8, lbl("Location", 13, true, muted()),
                wl("📍  Main location:  " + it.location, 14, true, text()),
                wl("🧭  Specific location:  " + specText, 14, false, text()));
        c.getChildren().addAll(head, lifecycle(it), descCard, locCard, contactBlock(it), actionPanel(d, it, again), close);

        ScrollPane sp = new ScrollPane(c);
        sp.setFitToWidth(true);
        sp.setStyle("-fx-background:" + bg() + "; -fx-background-color:" + bg() + ";");
        if (d.getScene() == null) d.setScene(new Scene(sp, 640, 780));
        else d.getScene().setRoot(sp);
    }

    Node lifecycle(Item it) {
        String[] st = {"LOST", "FOUND", "CLAIMED", "RETURNED"};
        int cur = Arrays.asList(st).indexOf(it.status);
        HBox h = new HBox(8);
        h.setAlignment(Pos.CENTER_LEFT);
        String common = "-fx-background-radius:20; -fx-border-radius:20; -fx-padding:5 12; -fx-font-size:11.5px;"
                + "-fx-font-weight:bold; -fx-font-family:'Segoe UI';";
        for (int i = 0; i < 4; i++) {
            boolean skipped = i == 0 && it.originalType.equals("FOUND");
            boolean reached = i <= cur && !skipped;
            Label chip = new Label(st[i]);
            chip.setStyle(common + (reached
                    ? "-fx-background-color:" + statusColor(st[i]) + "; -fx-text-fill:white;"
                    : "-fx-background-color:transparent; -fx-border-color:" + border() + "; -fx-text-fill:" + muted() + ";"));
            h.getChildren().add(chip);
            if (i < 3) h.getChildren().add(lbl("›", 16, true, muted()));
        }
        return cardBox(10, lbl("Lifecycle", 13, true, muted()), h);
    }

    Claim approvedClaim(Item it) {
        for (Claim c : it.claims) if (c.id.equals(it.approvedClaimId)) return c;
        return null;
    }

    /** Contact details are private. They are only revealed to the people who need them. */
    Node contactBlock(Item it) {
        VBox v = cardBox(6, lbl("Contact", 13, true, muted()));
        boolean any = false;
        if (store.userId.equals(it.reporterId)) {
            v.getChildren().add(wl("📞  Your contact (only you can see this): " + it.contact, 13.5, false, text()));
            any = true;
        }
        if (store.userId.equals(it.reviewerId) && it.finderContact != null && !store.userId.equals(it.reporterId)) {
            v.getChildren().add(wl("📞  Your finder contact (only you can see this): " + it.finderContact, 13.5, false, text()));
            any = true;
        }
        Claim ac = approvedClaim(it);
        if (ac != null && store.userId.equals(ac.claimantId) && !store.userId.equals(it.reviewerId)) {
            String rc = it.originalType.equals("FOUND") ? it.contact : it.finderContact;
            v.getChildren().add(wl("📞  Finder contact (your claim was approved): " + rc, 13.5, false, text()));
            any = true;
        }
        if (!any) {
            v.getChildren().add(wl("🔒  Contact details are private. They are only shared with the person whose claim is approved.",
                    13, false, muted()));
        }
        return v;
    }

    Node actionPanel(Stage d, Item it, Runnable again) {
        boolean reviewer = store.userId.equals(it.reviewerId);
        switch (it.status) {
            case "LOST":
                return foundForm(it, again);
            case "FOUND": {
                VBox v = new VBox(16, claimForm(it, again));
                if (reviewer) v.getChildren().add(reviewPanel(d, it, again));
                else {
                    for (Claim cl : it.claims) {
                        if (store.userId.equals(cl.claimantId)) {
                            v.getChildren().add(infoBar("Your claim from " + FMT.format(cl.date) + " is "
                                    + cl.state.toLowerCase() + ".", PURPLE));
                        }
                    }
                }
                return v;
            }
            case "CLAIMED":
                return handoverPanel(it, again, reviewer);
            default: {
                String when = it.returnedDate == null ? "" : " on " + FMT.format(it.returnedDate);
                return infoBar("✅  This item was handed over and marked Returned" + when + ".", BLUE);
            }
        }
    }

    Node foundForm(Item it, Runnable again) {
        TextField fc = input("Your email or phone (private)");
        TextField q = input("Optional: a question only the owner can answer");
        TextField a = input("Answer to your question (private)");
        Label err = errLabel();
        Button go = btn("✅  I found this item", GRAD_TEAL, "white", "transparent");
        go.setOnAction(e -> {
            String p = contactProblem(fc.getText());
            if (p != null) { showErr(err, p); return; }
            if (!q.getText().isBlank() && a.getText().isBlank()) { showErr(err, "Add the answer to your question."); return; }
            it.status = "FOUND";
            it.finderContact = fc.getText().trim();
            it.reviewerId = store.userId;
            it.verifyQuestion = q.getText().trim();
            it.verifyAnswer = a.getText().trim();
            saveStore();
            toast("Marked as found. The owner can now claim it.");
            again.run();
        });
        return cardBox(10, lbl("Did you find this item?", 16, true, text()),
                wl("Mark it as found. Your contact and answer stay private.", 12.5, false, muted()),
                field("Your contact *", fc), field("Verification question", q), field("Your answer", a), err, go);
    }

    Node claimForm(Item it, Runnable again) {
        TextField nm = input("Your name");
        nm.setText(store.userName);
        TextField ct = input("Email or phone (private)");
        TextField ans = input("Your answer");
        TextArea msg = area("Describe the item or anything that proves it is yours…", 3);
        Label err = errLabel();
        Button go = btn("🙋  Submit claim", GRAD, "white", "transparent");
        go.setOnAction(e -> {
            boolean hasQ = it.verifyQuestion != null && !it.verifyQuestion.isBlank();
            String p = null;
            if (nm.getText().isBlank()) p = "Enter your name.";
            else if (contactProblem(ct.getText()) != null) p = contactProblem(ct.getText());
            else if (hasQ && ans.getText().isBlank()) p = "Answer the verification question.";
            else if (msg.getText() == null || msg.getText().trim().length() < 5) p = "Add a short description of the item.";
            if (p != null) { showErr(err, p); return; }
            Claim cl = new Claim();
            cl.claimantId = store.userId;
            cl.claimantName = nm.getText().trim();
            cl.claimantContact = ct.getText().trim();
            cl.answer = hasQ ? ans.getText().trim() : "";
            cl.message = msg.getText().trim();
            it.claims.add(cl);
            saveStore();
            toast("Claim submitted. The finder will review it.");
            again.run();
        });
        VBox v = cardBox(10, lbl("Is this your item?", 16, true, text()),
                wl("Submit a claim. The finder reviews it before anything is handed over.", 12.5, false, muted()),
                field("Your name *", nm), field("Contact (private) *", ct));
        if (it.verifyQuestion != null && !it.verifyQuestion.isBlank()) {
            v.getChildren().add(field("Verification: " + it.verifyQuestion + " *", ans));
        }
        v.getChildren().addAll(field("Proof / description *", msg), err, go);
        return v;
    }

    Node reviewPanel(Stage d, Item it, Runnable again) {
        VBox v = cardBox(12, lbl("Claims to review (finder only)", 16, true, text()));
        if (it.claims.isEmpty()) {
            v.getChildren().add(wl("No claims yet.", 13, false, muted()));
            return v;
        }
        for (Claim cl : it.claims) {
            String col = cl.state.equals("APPROVED") ? TEAL : (cl.state.equals("REJECTED") ? CORAL : PURPLE);
            VBox row = new VBox(6);
            row.setPadding(new Insets(12));
            row.setStyle("-fx-background-color:" + rgba(col, 0.08) + "; -fx-background-radius:12; -fx-border-color:"
                    + rgba(col, 0.35) + "; -fx-border-radius:12;");
            HBox top = new HBox(10, lbl(cl.claimantName + "  ·  " + FMT.format(cl.date), 13.5, true, text()), pill(cl.state, col));
            top.setAlignment(Pos.CENTER_LEFT);
            row.getChildren().addAll(top, wl("“" + cl.message + "”", 13, false, text()));
            if (it.verifyQuestion != null && !it.verifyQuestion.isBlank()) {
                row.getChildren().addAll(
                        wl("Question: " + it.verifyQuestion, 12.5, false, muted()),
                        wl("Claimant answered: " + cl.answer, 12.5, true, text()),
                        wl("Your stored answer (private): " + it.verifyAnswer, 12.5, false, muted()));
            }
            if (cl.state.equals("PENDING")) {
                Button ok = btn("Approve", GRAD_TEAL, "white", "transparent");
                Button no = btn("Reject", "transparent", CORAL, CORAL);
                ok.setOnAction(e -> {
                    for (Claim o : it.claims) if (o != cl && o.state.equals("PENDING")) o.state = "REJECTED";
                    cl.state = "APPROVED";
                    it.status = "CLAIMED";
                    it.approvedClaimId = cl.id;
                    it.pin = String.format("%04d", RNG.nextInt(10000));
                    saveStore();
                    Alert a = new Alert(Alert.AlertType.INFORMATION);
                    a.initOwner(d);
                    a.setTitle("Claim approved");
                    a.setHeaderText("Handover PIN: " + it.pin);
                    a.setContentText("Give this 4-digit PIN to the claimant. The item is only marked Returned when "
                            + "the PIN is entered at the handover.");
                    a.showAndWait();
                    again.run();
                });
                no.setOnAction(e -> {
                    cl.state = "REJECTED";
                    saveStore();
                    toast("Claim rejected.");
                    again.run();
                });
                row.getChildren().add(new HBox(10, ok, no));
            }
            v.getChildren().add(row);
        }
        return v;
    }

    Node handoverPanel(Item it, Runnable again, boolean reviewer) {
        VBox v = cardBox(12, lbl("Handover", 16, true, text()));
        Claim ac = approvedClaim(it);
        boolean claimant = ac != null && store.userId.equals(ac.claimantId);
        if (claimant) {
            Label pin = lbl(it.pin, 40, true, PURPLE);
            pin.setStyle(pin.getStyle() + "-fx-font-family:'Consolas';");
            v.getChildren().addAll(wl("Your claim was approved. Show this PIN to the finder when you collect the item:",
                    13, false, muted()), pin);
        }
        if (reviewer) {
            TextField pinF = input("Enter the 4-digit PIN");
            pinF.setTextFormatter(new TextFormatter<String>(ch -> ch.getControlNewText().matches("\\d{0,4}") ? ch : null));
            pinF.setMaxWidth(220);
            Label err = errLabel();
            Button ok = btn("Confirm handover", GRAD_TEAL, "white", "transparent");
            ok.setOnAction(e -> {
                if (pinF.getText().equals(it.pin)) {
                    it.status = "RETURNED";
                    it.returnedDate = LocalDate.now();
                    saveStore();
                    toast("Item marked as Returned.");
                    again.run();
                } else {
                    showErr(err, "That PIN does not match. Ask the claimant to check it.");
                }
            });
            v.getChildren().addAll(wl("When you hand the item over, enter the PIN the claimant shows you.", 13, false, muted()),
                    pinF, err, ok);
        }
        if (!claimant && !reviewer) {
            v.getChildren().add(wl("A claim has been approved and the handover is pending.", 13, false, muted()));
        }
        return v;
    }
}
