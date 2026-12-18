// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.assist;

import com.botmaker.core.assist.McpConfig;
import com.botmaker.core.assist.AssistTurn;
import com.botmaker.core.assist.StudioDriver;
import com.botmaker.core.assist.LiveBot;
import com.botmaker.core.assist.RunLog;
import com.botmaker.core.assist.McpTools;
import com.botmaker.core.assist.Operations;
import com.botmaker.core.assist.McpEndpoint;
import com.botmaker.core.server.CoreServer;
import io.modelcontextprotocol.json.jackson2.JacksonMcpJsonMapper;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import com.botmaker.core.edit.EditWorkspace;
import com.botmaker.core.edit.TypeCatalog;
import com.botmaker.studio.services.RunLogOnBus;
import com.botmaker.plugin.api.History;
import com.botmaker.plugin.api.StudioServices;
import com.botmaker.plugin.api.assist.AgentContext;
import com.botmaker.plugin.api.assist.AgentReply;
import com.botmaker.plugin.api.assist.AssistantTool;
import com.botmaker.plugin.api.overlay.Area;
import com.botmaker.studio.events.CoreApplicationEvents;
import com.botmaker.core.events.EventBus;
import com.botmaker.core.parser.guard.RefusalJournal;
import com.botmaker.core.plugin.HostHistory;
import com.botmaker.java.grammar.ValueGrammar;
import com.botmaker.core.project.ProjectConfig;
import com.botmaker.core.project.ProjectTemplate;
import com.botmaker.core.run.RunEntries;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The MCP endpoint over real HTTP, as a client speaks to it: initialize, list the tools, call them. The bot is two
 * stand-in files held as text and Studio a stand-in driver, so what is asserted is the transport, the auth, the
 * one-edit-one-commit rule, edits to a file that is not the open one, a plugin's tool and its image, and that
 * nothing starts on the game while something runs — not Studio's canvas.
 */
class McpEndpointTest {

    private static final String TOKEN = "test-token";
    private static final Path ROOT = Paths.get("src", "main", "java").toAbsolutePath();
    private static final Path SUBJECT = ROOT.resolve("com/mybot/Subject.java");
    private static final Path OTHER = ROOT.resolve("com/mybot/Other.java");
    private static final String SOURCE = """
            package com.mybot;
            public class Subject {
                public void run() {
                    int count = 3;
                }
            }
            """;
    private static final String OTHER_SOURCE = """
            package com.mybot;
            public class Other {
                public void go() {
                }
            }
            """;

    /** The bot, held as text: Subject is the open file; a commit replaces a file's text. */
    private static final class FakeBot implements LiveBot {
        final Map<Path, String> files = new LinkedHashMap<>(Map.of(SUBJECT, SOURCE, OTHER, OTHER_SOURCE));
        final List<String> commits = new ArrayList<>();

        @Override
        public Optional<AssistTurn> begin(String file) {
            Path path = file.isBlank() ? SUBJECT : LiveBot.resolve(files.keySet(), ROOT, file);
            return Optional.of(new AssistTurn(new EditWorkspace(
                    ProjectConfig.forProject("MyBot", Paths.get("/tmp/projects")), path,
                    List.of(System.getProperty("java.class.path").split(File.pathSeparator)), ROOT,
                    ProjectTemplate.GAME_BOT, null, null,
                    RefusalJournal.in(Path.of(System.getProperty("java.io.tmpdir"), "botmaker-test-refusals")),
                    ValueGrammar.empty(), List.of()), files.get(path), TypeCatalog::declarable));
        }

        @Override
        public String commit(AssistTurn turn, String label) {
            return turn.session().finished(files.get(turn.file()), AssistTurn.labelOf(label)).map(write -> {
                files.put(turn.file(), write.newCode());
                commits.add(turn.file().getFileName().toString());
                return "Applied.";
            }).orElse("Not applied.");
        }

        @Override
        public List<String> files() {
            return files.keySet().stream().map(p -> LiveBot.relative(ROOT, p)).toList();
        }

        /** What another file would say about an edit; null when nothing breaks. */
        String elsewhere;

        @Override
        public Optional<String> breaksElsewhere(AssistTurn turn) {
            return Optional.ofNullable(elsewhere);
        }
    }

    /** Studio, as far as the tools reach it: what was asked is recorded. */
    /** A history of labels alone: what was done, newest last, and what was undone, newest last. */
    private record Steps(List<String> done, List<String> undone) implements History {
        Steps(List<String> done) {
            this(done, new ArrayList<>());
        }
        @Override public boolean canUndo() { return !done.isEmpty(); }
        @Override public boolean canRedo() { return !undone.isEmpty(); }
        @Override public String undoLabel() { return canUndo() ? done.getLast() : ""; }
        @Override public String redoLabel() { return canRedo() ? undone.getLast() : ""; }
        @Override public void undo() { undone.add(done.removeLast()); }
        @Override public void redo() { done.add(undone.removeLast()); }
        @Override public AutoCloseable onChanged(Runnable listener) { return () -> {}; }
        @Override public void batch(String label, Runnable writes) { writes.run(); }
    }

