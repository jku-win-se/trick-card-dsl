import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * GameServer hosts the lightweight HTTP API and serves the browser card table interface
 * for interactive Henshin transformation execution.
 */
public class GameServer {

    public static final int DEFAULT_PORT = 8765;

    private final GameSession session;
    private final File webRoot;
    private HttpServer server;

    public GameServer(GameSession session, File webRoot) {
        this.session = session;
        this.webRoot = webRoot;
    }

    public void start(int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress(port), 0);

        // API Endpoints
        server.createContext("/api/state", new StateHandler());
        server.createContext("/api/actions", new ActionsHandler());
        server.createContext("/api/apply", new ApplyHandler());
        server.createContext("/api/undo", new UndoHandler());
        server.createContext("/api/new", new NewHandler());
        server.createContext("/api/load", new LoadHandler());
        server.createContext("/api/save", new SaveHandler());

        // Web Static Files
        server.createContext("/", new StaticFileHandler());

        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        server.start();
        System.out.println("TrickCardDSL Henshin Game Server listening on http://localhost:" + port);
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private class StateHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (handleOptions(exchange)) return;
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendError(exchange, 405, "Method not allowed");
                return;
            }

            try {
                String json = session.getStateJson();
                sendJson(exchange, 200, json);
            } catch (Exception e) {
                sendJsonError(exchange, 500, e.getMessage());
            }
        }
    }

    private class ActionsHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (handleOptions(exchange)) return;
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendError(exchange, 405, "Method not allowed");
                return;
            }

            try {
                List<ActionFinder.ActionInfo> actions = session.getAvailableActions();
                StringBuilder sb = new StringBuilder();
                sb.append("{\"phase\":\"").append(session.getCurrentPhase().name()).append("\",");
                sb.append("\"undoCount\":").append(session.getUndoCount()).append(",");
                sb.append("\"actions\":[");
                for (int i = 0; i < actions.size(); i++) {
                    if (i > 0) sb.append(",");
                    ActionFinder.ActionInfo a = actions.get(i);
                    sb.append("{")
                      .append("\"id\":").append(escapeJson(a.id)).append(",")
                      .append("\"ruleName\":").append(escapeJson(a.ruleName)).append(",")
                      .append("\"label\":").append(escapeJson(a.label)).append(",")
                      .append("\"category\":").append(escapeJson(a.category)).append(",")
                      .append("\"isRule\":").append(a.isRule).append(",")
                      .append("\"isAdvanced\":").append(a.isAdvanced).append(",")
                      .append("\"cardName\":").append(escapeJson(a.cardName)).append(",")
                      .append("\"suitName\":").append(escapeJson(a.suitName)).append(",")
                      .append("\"playerName\":").append(escapeJson(a.playerName)).append(",")
                      .append("\"attributes\":{");
                    int attrIdx = 0;
                    for (Map.Entry<String, String> entry : a.attributes.entrySet()) {
                        if (attrIdx > 0) sb.append(",");
                        sb.append(escapeJson(entry.getKey())).append(":").append(escapeJson(entry.getValue()));
                        attrIdx++;
                    }
                    sb.append("},\"params\":{");
                    int paramIdx = 0;
                    for (Map.Entry<String, String> entry : a.params.entrySet()) {
                        if (paramIdx > 0) sb.append(",");
                        sb.append(escapeJson(entry.getKey())).append(":").append(escapeJson(entry.getValue()));
                        paramIdx++;
                    }
                    sb.append("}}");
                }
                sb.append("]}");
                sendJson(exchange, 200, sb.toString());
            } catch (Exception e) {
                sendJsonError(exchange, 500, e.getMessage());
            }
        }
    }

    private class ApplyHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (handleOptions(exchange)) return;
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendError(exchange, 405, "Method not allowed");
                return;
            }

            String body = readBody(exchange);
            String actionId = extractJsonString(body, "actionId");
            if (actionId == null || actionId.isEmpty()) {
                actionId = extractJsonString(body, "ruleName");
            }

            if (actionId == null || actionId.isEmpty()) {
                sendJsonError(exchange, 400, "Missing 'actionId' or 'ruleName' in request body");
                return;
            }

            Map<String, String> params = extractJsonMap(body, "params");

            try {
                boolean success = session.applyAction(actionId, params);
                String stateJson = session.getStateJson();
                String res = "{\"success\":" + success + ",\"state\":" + stateJson + "}";
                sendJson(exchange, success ? 200 : 400, res);
            } catch (Exception e) {
                sendJsonError(exchange, 500, "Failed to apply action: " + e.getMessage());
            }
        }
    }

    private class UndoHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (handleOptions(exchange)) return;
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendError(exchange, 405, "Method not allowed");
                return;
            }

            try {
                boolean undone = session.undo();
                String stateJson = session.getStateJson();
                String res = "{\"success\":" + undone + ",\"undoCount\":" + session.getUndoCount() + ",\"state\":" + stateJson + "}";
                sendJson(exchange, 200, res);
            } catch (Exception e) {
                sendJsonError(exchange, 500, e.getMessage());
            }
        }
    }

    private class NewHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (handleOptions(exchange)) return;
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendError(exchange, 405, "Method not allowed");
                return;
            }

            try {
                session.resetNew();
                String stateJson = session.getStateJson();
                String res = "{\"success\":true,\"state\":" + stateJson + "}";
                sendJson(exchange, 200, res);
            } catch (Exception e) {
                sendJsonError(exchange, 500, e.getMessage());
            }
        }
    }

    private class LoadHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (handleOptions(exchange)) return;
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendError(exchange, 405, "Method not allowed");
                return;
            }

            String body = readBody(exchange);
            String path = extractJsonString(body, "path");
            if (path == null || path.isEmpty()) {
                sendJsonError(exchange, 400, "Missing 'path' in load request");
                return;
            }

            File repoRoot = GameSession.findRepoRoot().getCanonicalFile();
            File target = new File(path);
            if (!target.isAbsolute()) {
                target = new File(repoRoot, path);
                if (!target.exists()) {
                    File fallback = new File(new File(repoRoot, "saves"), path);
                    if (fallback.exists()) {
                        target = fallback;
                    }
                }
            }

            File canonicalTarget = target.getCanonicalFile();
            if (!canonicalTarget.toPath().startsWith(repoRoot.toPath())) {
                sendJsonError(exchange, 403, "Access denied: Path is outside repository boundary");
                return;
            }

            if (!canonicalTarget.exists()) {
                sendJsonError(exchange, 404, "File not found: " + target.getAbsolutePath());
                return;
            }

            try {
                session.load(canonicalTarget);
                String stateJson = session.getStateJson();
                String res = "{\"success\":true,\"loadedPath\":" + escapeJson(canonicalTarget.getAbsolutePath()) + ",\"state\":" + stateJson + "}";
                sendJson(exchange, 200, res);
            } catch (Exception e) {
                sendJsonError(exchange, 500, "Load error: " + e.getMessage());
            }
        }
    }

    private class SaveHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (handleOptions(exchange)) return;
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendError(exchange, 405, "Method not allowed");
                return;
            }

            String body = readBody(exchange);
            String path = extractJsonString(body, "path");
            if (path == null || path.isEmpty()) {
                path = "saved_game_" + System.currentTimeMillis() + ".xmi";
            }

            File repoRoot = GameSession.findRepoRoot().getCanonicalFile();
            File target = new File(path);
            if (!target.isAbsolute()) {
                if (!path.contains("/") && !path.contains("\\")) {
                    if (path.contains("..")) {
                        sendJsonError(exchange, 400, "Invalid filename: path traversal not allowed");
                        return;
                    }
                    File savesDir = new File(repoRoot, "saves");
                    if (!savesDir.exists()) {
                        savesDir.mkdirs();
                    }
                    target = new File(savesDir, path);
                } else {
                    target = new File(repoRoot, path);
                }
            }

            File canonicalTarget = target.getCanonicalFile();
            if (!canonicalTarget.toPath().startsWith(repoRoot.toPath())) {
                sendJsonError(exchange, 403, "Access denied: Path is outside repository boundary");
                return;
            }

            try {
                session.save(canonicalTarget);
                String res = "{\"success\":true,\"savedPath\":" + escapeJson(canonicalTarget.getAbsolutePath()) + "}";
                sendJson(exchange, 200, res);
            } catch (Exception e) {
                sendJsonError(exchange, 500, "Save error: " + e.getMessage());
            }
        }
    }

    private class StaticFileHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (handleOptions(exchange)) return;
            String path = exchange.getRequestURI().getPath();
            if (path == null || path.equals("/") || path.isEmpty()) {
                path = "/index.html";
            }

            File canonicalWebRoot = webRoot.getCanonicalFile();
            File file = new File(canonicalWebRoot, path.startsWith("/") ? path.substring(1) : path);
            File canonicalFile = file.getCanonicalFile();

            if (!canonicalFile.toPath().startsWith(canonicalWebRoot.toPath())) {
                sendError(exchange, 403, "Forbidden");
                return;
            }

            if (!canonicalFile.exists() || canonicalFile.isDirectory()) {
                sendError(exchange, 404, "Not Found: " + path);
                return;
            }

            String mime = getMimeType(canonicalFile.getName());
            byte[] bytes = Files.readAllBytes(canonicalFile.toPath());

            addCorsHeaders(exchange);
            exchange.getResponseHeaders().set("Content-Type", mime);
            exchange.getResponseHeaders().set("Cache-Control", "no-cache, no-store, must-revalidate");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        }
    }

    // --- Helpers ---

    private boolean handleOptions(HttpExchange exchange) throws IOException {
        if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
            addCorsHeaders(exchange);
            exchange.sendResponseHeaders(204, -1);
            return true;
        }
        return false;
    }

    private void addCorsHeaders(HttpExchange exchange) {
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
    }

    private void sendJson(HttpExchange exchange, int statusCode, String json) throws IOException {
        addCorsHeaders(exchange);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(statusCode, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private void sendJsonError(HttpExchange exchange, int statusCode, String message) throws IOException {
        String json = "{\"success\":false,\"error\":" + escapeJson(message) + "}";
        sendJson(exchange, statusCode, json);
    }

    private void sendError(HttpExchange exchange, int statusCode, String message) throws IOException {
        addCorsHeaders(exchange);
        byte[] bytes = message.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(statusCode, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private String readBody(HttpExchange exchange) throws IOException {
        try (InputStream is = exchange.getRequestBody();
             ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) {
                baos.write(buf, 0, n);
            }
            return baos.toString(StandardCharsets.UTF_8);
        }
    }

    private static String extractJsonString(String json, String key) {
        if (json == null) return null;
        String pattern = "\"" + key + "\"\\s*:\\s*\"([^\"]*)\"";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(pattern).matcher(json);
        if (m.find()) {
            return m.group(1).replace("\\\\", "\\").replace("\\\"", "\"");
        }
        return null;
    }

    private static Map<String, String> extractJsonMap(String json, String key) {
        if (json == null) return Collections.emptyMap();
        String pattern = "\"" + key + "\"\\s*:\\s*\\{([^}]*)\\}";
        Matcher m = Pattern.compile(pattern).matcher(json);
        if (!m.find()) return Collections.emptyMap();
        String content = m.group(1);
        Map<String, String> result = new LinkedHashMap<>();
        Pattern entryPattern = Pattern.compile("\"([^\"]+)\"\\s*:\\s*(?:\"([^\"]*)\"|([^,\\s}]+))");
        Matcher entryMatcher = entryPattern.matcher(content);
        while (entryMatcher.find()) {
            String k = entryMatcher.group(1);
            String v = entryMatcher.group(2) != null ? entryMatcher.group(2) : entryMatcher.group(3);
            if (v != null) {
                result.put(k, v.replace("\\\\", "\\").replace("\\\"", "\""));
            }
        }
        return result;
    }

    private static String escapeJson(String s) {
        if (s == null) return "null";
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < ' ') {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append("\"");
        return sb.toString();
    }

    private static String getMimeType(String fileName) {
        if (fileName.endsWith(".html")) return "text/html; charset=utf-8";
        if (fileName.endsWith(".js")) return "application/javascript; charset=utf-8";
        if (fileName.endsWith(".css")) return "text/css; charset=utf-8";
        if (fileName.endsWith(".json")) return "application/json; charset=utf-8";
        if (fileName.endsWith(".png")) return "image/png";
        if (fileName.endsWith(".svg")) return "image/svg+xml";
        return "application/octet-stream";
    }

    public static void main(String[] args) throws Exception {
        int port = DEFAULT_PORT;
        if (args.length > 0) {
            try {
                port = Integer.parseInt(args[0]);
            } catch (NumberFormatException ignored) {}
        }

        File repoRoot = GameSession.findRepoRoot();
        File webDir = new File(repoRoot, "ui/web");

        System.out.println("Initializing GameSession from repository root: " + repoRoot.getAbsolutePath());
        GameSession session = new GameSession(repoRoot);
        boolean deterministic = Boolean.getBoolean("deterministic") || "true".equalsIgnoreCase(System.getenv("DETERMINISTIC"));
        if (args.length > 1 && ("--deterministic".equalsIgnoreCase(args[1]) || "deterministic".equalsIgnoreCase(args[1]))) {
            deterministic = true;
        }
        session.setDeterministic(deterministic);
        session.initialize();

        GameServer server = new GameServer(session, webDir);
        server.start(port);

        System.out.println("Card Table UI accessible at: http://localhost:" + port + "/");
    }
}
