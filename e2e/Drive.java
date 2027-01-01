import java.awt.Component;
import java.awt.Container;
import java.awt.EventQueue;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.InputEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JEditorPane;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.text.JTextComponent;

/** Uses the app in the real window of Cytoscape, with the mouse and by way of CyREST. */
public class Drive {

    private static final String REST = "http://localhost:1234/v1";
    private static final List<String> GENES = List.of("BRCA1", "BRCA2", "RAD51", "PALB2", "TP53", "ATM");

    private static Robot robot;
    private static File shots;
    private static String proxy;
    private static PrintWriter out;

    public static void premain(String argument) throws Exception {
        String[] args = argument.split(",");
        shots = new File(args[1]);
        proxy = "http://127.0.0.1:" + args[2];
        out = new PrintWriter(new FileWriter(args[3]), true);
        Thread driver = new Thread(() -> drive(args[0]));
        driver.setDaemon(true);
        driver.start();
    }

    private static void drive(String phase) {
        try {
            robot = new Robot();
            robot.setAutoDelay(40);
            waitFor("the main window", () -> frame() != null && menuItem() != null);
            waitFor("CyREST", () -> isReady());
            Thread.sleep(3000);
            ui(() -> { frame().setBounds(new Rectangle(Toolkit.getDefaultToolkit().getScreenSize())); return null; });
            Thread.sleep(1500);
            shot("start-" + phase);
            if (phase.equals("first")) first();
            else second();
            out.println("PASS " + phase);
        } catch (Throwable e) {
            e.printStackTrace(out);
            shot("failed");
        }
        Runtime.getRuntime().halt(0);
    }

    private static void first() throws Exception {
        // Without a key and without a network.
        openFromMenu();
        JTextComponent key = text("automatio.apiKey");
        ui(() -> { key.setText("not a key"); return null; });
        press("Save");
        waitFor("the refusal of a wrong key", () -> label("This is not an API key") != null);
        shot("settings");
        ui(() -> { key.setText(" aut_test "); return null; });
        press("Save");
        waitFor("the dialog for a question", () -> text("automatio.question") != null);
        check("without a network there are no names", text("automatio.names") == null);
        press("Ask");
        waitFor("the demand for a question", () -> label("Write a question.") != null);
        press("Cancel");

        // The selected nodes.
        String network = createNetwork();
        put("/networks/" + network + "/nodes/selected", "[" + String.join(",", nodes(network, 0, 3)) + "]");
        openFromMenu();
        waitFor("the dialog for a question", () -> text("automatio.question") != null);
        check("the selected names are there", lines(text("automatio.names")).equals(List.of("BRCA1", "BRCA2", "RAD51")));
        JComboBox<?> column = (JComboBox<?>) find(c -> "automatio.column".equals(c.getName()));
        ui(() -> { column.setSelectedItem("full name"); return null; });
        check("another column gives other names", lines(text("automatio.names")).get(0).equals("full BRCA1"));
        ui(() -> { column.setSelectedItem("name"); return null; });
        JComboBox<?> examples = (JComboBox<?>) find(c -> "automatio.examples".equals(c.getName()));
        ui(() -> { examples.setSelectedIndex(1); return null; });
        check("an example fills the question", text("automatio.question").getText().startsWith("What do these have in common?"));
        shot("question");
        mode("hold");
        press("Ask");
        waitFor("the question to arrive", () -> state().contains("\"url\":\"/api/v1/agent/job-1\""));
        String sent = state();
        check("the panel is wide enough", find(c -> "automatio.answer".equals(c.getName())).getWidth() > 250);
        check("the key is sent", sent.contains("\"key\":\"Bearer aut_test\""));
        check("the names are sent", sent.contains("\\n\\nBRCA1\\nBRCA2\\nRAD51\""));
        check("no other node is sent", !sent.contains("TP53"));
        check("the panel says so", answer().contains("The agent is working"));
        mode("answer");
        waitFor("the answer", () -> answer().contains("What they share"));
        check("markup in the answer is text", answer().contains("&lt;img"));
        check("no picture is in the answer", !answer().contains("<img"));
        check("no script link is in the answer", !answer().contains("javascript:"));
        check("without a table there is nothing to write", !button("automatio.write").isEnabled());
        shot("answer");
        click(button("automatio.copy"));
        check("Copy gives the Markdown", String.valueOf(Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor)).startsWith("## What they share"));