    private static final class FakeDriver implements StudioDriver {
        final List<String> asked = new ArrayList<>();

        record Snap(int size) {}

        @Override public List<Target> targets() {
            return List.of(new Target("com.mybot.Other#go", "Other", "Activities", "com/mybot/Other.java", "go"));
        }
        @Override public String setTarget(String key) { return "set " + StudioDriver.target(targets(), key).key(); }
        @Override public String moveCaret(String file, String blockId) { return "caret"; }
        @Override public String showArea(Area area, String label) { return "boxed"; }
        @Override public String runBot(List<String> pins) { asked.add("run"); return "running"; }
        @Override public String runEntry(RunEntries.Declared entry, String arguments, List<String> pins) { asked.add("entry " + entry.title()); return "running"; }
        @Override public String runActivity(String key) { asked.add("activity " + key); return "running"; }
        @Override public String tryStatement(String file, String blockId, Map<String, String> values) {
            asked.add("try " + blockId + " " + values);
            return "trying";
        }
        @Override public String stop() { return "stopped"; }
        @Override public String rename(String symbol, String to) { asked.add("rename " + symbol + " " + to); return "renamed"; }
        @Override public String revert(String version) {
            asked.add("revert " + version);
            reloading = true;
            return "reverted";
        }
        volatile boolean reloading;
        @Override public boolean reloading() { return reloading; }
        @Override public String checkpoint(String label) { asked.add("checkpoint " + label); return "saved"; }

        /** Two steps made, the plugin window's batch the last: what Studio's history would hold. */
        final Steps steps = new Steps(new ArrayList<>(List.of("Set the slot", "Move 3 cards")));
        @Override public String undo() { return HostHistory.step(steps, true); }
        @Override public String redo() { return HostHistory.step(steps, false); }
        @Override public String createProject(String name, String bot, List<String> plugins) {
            asked.add("create " + name + " " + bot + " " + plugins);
            return "created";
        }

        @Override public String addPlugin(String id, Runnable added) {
            asked.add("add " + id);
            more = true;
            added.run();
            return "added";
        }
        @Override public String removePlugin(String id, boolean deleteFiles, boolean confirm, Runnable removed) {
            asked.add("remove " + id + " " + deleteFiles + " " + confirm);
            if (!confirm) return "would remove";
            more = false;
            removed.run();
            return "removed";
        }
        @Override public String setPluginVersion(String id, String version, boolean rulesFirst, boolean confirm,
                                                 Runnable moved) {
            asked.add("move " + id + " " + version + " " + confirm);
            if (!confirm) return "would move";
            // The answer comes while the user is asked; the move ends later, in finishMove.
            moving = "Moving " + id + ": the user is asked on screen.";
            whenMoved = moved;
            return "asked";
        }
        volatile String moving = "";
        volatile Runnable whenMoved;
        @Override public String pluginMoving() { return moving; }

        /** The user agreed and the pass ended: the version moved to brings the tool. */
        void finishMove() {
            more = true;
            moving = "";
            whenMoved.run();
        }
        @Override public String setParamDefault(String param, String value) {
            asked.add("param " + param + "=" + value);
            return "set";
        }

        /** Whether the plugin add_plugin adds is bound. */
        volatile boolean more;
        /** The open project's folder, and what fake_snap does there besides answering. */
        volatile Path dir;
        volatile Runnable onSnap = () -> {};
        volatile int filesChanged;
        /** What the plugin's current fake_snap draws: changed, it stands for the plugin reloaded. */
        volatile String snapShape = "square";

        @Override
        public Optional<Path> projectDir() {
            return Optional.ofNullable(dir);
        }

        @Override
        public void projectFilesChanged() {
            filesChanged++;
        }

        @Override
        public List<PluginTool> pluginTools() {
            // Read now, as a plugin's loader holds its tool: a reload makes a new one.
            String shape = snapShape;
            AssistantTool<Snap> snap = AssistantTool.named("snap").describedAs("A square picture.")
                    .takes(Snap.class).handledBy((p, ctx) -> {
                        onSnap.run();
                        return AgentReply.text("a " + p.size() + "px " + shape)
                                .and(AgentReply.image(new BufferedImage(p.size(), p.size(), BufferedImage.TYPE_INT_RGB)));
                    });
            List<PluginTool> tools = new ArrayList<>(List.of(new PluginTool("fake_snap", "Fake", snap),
                    new PluginTool("list_files", "Fake", snap)));
            if (more) {
                tools.add(new PluginTool("more_snap", "More", AssistantTool.named("snap").describedAs("Another.")
                        .takesNothing().handledBy((none, ctx) -> AgentReply.text("more"))));
            }
            return tools;
        }

        @Override
        public List<PluginGuide> pluginGuides() {
            return more ? List.of(new PluginGuide("Fake", "One activity per chore."), new PluginGuide("More", "Two."))
                    : List.of(new PluginGuide("Fake", "One activity per chore."));
        }

        @Override
        public AgentContext agentContext() {
            return new AgentContext() {
                @Override public StudioServices services() { return null; }
                @Override public Optional<BufferedImage> frame() { return Optional.empty(); }
                @Override public Optional<Area> watchedArea() { return Optional.empty(); }
            };
        }
    }

