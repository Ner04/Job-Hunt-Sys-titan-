package app.jobhunt.applying;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The person's own Chrome or Edge, in a separate window with its own profile, driven through the browser's developer connection.
 * It stays visible, so they can watch and take over. It does not hide what it is, and never answers a "prove you are human" check.
 */
public final class Browser implements AutoCloseable {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final Process process;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final WebSocket socket;
    private final AtomicInteger ids = new AtomicInteger();
    private final Map<Integer, CompletableFuture<JsonNode>> waiting = new ConcurrentHashMap<>();

    Browser(Path profile) throws IOException {
        String exe = find();
        if (exe == null) throw new IOException("Install Google Chrome or Microsoft Edge first. jobHunt fills in forms there.");
        Files.createDirectories(profile);
        Path port = profile.resolve("DevToolsActivePort");
        Files.deleteIfExists(port);
        // A profile of its own, so the everyday browser, its sign-ins and its history are never touched.
        var cmd = new ArrayList<>(List.of(exe, "--remote-debugging-port=0", "--user-data-dir=" + profile, "--no-first-run", "--no-default-browser-check", "--window-size=1100,900",
                // The person is usually looking at jobHunt while this window is behind it, so it must not be put to sleep.
                "--disable-background-timer-throttling", "--disable-backgrounding-occluded-windows", "--disable-renderer-backgrounding"));
        String extra = System.getenv("JOBHUNT_TEST_BROWSER_ARGS");
        if (extra != null) cmd.addAll(List.of(extra.split(" ")));
        cmd.add("about:blank");
        process = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        try {
            String at = null;
            for (int i = 0; i < 150 && at == null; i++) {
                pause(200);
                // The number of the port comes first, on a line of its own.
                if (Files.exists(port)) { String s = Files.readString(port); if (s.contains("\n")) at = s.lines().findFirst().orElseThrow(); }
            }
            if (at == null) throw new IOException("The browser window did not open.");
            var res = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + at + "/json/list")).timeout(Duration.ofSeconds(10)).build(), HttpResponse.BodyHandlers.ofString());
            String page = null;
            for (JsonNode t : JSON.readTree(res.body())) if (t.path("type").asText().equals("page")) { page = t.path("webSocketDebuggerUrl").asText(); break; }
            if (page == null) throw new IOException("The browser window did not open.");
            socket = http.newWebSocketBuilder().buildAsync(URI.create(page), new Listener()).get(10, TimeUnit.SECONDS);
            call("Page.enable", JSON.createObjectNode());
            // Without this, a page behind another window ignores typing and clicks.
            call("Emulation.setFocusEmulationEnabled", JSON.createObjectNode().put("enabled", true));
        } catch (Exception e) {
            process.destroy();
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            throw e instanceof IOException io ? io : new IOException("The browser window could not be used.", e);
        }
    }

    static String find() {
        String chosen = System.getenv("JOBHUNT_BROWSER"), os = System.getProperty("os.name").toLowerCase();
        var places = new ArrayList<String>();
        if (chosen != null) places.add(chosen);
        if (os.contains("mac")) for (String home : List.of("", System.getProperty("user.home"))) {
            places.add(home + "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome");
            places.add(home + "/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge");
        } else if (os.contains("win")) {
            for (String base : new String[] {System.getenv("ProgramFiles"), System.getenv("ProgramFiles(x86)"), System.getenv("LOCALAPPDATA")})
                if (base != null) { places.add(base + "\\Google\\Chrome\\Application\\chrome.exe"); places.add(base + "\\Microsoft\\Edge\\Application\\msedge.exe"); }
        } else places.addAll(List.of("/usr/bin/google-chrome", "/usr/bin/chromium", "/usr/bin/microsoft-edge"));
        return places.stream().filter(p -> new File(p).canExecute()).findFirst().orElse(null);
    }

    private final class Listener implements WebSocket.Listener {
        private final StringBuilder text = new StringBuilder();
        @Override public CompletionStage<?> onText(WebSocket s, CharSequence part, boolean last) {
            text.append(part);
            if (last) {
                try {
                    JsonNode m = JSON.readTree(text.toString());
                    var f = m.has("id") ? waiting.remove(m.get("id").asInt()) : null;
                    if (f != null) f.complete(m);
                    // An open alert would stop everything else, so close it.
                    if (m.path("method").asText().equals("Page.javascriptDialogOpening")) send("Page.handleJavaScriptDialog", JSON.createObjectNode().put("accept", m.path("params").path("type").asText().equals("beforeunload")));
                } catch (IOException e) { e.printStackTrace(); }
                text.setLength(0);
            }
            s.request(1);
            return null;
        }
        @Override public CompletionStage<?> onClose(WebSocket s, int code, String why) { gone(); return null; }
        @Override public void onError(WebSocket s, Throwable e) { gone(); }
        private void gone() { waiting.values().forEach(f -> f.completeExceptionally(new IOException("closed"))); waiting.clear(); }
    }

    private synchronized CompletableFuture<JsonNode> send(String method, ObjectNode params) {
        int id = ids.incrementAndGet();
        var f = new CompletableFuture<JsonNode>();
        waiting.put(id, f);
        var m = JSON.createObjectNode().put("id", id).put("method", method);
        m.set("params", params);
        socket.sendText(m.toString(), true).whenComplete((x, e) -> { if (e != null) f.completeExceptionally(e); });
        return f;
    }

    private JsonNode call(String method, ObjectNode params) throws IOException {
        try {
            JsonNode r = send(method, params).get(30, TimeUnit.SECONDS);
            if (r.has("error")) throw new IOException("The browser refused a step: " + r.path("error").path("message").asText());
            return r.path("result");
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException("Stopped"); }
        catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) { throw new IOException(open() ? "The browser did not answer." : "The browser window was closed."); }
    }

    public boolean open() { return process.isAlive() && !socket.isInputClosed(); }

    public void go(String url) throws IOException {
        JsonNode r = call("Page.navigate", JSON.createObjectNode().put("url", url));
        if (r.hasNonNull("errorText")) throw new IOException("The form could not be opened. Check your internet connection.");
        call("Page.bringToFront", JSON.createObjectNode());
    }

    /** Runs a function in the page with these arguments, and returns what it gives back. Values are passed as data, never pasted into code. */
    public JsonNode run(String function, Object... args) throws IOException {
        var p = JSON.createObjectNode().put("expression", "(" + function + ").apply(null, " + JSON.writeValueAsString(args) + ")").put("awaitPromise", true).put("returnByValue", true).put("userGesture", true);
        JsonNode r = call("Runtime.evaluate", p);
        if (r.has("exceptionDetails")) throw new IOException("The page did not work as expected: " + r.path("exceptionDetails").path("exception").path("description").asText().lines().findFirst().orElse(""));
        return r.path("result").path("value");
    }

    /** Types into whatever has the focus, the way a keyboard would. */
    public void type(String text) throws IOException { call("Input.insertText", JSON.createObjectNode().put("text", text)); }

    /** Clicks a place on the page with the mouse. Some forms ignore anything else. */
    public void click(double x, double y) throws IOException {
        for (String t : List.of("mouseMoved", "mousePressed", "mouseReleased"))
            call("Input.dispatchMouseEvent", JSON.createObjectNode().put("type", t).put("x", x).put("y", y).put("button", t.equals("mouseMoved") ? "none" : "left").put("clickCount", t.equals("mouseMoved") ? 0 : 1));
    }

    public void key(String name, int code) throws IOException {
        for (String t : List.of("keyDown", "keyUp")) call("Input.dispatchKeyEvent", JSON.createObjectNode().put("type", t).put("key", name).put("code", name).put("windowsVirtualKeyCode", code));
    }

    public void attach(String selector, Path file) throws IOException {
        JsonNode root = call("DOM.getDocument", JSON.createObjectNode()).path("root"), node = call("DOM.querySelector", JSON.createObjectNode().put("nodeId", root.path("nodeId").asInt()).put("selector", selector));
        if (node.path("nodeId").asInt() == 0) throw new IOException("The form has no place for a resume.");
        var p = JSON.createObjectNode().put("nodeId", node.path("nodeId").asInt());
        p.putArray("files").add(file.toAbsolutePath().toString());
        call("DOM.setFileInputFiles", p);
    }

    public static void pause(long ms) throws IOException {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException("Stopped"); }
    }

    @Override public void close() {
        if (process.isAlive()) try { send("Browser.close", JSON.createObjectNode()).get(3, TimeUnit.SECONDS); } catch (Exception e) { /* closed below */ }
        try { if (!process.waitFor(3, TimeUnit.SECONDS)) process.destroy(); } catch (InterruptedException e) { process.destroy(); Thread.currentThread().interrupt(); }
        http.shutdownNow();
    }
}