        // One value per node, by way of the menu of a node that is not selected.
        openFromNode(network, 3);
        check("the clicked node is added", List.of("BRCA1", "BRCA2", "PALB2", "RAD51").equals(lines(text("automatio.names"))));
        click(find(c -> "automatio.isTable".equals(c.getName())));
        ui(() -> { text("automatio.question").setText("In which year was each one first described?"); return null; });
        press("Ask");
        waitFor("the demand for a column", () -> label("Write the name of the column to fill.") != null);
        ui(() -> { text("automatio.valueColumn").setText("year"); return null; });
        shot("column");
        press("Ask");
        waitFor("the table", () -> answer().contains("Here it is."));
        click(button("automatio.write"));
        waitFor("the word about the columns", () -> label("3 nodes have a value in the columns") != null);
        shot("written");
        press("OK");
        String table = rest("/networks/" + network + "/tables/defaultnode/columns");
        check("the values are numbers", table.matches("(?s).*\"type\"\\s*:\\s*\"Double\".*") && table.contains("\"year\""));
        String rows = rest("/networks/" + network + "/tables/defaultnode/rows").replaceAll("\\s", "");
        check("the value is at its node", rows.matches(".*\\{[^}]*\"name\":\"PALB2\"[^}]*\"year\":1992\\.0[^}]*\"yearsource\":\"https://example.com/2\".*"));
        check("a node without a source stays empty", !rows.matches(".*\\{[^}]*\"name\":\"RAD51\"[^}]*\"year\":.*") || rows.matches(".*\"name\":\"RAD51\"[^}]*\"year\":null.*"));
        click(button("automatio.write"));
        waitFor("the same once more", () -> label("3 nodes have a value in the columns") != null);
        press("OK");

        // Edges, and a server that is away for a while.
        put("/networks/" + network + "/nodes/selected", "[]");
        put("/networks/" + network + "/edges/selected", "[" + numbers(rest("/networks/" + network + "/edges")).get(0) + "]");
        openFromMenu();
        waitFor("the dialog for a question", () -> text("automatio.question") != null);
        check("the edge is there", text("automatio.names").getText().matches("\\w+ \\(pp\\) \\w+"));
        check("an edge fills no column", find(c -> "automatio.isTable".equals(c.getName())) == null);
        ui(() -> { text("automatio.question").setText("<html><b>What is published?"); return null; });
        mode("503");
        press("Ask");
        waitFor("the trouble to show", () -> answer().contains("automatio.ai has a problem (503)"));
        check("a question with markup is text", answer().contains("&lt;html&gt;"));
        shot("trouble");
        mode("answer");
        waitFor("the answer after the pause", () -> answer().contains("What they share"));

        // The command for scripts.
        String result = post("/commands/automatio/ask", "{\"question\":\"Why?\",\"names\":\"BRCA1, TP53\"}");
        check("the command gives the answer", result.contains("What they share") && result.contains("\"creditsSpent\":14"));
        check("and sent the names", state().contains("\\n\\nBRCA1\\nTP53\""));
        mode("401");
        check("the command says what is wrong", post("/commands/automatio/ask", "{\"question\":\"Why?\"}").contains("The API key is wrong"));