    private final HttpClient http = HttpClient.newHttpClient();
    private final ObjectMapper json = new ObjectMapper();
    private final EventBus bus = new EventBus(false);
    private FakeBot bot;
    private FakeDriver driver;
    private RunLog log;
    /** What the run's service says between a request and the bot's start. */
    private volatile boolean compiling;
    private CoreServer server;
    private final List<String> served = new ArrayList<>();
    private String session;
    private int ids = 10;

    @BeforeEach
    void start() throws Exception {
        bot = new FakeBot();
        driver = new FakeDriver();
        log = RunLogOnBus.listen(bus, new RunLog(Clock.systemUTC(), () -> compiling));
        server = CoreServer.start(0, TOKEN, "test",
                new CoreServer.Hooks(CoreServer.Idle.DEFAULT, () -> true, channel -> { }, () -> { }));
        serve();
    }

    @AfterEach
    void stop() {
        server.close();
        log.close();
    }

    /**
     * The tools as the core serves them with a project open in Studio (plan phase 10d, {@code ServedTools}): its own
     * first, each admitted by Studio before it runs, then Studio's; the first of a name wins. Over again when a plugin
     * comes or goes.
     */
    private synchronized void serve() {
        McpSyncServer mcp = server.mcp();
        served.forEach(mcp::removeTool);
        served.clear();
        JacksonMcpJsonMapper mapper = new JacksonMcpJsonMapper(json);
        List<SyncToolSpecification> tools = new ArrayList<>(McpTools.own(mapper, bot).stream().map(this::admitted)
                .toList());
        tools.addAll(McpTools.all(mapper, driver, log, StudioToolGroup.INSTANCE, this::serve));
        for (SyncToolSpecification tool : tools) {
            if (served.contains(tool.tool().name())) continue;
            mcp.addTool(tool);
            served.add(tool.tool().name());
        }
        mcp.notifyToolsListChanged();
    }

    /** {@code tool} asked of Studio first, as the core asks it: refused, or answered with the news after. */
    private SyncToolSpecification admitted(SyncToolSpecification tool) {
        return SyncToolSpecification.builder().tool(tool.tool()).callHandler((exchange, request) -> {
            CallToolResult admitted = McpTools.admit(driver, StudioToolGroup.INSTANCE, request);
            if (Boolean.TRUE.equals(admitted.isError())) return admitted;
            CallToolResult answer = tool.callHandler().apply(exchange, request);
            if (admitted.content() == null || admitted.content().isEmpty()) return answer;
            List<McpSchema.Content> content = new ArrayList<>(answer.content());
            content.addAll(admitted.content());
            return CallToolResult.builder().content(content).isError(answer.isError()).build();
        }).build();
    }

