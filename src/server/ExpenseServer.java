package server;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import model.Expense;
import service.ExpenseService;
import storage.ExpenseStorage;
import util.SimpleJson;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Built-in Java HTTP server that exposes our REST API and serves the web frontend.
 *
 * Each visitor sends a unique workspace ID (via X-Workspace-Id header or ?workspace= query param),
 * so every user gets their own blank, isolated expense tracker.
 */
public class ExpenseServer {
    private final int port;
    private final ExpenseService service;
    private final Path webRoot;
    private HttpServer server;

    public ExpenseServer(int port, ExpenseService service, String webFolderPath) {
        this.port = port;
        this.service = service;
        this.webRoot = Paths.get(webFolderPath).toAbsolutePath().normalize();
    }

    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(port), 0);

        // Register REST API routes
        server.createContext("/api/expenses", this::handleExpenses);
        server.createContext("/api/summary", this::handleSummary);
        server.createContext("/api/budget", this::handleBudget);

        // Register static frontend route (HTML, CSS, JS)
        server.createContext("/", this::handleStaticFiles);

        server.setExecutor(null); // Default single-threaded executor keeps things simple
        server.start();
    }

    /** Handles /api/expenses, /api/expenses/demo, /api/expenses/export, and /api/expenses/{id}. */
    private void handleExpenses(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();
        Map<String, String> params = parseQueryParams(exchange.getRequestURI().getRawQuery());
        String workspaceId = resolveWorkspaceId(exchange, params);

        try {
            // GET /api/expenses/export -> download this user's CSV file
            if ("/api/expenses/export".equals(path)) {
                if (!"GET".equalsIgnoreCase(method)) {
                    sendJson(exchange, 405, SimpleJson.error("Method not allowed"));
                    return;
                }
                String csv = service.exportCsv(workspaceId);
                byte[] bytes = csv.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "text/csv; charset=UTF-8");
                exchange.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"expenses.csv\"");
                exchange.sendResponseHeaders(200, bytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(bytes);
                }
                return;
            }

            // POST /api/expenses/demo -> load sample dummy expenses into this user's workspace
            if ("/api/expenses/demo".equals(path)) {
                if (!"POST".equalsIgnoreCase(method)) {
                    sendJson(exchange, 405, SimpleJson.error("Method not allowed"));
                    return;
                }
                List<Expense> seeded = service.loadDemoData(workspaceId);
                sendJson(exchange, 200, SimpleJson.toJsonArray(seeded));
                return;
            }

            // Collection route: /api/expenses
            if ("/api/expenses".equals(path) || "/api/expenses/".equals(path)) {
                if ("GET".equalsIgnoreCase(method)) {
                    List<Expense> list = service.getExpenses(
                            workspaceId,
                            params.get("category"),
                            params.get("search"),
                            params.get("month")
                    );
                    sendJson(exchange, 200, SimpleJson.toJsonArray(list));
                    return;
                }
                if ("POST".equalsIgnoreCase(method)) {
                    Map<String, String> body = SimpleJson.parseObject(readRequestBody(exchange));
                    Expense created = service.addExpense(
                            workspaceId,
                            body.get("title"),
                            parseDoubleField(body.get("amount"), "Amount"),
                            body.get("category"),
                            body.get("date"),
                            body.get("note")
                    );
                    sendJson(exchange, 201, SimpleJson.toJson(created));
                    return;
                }
                if ("DELETE".equalsIgnoreCase(method)) {
                    service.clearAllExpenses(workspaceId);
                    sendJson(exchange, 200, SimpleJson.message("All expenses cleared"));
                    return;
                }
                sendJson(exchange, 405, SimpleJson.error("Method not allowed"));
                return;
            }

            // Item route: /api/expenses/{id}
            String idPart = path.substring("/api/expenses/".length());
            int id = parseId(idPart);

            if ("GET".equalsIgnoreCase(method)) {
                Expense found = service.getExpenseById(workspaceId, id);
                if (found == null) {
                    sendJson(exchange, 404, SimpleJson.error("Expense not found"));
                    return;
                }
                sendJson(exchange, 200, SimpleJson.toJson(found));
                return;
            }

            if ("PUT".equalsIgnoreCase(method)) {
                Map<String, String> body = SimpleJson.parseObject(readRequestBody(exchange));
                Expense updated = service.updateExpense(
                        workspaceId,
                        id,
                        body.get("title"),
                        parseDoubleField(body.get("amount"), "Amount"),
                        body.get("category"),
                        body.get("date"),
                        body.get("note")
                );
                if (updated == null) {
                    sendJson(exchange, 404, SimpleJson.error("Expense not found"));
                    return;
                }
                sendJson(exchange, 200, SimpleJson.toJson(updated));
                return;
            }

            if ("DELETE".equalsIgnoreCase(method)) {
                boolean deleted = service.deleteExpense(workspaceId, id);
                if (!deleted) {
                    sendJson(exchange, 404, SimpleJson.error("Expense not found"));
                    return;
                }
                sendJson(exchange, 200, SimpleJson.message("Expense deleted"));
                return;
            }

            sendJson(exchange, 405, SimpleJson.error("Method not allowed"));
        } catch (IllegalArgumentException e) {
            sendJson(exchange, 400, SimpleJson.error(e.getMessage()));
        } catch (Exception e) {
            e.printStackTrace();
            sendJson(exchange, 500, SimpleJson.error("Internal server error"));
        }
    }

    /** Handles GET /api/summary?month=YYYY-MM. */
    private void handleSummary(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, SimpleJson.error("Method not allowed"));
            return;
        }
        Map<String, String> params = parseQueryParams(exchange.getRequestURI().getRawQuery());
        String workspaceId = resolveWorkspaceId(exchange, params);
        sendJson(exchange, 200, service.buildSummaryJson(workspaceId, params.get("month")));
    }

    /** Handles GET and PUT /api/budget. */
    private void handleBudget(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        Map<String, String> params = parseQueryParams(exchange.getRequestURI().getRawQuery());
        String workspaceId = resolveWorkspaceId(exchange, params);
        try {
            if ("GET".equalsIgnoreCase(method)) {
                double budget = service.getMonthlyBudget(workspaceId);
                sendJson(exchange, 200, "{\"budget\":" + SimpleJson.formatNumber(budget) + "}");
                return;
            }
            if ("PUT".equalsIgnoreCase(method)) {
                Map<String, String> body = SimpleJson.parseObject(readRequestBody(exchange));
                double updated = service.setMonthlyBudget(workspaceId, parseDoubleField(body.get("budget"), "Budget"));
                sendJson(exchange, 200, "{\"budget\":" + SimpleJson.formatNumber(updated) + "}");
                return;
            }
            sendJson(exchange, 405, SimpleJson.error("Method not allowed"));
        } catch (IllegalArgumentException e) {
            sendJson(exchange, 400, SimpleJson.error(e.getMessage()));
        }
    }

    /** Reads workspace ID from the X-Workspace-Id header, or ?workspace= query param. */
    private String resolveWorkspaceId(HttpExchange exchange, Map<String, String> params) {
        String header = exchange.getRequestHeaders().getFirst("X-Workspace-Id");
        if (header != null && !header.trim().isEmpty()) {
            return ExpenseStorage.sanitizeWorkspaceId(header);
        }
        String queryVal = params.get("workspace");
        if (queryVal != null && !queryVal.trim().isEmpty()) {
            return ExpenseStorage.sanitizeWorkspaceId(queryVal);
        }
        return "default";
    }

    /** Serves index.html, style.css, and app.js from the web/ folder. */
    private void handleStaticFiles(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, SimpleJson.error("Method not allowed"));
            return;
        }

        String requestedPath = exchange.getRequestURI().getPath();
        if ("/".equals(requestedPath)) {
            requestedPath = "/index.html";
        }

        // Security check: prevent path traversal (e.g., ../../etc/passwd)
        Path filePath = webRoot.resolve(requestedPath.substring(1)).normalize();
        if (!filePath.startsWith(webRoot) || !Files.exists(filePath) || Files.isDirectory(filePath)) {
            byte[] notFound = "<h1>404 - Page Not Found</h1>".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/html; charset=UTF-8");
            exchange.sendResponseHeaders(404, notFound.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(notFound);
            }
            return;
        }

        byte[] content = Files.readAllBytes(filePath);
        exchange.getResponseHeaders().set("Content-Type", guessContentType(filePath.toString()));
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(200, content.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(content);
        }
    }

    private String guessContentType(String fileName) {
        String lower = fileName.toLowerCase();
        if (lower.endsWith(".html")) return "text/html; charset=UTF-8";
        if (lower.endsWith(".css"))  return "text/css; charset=UTF-8";
        if (lower.endsWith(".js"))   return "application/javascript; charset=UTF-8";
        if (lower.endsWith(".svg"))  return "image/svg+xml";
        if (lower.endsWith(".png"))  return "image/png";
        if (lower.endsWith(".ico"))  return "image/x-icon";
        if (lower.endsWith(".json")) return "application/json; charset=UTF-8";
        return "application/octet-stream";
    }

    private void sendJson(HttpExchange exchange, int statusCode, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(statusCode, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private String readRequestBody(HttpExchange exchange) throws IOException {
        try (InputStream is = exchange.getRequestBody()) {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private Map<String, String> parseQueryParams(String rawQuery) {
        Map<String, String> params = new HashMap<>();
        if (rawQuery == null || rawQuery.isEmpty()) {
            return params;
        }
        String[] pairs = rawQuery.split("&");
        for (String pair : pairs) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                String key = URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8);
                String val = URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                params.put(key, val);
            }
        }
        return params;
    }

    private int parseId(String rawId) {
        try {
            return Integer.parseInt(rawId.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid expense ID");
        }
    }

    private double parseDoubleField(String raw, String fieldName) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new IllegalArgumentException(fieldName + " is required");
        }
        try {
            return Double.parseDouble(raw.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(fieldName + " must be a valid number");
        }
    }
}