        // One question goes on after a restart.
        mode("hold");
        put("/networks/" + network + "/edges/selected", "[]");
        openFromMenu();
        waitFor("the dialog for a question", () -> text("automatio.question") != null);
        check("without a selection there are no names", text("automatio.names") == null);
        ui(() -> { text("automatio.question").setText("What is new?"); return null; });
        press("Ask");
        waitFor("the last question to arrive", () -> state().contains("/job-5"));
    }

    private static void second() throws Exception {
        openFromMenu();
        waitFor("the dialog for a question", () -> text("automatio.question") != null);
        press("Cancel");
        JList<?> list = (JList<?>) find(c -> "automatio.questions".equals(c.getName()));
        check("the questions are still there", list.getModel().getSize() == 6);
        ui(() -> { list.setSelectedIndex(0); return null; });
        check("the last one is running", answer().contains("The agent is working"));
        mode("answer");
        waitFor("its answer", () -> answer().contains("What they share"));
        click(button("automatio.remove"));
        waitFor("the question to go", () -> list.getModel().getSize() == 5);

        // Another network has none of the names.
        ui(() -> { list.setSelectedIndex(3); return null; });
        check("an old answer can still be written", button("automatio.write").isEnabled());
        click(button("automatio.write"));
        waitFor("the word about the network", () -> label("Open the network first.") != null);
        press("OK");

        // The app is switched off and on.
        post("/commands/apps/disable", "{\"app\":\"Automatio\"}");
        waitFor("the app to go", () -> menuItem() == null && find(c -> "automatio.questions".equals(c.getName())) == null);
        check("its thread ended", Thread.getAllStackTraces().keySet().stream().noneMatch(t -> t.getName().equals("Automatio")));
        post("/commands/apps/enable", "{\"app\":\"Automatio\"}");
        waitFor("the app to come back", () -> menuItem() != null);
        openFromMenu();
        waitFor("the dialog for a question", () -> text("automatio.question") != null);
        press("Cancel");
        check("with its questions", ((JList<?>) find(c -> "automatio.questions".equals(c.getName()))).getModel().getSize() == 5);
    }

    // --- Cytoscape

    private static JFrame frame() {
        for (Window window : Window.getWindows()) {
            if (window instanceof JFrame frame && frame.isShowing() && frame.getJMenuBar() != null) return frame;
        }
        return null;
    }

    private static JMenuItem menuItem() {
        for (Component menu : frame().getJMenuBar().getComponents()) {
            if (menu instanceof JMenu apps && "Apps".equals(apps.getText())) {
                for (Component item : apps.getMenuComponents()) {
                    if (item instanceof JMenuItem entry && "Ask Automatio...".equals(entry.getText())) return entry;
                }
            }
        }
        return null;
    }

    private static void openFromMenu() throws Exception {
        EventQueue.invokeLater(() -> menuItem().doClick());
        Thread.sleep(1500);
    }

    private static String createNetwork() throws Exception {
        StringBuilder nodes = new StringBuilder();
        StringBuilder edges = new StringBuilder();
        for (int i = 0; i < GENES.size(); i++) {
            String gene = GENES.get(i);
            String next = GENES.get((i + 1) % GENES.size());
            nodes.append(i == 0 ? "" : ",").append("{\"data\":{\"id\":\"%s\",\"name\":\"%s\",\"full name\":\"full %s\"}}".formatted(gene, gene, gene));
            edges.append(i == 0 ? "" : ",").append("{\"data\":{\"source\":\"%s\",\"target\":\"%s\",\"interaction\":\"pp\",\"name\":\"%s (pp) %s\"}}".formatted(gene, next, gene, next));
        }
        String body = "{\"data\":{\"name\":\"Repair\"},\"elements\":{\"nodes\":[" + nodes + "],\"edges\":[" + edges + "]}}";
        String network = numbers(post("/networks?collection=Test&title=Repair", body)).get(0);
        if (numbers(rest("/networks/" + network + "/views")).isEmpty()) post("/networks/" + network + "/views", "");
        rest("/apply/layouts/circular/" + network);
        rest("/apply/fit/" + network);
        Thread.sleep(1500);
        return network;
    }

    private static List<String> nodes(String network, int from, int to) throws Exception {
        java.util.ArrayList<String> found = new java.util.ArrayList<>();
        for (String gene : GENES.subList(from, to)) {
            found.add(numbers(rest("/networks/" + network + "/nodes?column=name&query=" + gene)).get(0));
        }
        return found;
    }

    /** A right click where the node is drawn, and then the entries of its menu. */
    private static void openFromNode(String network, int index) throws Exception {
        String view = "/networks/" + network + "/views/" + numbers(rest("/networks/" + network + "/views")).get(0);
        String node = view + "/nodes/" + nodes(network, index, index + 1).get(0) + "/";
        double scale = property(view + "/network/NETWORK_SCALE_FACTOR");
        double x = (property(node + "NODE_X_LOCATION") - property(view + "/network/NETWORK_CENTER_X_LOCATION")) * scale;
        double y = (property(node + "NODE_Y_LOCATION") - property(view + "/network/NETWORK_CENTER_Y_LOCATION")) * scale;
        Component canvas = find(c -> c.isShowing() && c.getClass().getName().endsWith("InputHandlerGlassPane"));
        check("the canvas is there", canvas != null);
        mouse(canvas, new Point((int) (canvas.getWidth() / 2.0 + x), (int) (canvas.getHeight() / 2.0 + y)), InputEvent.BUTTON3_DOWN_MASK);
        JMenuItem apps = (JMenuItem) waitForComponent("the menu Apps", c -> c instanceof JMenuItem m && m.isShowing() && "Apps".equals(m.getText()) && !(m.getParent() instanceof javax.swing.JMenuBar));
        mouse(apps, new Point(20, 8), 0);
        JMenuItem entry = (JMenuItem) waitForComponent("the entry of the app", c -> c instanceof JMenuItem m && m.isShowing() && "Ask Automatio About the Selected Nodes...".equals(m.getText()));
        shot("menu");
        mouse(entry, new Point(20, 8), InputEvent.BUTTON1_DOWN_MASK);
        waitFor("the dialog for a question", () -> text("automatio.question") != null);
    }

    private static double property(String path) throws Exception {
        Matcher value = Pattern.compile("\"value\"\\s*:\\s*(-?[\\d.eE-]+)").matcher(rest(path));
        if (!value.find()) throw new AssertionError("No value at " + path);
        return Double.parseDouble(value.group(1));
    }

    private static List<String> numbers(String json) {
        return Pattern.compile("\\d+").matcher(json).results().map(r -> r.group()).toList();
    }

    private static boolean isReady() {
        try {
            return rest("/commands").contains("automatio");
        } catch (Exception e) {
            return false;
        }
    }

    private static String rest(String path) throws Exception {
        return send("GET", path, "");
    }

    private static String post(String path, String body) throws Exception {
        return send("POST", path, body);
    }

    private static void put(String path, String body) throws Exception {
        send("PUT", path, body);
        Thread.sleep(500);
    }

    private static String send(String method, String path, String body) throws Exception {
        HttpRequest request =
                HttpRequest.newBuilder(URI.create(REST + path))
                        .header("Content-Type", "application/json")
                        .method(method, body.isEmpty() ? BodyPublishers.noBody() : BodyPublishers.ofString(body))
                        .build();
        return HttpClient.newHttpClient().send(request, BodyHandlers.ofString()).body();
    }

    // --- the components

    private static JTextComponent text(String name) {
        return (JTextComponent) find(c -> name.equals(c.getName()) && c.isShowing());
    }

    private static List<String> lines(JTextComponent text) {
        return text.getText().lines().toList();
    }

    private static AbstractButton button(String name) {
        return (AbstractButton) find(c -> name.equals(c.getName()));
    }

    private static Component label(String text) {
        return find(c -> c.isShowing() && (c instanceof JLabel l && l.getText() != null && l.getText().contains(text) || c instanceof JTextComponent t && t.getText().contains(text)));
    }

    private static String answer() {
        try {
            return ui(() -> ((JEditorPane) find(c -> "automatio.answer".equals(c.getName()))).getText());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void press(String text) throws Exception {
        click(waitForComponent("the button " + text, c -> c instanceof AbstractButton b && b.isShowing() && text.equals(b.getText())));
    }

    private static void click(Component component) throws Exception {
        // A busy computer can lose a click on a window that was just opened.
        boolean[] arrived = {false};
        MouseAdapter listener = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent event) {
                arrived[0] = true;
            }
        };
        ui(() -> { component.addMouseListener(listener); return null; });
        for (int i = 0; i < 5 && !arrived[0]; i++) {
            mouse(component, new Point(component.getWidth() / 2, component.getHeight() / 2), InputEvent.BUTTON1_DOWN_MASK);
        }
        ui(() -> { component.removeMouseListener(listener); return null; });
        if (!arrived[0]) throw new AssertionError("The click did not arrive");
    }

    private static void mouse(Component component, Point point, int buttonMask) throws Exception {
        // A new window can still move after it is shown.
        Point origin = ui(component::getLocationOnScreen);
        for (Point before = null; !origin.equals(before); origin = ui(component::getLocationOnScreen)) {
            before = origin;
            Thread.sleep(300);
        }
        robot.mouseMove(origin.x + point.x - 1, origin.y + point.y);
        Thread.sleep(300);
        robot.mouseMove(origin.x + point.x, origin.y + point.y);
        if (buttonMask != 0) {
            robot.mousePress(buttonMask);
            robot.mouseRelease(buttonMask);
        }
        Thread.sleep(500);
    }

    private static Component find(Predicate<Component> isIt) {
        for (Window window : Window.getWindows()) {
            Component found = window.isShowing() ? find(window, isIt) : null;
            if (found != null) return found;
        }
        return null;
    }

    private static Component find(Container container, Predicate<Component> isIt) {
        for (Component child : container.getComponents()) {
            if (isIt.test(child)) return child;
            Component found = child instanceof Container inner ? find(inner, isIt) : null;
            if (found != null) return found;
        }
        return null;
    }

    // --- waiting and checking

    private static Component waitForComponent(String what, Predicate<Component> isIt) throws Exception {
        waitFor(what, () -> find(isIt) != null);
        return find(isIt);
    }

    private static void waitFor(String what, Callable<Boolean> isTrue) throws Exception {
        long end = System.currentTimeMillis() + 90_000;
        while (!ui(isTrue)) {
            if (System.currentTimeMillis() > end) throw new AssertionError("Waited in vain for " + what);
            Thread.sleep(200);
        }
        out.println("  ok: " + what);
    }

    private static void check(String what, boolean isTrue) {
        if (!isTrue) throw new AssertionError("Not true: " + what);
        out.println("  ok: " + what);
    }

    private static <T> T ui(Callable<T> action) throws Exception {
        if (EventQueue.isDispatchThread()) return action.call();
        FutureTask<T> task = new FutureTask<>(action);
        EventQueue.invokeLater(task);
        return task.get();
    }

    private static void mode(String mode) throws Exception {
        get("/mode/" + mode);
    }

    private static String state() throws Exception {
        return get("/state");
    }

    private static String get(String path) throws Exception {
        return HttpClient.newHttpClient()
                .send(HttpRequest.newBuilder(URI.create(proxy + path)).build(), BodyHandlers.ofString())
                .body();
    }

    private static void shot(String name) {
        try {
            Thread.sleep(600);
            Rectangle screen = new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
            ImageIO.write(robot.createScreenCapture(screen), "png", new File(shots, name + ".png"));
        } catch (Exception e) {
            e.printStackTrace(out);
        }
    }
}