    /** Posts one JSON-RPC message and answers the JSON reply, reading it out of an SSE frame when it is one. */
    private HttpResponse<String> post(String body, String token) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(McpEndpoint.url(server.port())))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (session != null) request.header("Mcp-Session-Id", session);
        HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        response.headers().firstValue("Mcp-Session-Id").ifPresent(id -> session = id);
        return response;
    }

    private JsonNode rpc(String method, String params) throws Exception {
        HttpResponse<String> response = post("{\"jsonrpc\":\"2.0\",\"id\":" + (ids++) + ",\"method\":\"" + method
                + "\",\"params\":" + params + "}", TOKEN);
        assertEquals(200, response.statusCode(), response.body());
        String body = response.body();
        Matcher data = Pattern.compile("(?m)^data:\\s*(\\{.*})\\s*$").matcher(body);
        return json.readTree(data.find() ? data.group(1) : body);
    }

    private JsonNode call(String tool, String arguments) throws Exception {
        return rpc("tools/call", "{\"name\":\"" + tool + "\",\"arguments\":" + arguments + "}");
    }

    private void initialize() throws Exception {
        JsonNode init = rpc("initialize", "{\"protocolVersion\":\"2025-06-18\",\"capabilities\":{},"
                + "\"clientInfo\":{\"name\":\"test\",\"version\":\"1\"}}");
        assertEquals("botmaker-core", init.path("result").path("serverInfo").path("name").asText(), init.toString());
        post("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}", TOKEN);
    }

    private static String text(JsonNode callResult) {
        return callResult.path("result").path("content").path(0).path("text").asText();
    }

    private static boolean isError(JsonNode callResult) {
        return callResult.path("result").path("isError").asBoolean();
    }

    /** {@code method}'s body id in {@code file}, from read_tree. */
    private String bodyOf(String file, String method) throws Exception {
        String tree = text(call("read_tree", "{\"file\":\"" + file + "\",\"method\":\"" + method + "\"}"));
        Matcher body = Pattern.compile("\"name\":\"" + method + "\".*?\"body\":\\{\"id\":\"([^\"]+)\"").matcher(tree);
        assertTrue(body.find(), tree);
        return body.group(1);
    }

    /** edit_code's arguments for one print statement inserted at {@code index} of {@code body}. */
    private static String printAt(String body, int index) {
        return "{\"edits\":[{\"action\":\"insert\",\"bodyId\":\"" + body + "\",\"index\":" + index
                + ",\"paletteId\":\"block:PRINT\"}]}";
    }

    @Test
    void aRequestWithoutTheTokenIsRefused() throws Exception {
        assertEquals(401, post("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}", null).statusCode());
        assertEquals(401, post("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}", "wrong").statusCode());
    }

    @Test
    void theToolsAreListedWithThePluginsOwn() throws Exception {
        initialize();
        JsonNode tools = rpc("tools/list", "{}").path("result").path("tools");
        List<String> names = new ArrayList<>();
        tools.forEach(t -> names.add(t.path("name").asText()));
        assertEquals(List.of("list_files", "list_methods", "list_palette", "read_tree", "list_errors", "edit_code",
                "add_method", "edit_signature", "add_enum", "mark_params",
                "list_targets", "set_target", "move_caret", "show_area", "add_file", "delete_file", "find_usages",
                "rename", "open", "review", "undo", "redo",
                "run_bot", "run_activity", "try_statement", "stop", "quit_studio", "run_state", "answer", "read_trace",
                "reports", "versions", "plugins", "plugin_guide", "migration", "params", "get_settings",
                "set_setting", "list_bots", "create_project", "fake_snap"), names,
                "a plugin's list_files does not shadow Studio's");
        for (String passes : McpTools.WHILE_MOVING) {
            String[] key = passes.split(" ");
            if (key[0].equals(Operations.TOOL)) continue;    // the core's own tool (ServedTools), not this endpoint's
            assertTrue(names.contains(key[0]), "every tool a move lets through is one: " + passes);
            if (key.length == 1) continue;
            List<String> actions = new ArrayList<>();
            tools.path(names.indexOf(key[0])).path("inputSchema").path("properties").path("action").path("enum")
                    .forEach(a -> actions.add(a.asText()));
            assertTrue(actions.contains(key[1]), "every action a move lets through is one: " + passes + " " + actions);
        }
        JsonNode snap = tools.path(names.indexOf("fake_snap"));
        assertEquals("integer", snap.path("inputSchema").path("properties").path("size").path("type").asText(),
                snap.toString());
    }

    @Test
    void eachPluginsGuideIsReadByPluginGuide() throws Exception {
        JsonNode init = rpc("initialize", "{\"protocolVersion\":\"2025-06-18\",\"capabilities\":{},"
                + "\"clientInfo\":{\"name\":\"test\",\"version\":\"1\"}}");
        // The core's instructions are fixed (plan phase 10d): one core serves every project, so no plugin is named.
        assertEquals(McpTools.INSTRUCTIONS, init.path("result").path("instructions").asText());
        post("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}", TOKEN);
        assertEquals("How a bot on Fake is laid out:\nOne activity per chore.", text(call("plugin_guide", "{}")));
        driver.more = true;
        assertTrue(text(call("plugin_guide", "{}")).endsWith("How a bot on More is laid out:\nTwo."),
                "plugin_guide reads the plugins bound now, not the connect's");
        assertEquals("No plugin of this bot says how its bot is laid out.", McpTools.guides(List.of()));
        assertEquals(McpTools.INSTRUCTIONS, McpTools.instructions(List.of()), "no guide, nothing added");
    }

    @Test
    void undoAndRedoNameTheStepTheyTookAndWhatIsNext() throws Exception {
        initialize();
        assertEquals("Took back: Move 3 cards. Next undo: Set the slot. Next redo: Move 3 cards.",
                text(call("undo", "{}")));
        assertEquals("Took back: Set the slot. Nothing more to undo. Next redo: Set the slot.",
                text(call("undo", "{}")));
        assertEquals("Nothing to undo. Next redo: Set the slot.", text(call("undo", "{}")));
        assertEquals("Did again: Set the slot. Next undo: Set the slot. Next redo: Move 3 cards.",
                text(call("redo", "{}")));
        assertEquals("Did again: Move 3 cards. Next undo: Move 3 cards. Nothing more to redo.",
                text(call("redo", "{}")));
        assertEquals("Nothing to redo. Next undo: Move 3 cards.", text(call("redo", "{}")));
    }

    @Test
    void createProjectSplitsItsPluginsAndTakesNoBotAsBlank() throws Exception {
        initialize();
        assertEquals("created", text(call("create_project",
                "{\"name\":\"Firestone\",\"bot\":\"farm\",\"plugins\":\" a, b ,\"}")));
        assertEquals("created", text(call("create_project", "{\"name\":\"Plain\"}")));
        assertEquals(List.of("create Firestone farm [a, b]", "create Plain  []"), driver.asked);
    }

    @Test
    void aPluginAddedIsServedAndOneRemovedGoes() throws Exception {
        initialize();
        assertFalse(toolNames().contains("more_snap"));
        assertEquals("added", text(call("plugins", "{\"action\":\"add\",\"id\":\"more\"}")));
        assertTrue(toolNames().contains("more_snap"), "served without a restart");
        assertEquals("more", text(call("more_snap", "{}")));

        assertEquals("would remove", text(call("plugins", "{\"action\":\"remove\",\"id\":\"more\"}")));
        assertTrue(toolNames().contains("more_snap"), "a preview changes nothing");
        assertEquals("removed", text(call("plugins",
                "{\"action\":\"remove\",\"id\":\"more\",\"deleteFiles\":true,\"confirm\":true}")));
        assertFalse(toolNames().contains("more_snap"));
        assertEquals(List.of("add more", "remove more false false", "remove more true true"), driver.asked);
        assertEquals(1, toolNames().stream().filter("list_files"::equals).count());
    }

    @Test
    void aPluginMovedIsServedAnewOnlyOnceConfirmed() throws Exception {
        initialize();
        assertEquals("would move", text(call("plugins",
                "{\"action\":\"set_version\",\"id\":\"sdk\",\"version\":\"1.4.5-SNAPSHOT\"}")));
        assertFalse(toolNames().contains("more_snap"), "a preview changes nothing");
        assertEquals("asked", text(call("plugins",
                "{\"action\":\"set_version\",\"id\":\"sdk\",\"version\":\"1.4.5-SNAPSHOT\",\"confirm\":true}")));
        assertFalse(toolNames().contains("more_snap"), "nothing moved while the user is asked");

        JsonNode edit = call("versions", "{\"action\":\"checkpoint\",\"label\":\"x\"}");
        assertTrue(isError(edit) && text(edit).contains("Moving sdk: the user is asked on screen.")
                && text(edit).contains("plugins list"), "an action that writes the bot waits for the move: " + edit);
        JsonNode again = call("plugins",
                "{\"action\":\"set_version\",\"id\":\"sdk\",\"version\":\"1.4.4\",\"confirm\":true}");
        assertTrue(isError(again) && text(again).contains("Wait for it"), "one move at a time: " + again);
        assertEquals("stopped", text(call("stop", "{}")), "a tool that touches neither answers");
        assertFalse(text(call("plugins", "{\"action\":\"search\"}")).contains("Wait for it"),
                "an action that touches neither answers");

        driver.finishMove();
        assertTrue(toolNames().contains("more_snap"), "the moved plugin's tools are served without a restart");
        assertEquals("saved", text(call("versions", "{\"action\":\"checkpoint\",\"label\":\"x\"}")));
        assertEquals(List.of("move sdk 1.4.5-SNAPSHOT false", "move sdk 1.4.5-SNAPSHOT true", "checkpoint x"),
                driver.asked);
    }

    @Test
    void aCallThatAsksOnScreenAnswersAtOnceAndALaterAnswerSaysHowItEnded() throws Exception {
        initialize();
        OnScreen.forget();
        CountDownLatch answered = new CountDownLatch(1);
        String started = OnScreen.start("Adding Farm", "Add a plugin?", () -> {
            try {
                answered.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return "Added Farm 1.0.";
        });
        assertTrue(started.contains("\"Add a plugin?\"") && !started.contains("ui press"),
                "ui is named only where it is served: " + started);
        try {
            JsonNode edit = call("versions", "{\"action\":\"checkpoint\",\"label\":\"x\"}");
            assertTrue(isError(edit) && text(edit).contains("asked on screen \"Add a plugin?\" (Adding Farm)"),
                    "an action that writes the bot waits for the question: " + edit);
            assertThrows(IllegalArgumentException.class, () -> OnScreen.start("Removing Farm", "Remove?", () -> ""),
                    "one question at a time");
            assertEquals("stopped", text(call("stop", "{}")), "a tool that touches neither answers");
        } finally {
            answered.countDown();
        }
        for (int i = 0; i < 100 && !OnScreen.busy().isEmpty(); i++) Thread.sleep(20);
        JsonNode after = call("stop", "{}");
        assertEquals("The question on screen ended. Added Farm 1.0.",
                after.path("result").path("content").path(1).path("text").asText(), after.toString());
        assertEquals(1, call("stop", "{}").path("result").path("content").size(), "said once");
        assertEquals("saved", text(call("versions", "{\"action\":\"checkpoint\",\"label\":\"x\"}")));
    }

    @Test
    void versionsAndParametersGoToStudio() throws Exception {
        initialize();
        assertEquals("saved", text(call("versions", "{\"action\":\"checkpoint\",\"label\":\"Before the loop\"}")));
        assertEquals("set", text(call("params",
                "{\"action\":\"set_default\",\"param\":\"Parameters.rounds\",\"value\":\"3\"}")));
        assertTrue(isError(call("params", "{\"action\":\"list\"}")), "what the driver lacks is refused");
        JsonNode foreign = call("params", "{\"action\":\"set_default\",\"param\":\"x\",\"value\":\"3\",\"confirm\":true}");
        assertTrue(isError(foreign) && text(foreign).contains("confirm"),
                "a field no action takes is refused, named: " + text(foreign));

        bus.publish(new CoreApplicationEvents.ProgramStartedEvent());
        JsonNode during = call("versions", "{\"action\":\"revert\",\"version\":\"abc1234\"}");
        assertTrue(isError(during) && text(during).contains("Stop it first"), "no revert under a run: " + during);
        bus.publish(new CoreApplicationEvents.ProgramStoppedEvent());
        assertEquals("reverted", text(call("versions", "{\"action\":\"revert\",\"version\":\"abc1234\"}")));
        for (String[] tool : List.of(new String[] {"run_bot", "{}"},
                new String[] {"versions", "{\"action\":\"checkpoint\",\"label\":\"x\"}"},
                new String[] {"fake_snap", "{\"size\":1}"}, new String[] {"edit_code", printAt("b", 0)})) {
            JsonNode after = call(tool[0], tool[1]);
            assertTrue(isError(after) && text(after).contains("switching the project"), tool[0] + " before the reload: " + after);
        }
        assertTrue(bot.commits.isEmpty(), "no edit lands over the restored files");
        assertEquals(List.of("checkpoint Before the loop", "param Parameters.rounds=3", "revert abc1234"), driver.asked);
    }

    private List<String> toolNames() throws Exception {
        List<String> names = new ArrayList<>();
        rpc("tools/list", "{}").path("result").path("tools").forEach(t -> names.add(t.path("name").asText()));
        return names;
    }

    @Test
    void anAcceptedEditIsCommittedOnItsOwn() throws Exception {
        initialize();
        JsonNode insert = call("edit_code", printAt(bodyOf("", "run"), 1));
        assertFalse(isError(insert), insert.toString());
        assertTrue(text(insert).contains("Applied."), text(insert));
        // The ids it shifted come back with it, so the assistant need not read the tree again.
        assertTrue(text(insert).contains("The methods it reshaped") && text(insert).contains(".run()\n  body "),
                text(insert));
        assertFalse(text(insert).contains("\"slots\""), "an outline, not the tree: " + text(insert));
        assertEquals(List.of("Subject.java"), bot.commits);
        assertTrue(bot.files.get(SUBJECT).contains("System.out.println"), bot.files.get(SUBJECT));
    }

    @Test
    void aFileThatIsNotOpenIsEditedByName() throws Exception {
        initialize();
        assertTrue(text(call("list_files", "{}")).contains("com/mybot/Other.java"));
        JsonNode insert = call("edit_code", "{\"file\":\"Other\"," + printAt(bodyOf("Other", "go"), 0).substring(1));
        assertFalse(isError(insert), insert.toString());
        assertEquals(List.of("Other.java"), bot.commits);
        assertEquals(SOURCE, bot.files.get(SUBJECT), "the open file is untouched");

        assertTrue(text(call("list_methods", "{\"file\":\"Other\"}")).startsWith("Other.go"));
        JsonNode byOwner = call("read_tree", "{\"file\":\"Other\",\"method\":\"Other.go\"}");
        assertFalse(isError(byOwner), "list_methods' spelling reads: " + byOwner);

        JsonNode unknown = call("read_tree", "{\"file\":\"Nowhere\"}");
        assertTrue(isError(unknown) && text(unknown).contains("list_files"), unknown.toString());
    }

    @Test
    void aRefusedEditCommitsNothingAndSaysWhy() throws Exception {
        initialize();
        JsonNode insert = call("edit_code", printAt("nowhere", 0));
        assertTrue(isError(insert), insert.toString());
        assertTrue(text(insert).startsWith("REFUSED"), text(insert));
        assertTrue(bot.commits.isEmpty());
        assertEquals(SOURCE, bot.files.get(SUBJECT));
    }

    @Test
    void severalEditsLandAsOneStepOrNotAtAll() throws Exception {
        initialize();
        String body = bodyOf("", "run");
        JsonNode both = call("edit_code", "{\"edits\":["
                + "{\"action\":\"insert\",\"bodyId\":\"" + body + "\",\"index\":1,\"paletteId\":\"block:PRINT\"},"
                + "{\"action\":\"insert\",\"bodyId\":\"" + body + "\",\"index\":1,\"paletteId\":\"block:PRINT\"}]}");
        assertFalse(isError(both), both.toString());
        assertEquals(1, bot.commits.size(), "one undo step");
        String after = bot.files.get(SUBJECT);
        assertEquals(2, after.split("System.out.println", -1).length - 1, after);

        JsonNode half = call("edit_code", "{\"edits\":["
                + "{\"action\":\"insert\",\"bodyId\":\"" + body + "\",\"index\":0,\"paletteId\":\"block:PRINT\"},"
                + "{\"action\":\"delete\",\"blockId\":\"nowhere\"}]}");
        assertTrue(isError(half), half.toString());
        assertTrue(text(half).contains("edit 2 of 2"), text(half));
        assertEquals(1, bot.commits.size(), "nothing of a refused batch is kept");
        assertEquals(after, bot.files.get(SUBJECT));

        JsonNode short1 = call("edit_code", "{\"edits\":[{\"action\":\"insert\",\"bodyId\":\"" + body + "\"}]}");
        assertTrue(isError(short1), short1.toString());
        assertEquals("REFUSED: edit_code: 'edits[0].index' is required for insert", text(short1),
                "the contract checks what the schema cannot say: which fields an action needs");

        // A move is one more edit: the second print goes above the first.
        String tree = text(call("read_tree", "{\"method\":\"run\"}"));
        Matcher prints = Pattern.compile("\"id\":\"([^\"]+)\"[^{}]*?System.out.println").matcher(tree);
        assertTrue(prints.find() && prints.find(), tree);
        JsonNode moved = call("edit_code", "{\"edits\":[{\"action\":\"move\",\"blockId\":\"" + prints.group(1)
                + "\",\"bodyId\":\"" + body + "\",\"index\":0}]}");
        assertFalse(isError(moved), moved.toString());
        assertEquals(2, bot.commits.size(), moved.toString());
        String reordered = bot.files.get(SUBJECT);
        assertTrue(reordered.indexOf("System.out.println") < reordered.indexOf("int count"), reordered);
    }

    /** A slot's value and a variable's name are edit_code actions too, set and edit_variable (2026-10-15). */
    @Test
    void aSlotIsSetAndAVariableRenamedThroughEditCode() throws Exception {
        initialize();
        String tree = text(call("read_tree", "{\"method\":\"run\"}"));
        Matcher declared = Pattern.compile("\"id\":\"([^\"]+)\"[^{}]*?int count[^{}]*?\"slots\":\\[\\{\"id\":\"([^\"]+)\"")
                .matcher(tree);
        assertTrue(declared.find(), tree);

        JsonNode set = call("edit_code", "{\"edits\":[{\"action\":\"set\",\"slotId\":\"" + declared.group(2)
                + "\",\"value\":\"7\"}]}");
        assertFalse(isError(set), set.toString());
        assertTrue(bot.files.get(SUBJECT).contains("int count = 7;"), bot.files.get(SUBJECT));

        JsonNode renamed = call("edit_code", "{\"edits\":[{\"action\":\"edit_variable\",\"blockId\":\""
                + declared.group(1) + "\",\"name\":\"total\"}]}");
        assertFalse(isError(renamed), renamed.toString());
        assertTrue(bot.files.get(SUBJECT).contains("int total = 7;"), bot.files.get(SUBJECT));
        assertEquals(2, bot.commits.size(), "one step each");
    }

    @Test
    void aSignatureChangeThatBreaksAnotherFileIsNotKept() throws Exception {
        initialize();
        JsonNode added = call("add_method", "{\"name\":\"rest\",\"returns\":\"void\","
                + "\"params\":[{\"name\":\"seconds\",\"type\":\"int\"}]}");
        assertFalse(isError(added), added.toString());
        assertTrue(bot.files.get(SUBJECT).contains("rest(int seconds)"), bot.files.get(SUBJECT));

        bot.elsewhere = "That change would stop the bot compiling (Other.java:3 …)";
        JsonNode changed = call("edit_signature", "{\"method\":\"rest\",\"name\":\"pause\"}");
        assertTrue(isError(changed) && text(changed).contains("Other.java:3"), changed.toString());
        assertEquals(1, bot.commits.size(), "only the add was kept");

        bot.elsewhere = null;
        assertFalse(isError(call("edit_signature", "{\"method\":\"rest\",\"name\":\"pause\"}")));
        assertTrue(bot.files.get(SUBJECT).contains("pause(int seconds)"), bot.files.get(SUBJECT));
    }

    @Test
    void navigationGoesToStudioAndWhatItLacksIsRefused() throws Exception {
        initialize();
        assertEquals("renamed", text(call("rename", "{\"symbol\":\"Other.go\",\"to\":\"start\"}")));
        assertEquals(List.of("rename Other.go start"), driver.asked);
        JsonNode review = call("review", "{\"action\":\"list\"}");
        assertTrue(isError(review) && text(review).startsWith("REFUSED"), review.toString());
    }

    @Test
    void aPluginToolAnswersWithItsImage() throws Exception {
        initialize();
        JsonNode snap = call("fake_snap", "{\"size\":4}");
        assertFalse(isError(snap), snap.toString());
        JsonNode content = snap.path("result").path("content");
        assertEquals("a 4px square", content.path(0).path("text").asText());
        assertEquals("image", content.path(1).path("type").asText(), content.toString());
        assertEquals("image/png", content.path(1).path("mimeType").asText());

        JsonNode wrong = call("fake_snap", "{\"size\":\"big\"}");
        assertTrue(isError(wrong), wrong.toString());
    }

    /** A plugin reloaded since its tools were served answers as it is now: the served one's loader is closed. */
    @Test
    void aPluginToolCallReachesThePluginAsItIsNow() throws Exception {
        initialize();
        driver.snapShape = "circle";
        assertEquals("a 2px circle", text(call("fake_snap", "{\"size\":2}")));
    }

    @Test
    void aFileAPluginToolPutsAtTheBotsRootReachesTheExplorer(@TempDir Path bot) throws Exception {
        initialize();
        driver.dir = bot;
        Files.setLastModifiedTime(bot, FileTime.fromMillis(0));
        call("fake_snap", "{\"size\":1}");
        assertEquals(0, driver.filesChanged, "nothing written, nothing to list again");

        driver.onSnap = () -> {
            try {
                Files.writeString(bot.resolve("README.md"), "# The bot\n");
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        };
        call("fake_snap", "{\"size\":1}");
        assertEquals(1, driver.filesChanged, "a new file at the root is listed");
    }

    @Test
    void anUnknownEntryIsRefusedNamingTheDeclaredOnes() throws Exception {
        initialize();
        JsonNode refused = call("run_bot", "{\"entry\":\"Explore map\"}");
        assertTrue(isError(refused) && text(refused).endsWith("Declared: none."), refused.toString());
        assertTrue(driver.asked.isEmpty(), "nothing was started");
    }

    @Test
    void aWaitedRunAnswersWithItsOwnTrace() throws Exception {
        initialize();
        bus.publish(new CoreApplicationEvents.ProgramStartedEvent());
        bus.publish(new CoreApplicationEvents.OutputAppendedEvent("an earlier run\n"));
        bus.publish(new CoreApplicationEvents.ProgramStoppedEvent());

        Thread game = new Thread(() -> {
            try {
                Thread.sleep(300);
            } catch (InterruptedException e) {
                return;
            }
            bus.publish(new CoreApplicationEvents.ProgramStartedEvent());
            bus.publish(new CoreApplicationEvents.OutputAppendedEvent("looking\njava.lang.IllegalStateException: no ore\n"));
            bus.publish(new CoreApplicationEvents.ProgramStoppedEvent());
        });
        game.start();
        String run = text(call("run_bot", "{\"wait\":10}"));
        game.join();
        assertTrue(run.startsWith("running\nNothing runs"), run);
        assertTrue(run.contains("looking") && run.contains("no ore"), run);
        assertFalse(run.contains("an earlier run"), "only this run's lines: " + run);

        // Asked for, and nothing started: the answer must not pass the earlier run off as this one.
        String never = text(call("run_bot", "{\"wait\":5}"));
        assertTrue(never.contains("It did not start"), never);

        String errors = text(call("read_trace", "{\"level\":\"warn\"}"));
        assertTrue(errors.contains("no ore") && !errors.contains("looking"), errors);
        assertTrue(text(call("read_trace", "{\"this_run\":false}")).contains("an earlier run"));
    }

    @Test
    void nothingStartsOnTheGameWhileSomethingRuns() throws Exception {
        initialize();
        assertFalse(isError(call("try_statement", "{\"blockId\":\"b1\",\"values\":{\"n\":\"3\"}}")));
        assertEquals(List.of("try b1 {n=3}"), driver.asked);

        // Asked for and still compiling: the bot has not started, and a second one must not.
        compiling = true;
        JsonNode during = call("run_bot", "{}");
        assertTrue(isError(during) && text(during).contains("compiling"), during.toString());
        compiling = false;

        bus.publish(new CoreApplicationEvents.ProgramStartedEvent());
        JsonNode refused = call("try_statement", "{\"blockId\":\"b1\"}");
        assertTrue(isError(refused) && text(refused).contains("Stop it first"), refused.toString());
        assertTrue(isError(call("run_activity", "{\"target\":\"Other.go\"}")));
        assertTrue(isError(call("run_bot", "{}")));
        assertEquals(1, driver.asked.size(), "the driver was not asked again");
        assertTrue(text(call("run_state", "{}")).startsWith("Running the bot"));

        bus.publish(new CoreApplicationEvents.OutputAppendedEvent("hello\nwor"));
        bus.publish(new CoreApplicationEvents.ProgramStoppedEvent());
        String trace = text(call("read_trace", "{\"lines\":5}"));
        assertTrue(trace.contains("hello\nwor\n── stopped the bot"), trace);
        assertTrue(text(call("run_state", "{}")).startsWith("Nothing runs"));
    }

    @Test
    void theConfigSurvivesARestartWithItsToken(@TempDir Path dir) {
        Path saved = dir.resolve("mcp.json");
        McpConfig fresh = McpConfig.read(saved);
        assertFalse(fresh.enabled());
        assertEquals(McpConfig.DEFAULT_PORT, fresh.port());
        fresh.withEnabled(true).write(saved);

        McpConfig again = McpConfig.read(saved);
        assertTrue(again.enabled());
        assertEquals(fresh.token(), again.token());
    }

    @Test
    void theCopiedCommandKeepsTheTokenInAPrivateFileAndDeniesEdits(@TempDir Path dir) throws IOException {
        McpConfig config = McpConfig.read(dir.resolve("mcp.json"));
        Path file = dir.resolve("claude-mcp.json");
        String command = config.claudeCodeCommand(file);
        assertFalse(command.contains(config.token()), "the token is not on the command line");
        assertTrue(Files.readString(file).contains("Bearer " + config.token()));
        assertTrue(command.startsWith("claude --mcp-config " + file + " --allowedTools mcp__botmaker "),
                command);
        assertTrue(command.contains("--disallowedTools Edit Write NotebookEdit \"Bash(sed -i *)\""),
                command);
        assertTrue(command.contains("--append-system-prompt \"You are running inside BotMaker Studio."), command);
    }
}
