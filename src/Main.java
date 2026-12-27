import server.ExpenseServer;
import service.ExpenseService;
import storage.ExpenseStorage;

import java.io.IOException;

/**
 * Entry point for SpendLite — Personal Expense & Budget Tracker.
 *
 * Startup flow:
 * 1. Create ExpenseStorage (reads/writes data/expenses.csv and data/budget.txt)
 * 2. Create ExpenseService (holds business logic & validation)
 * 3. Start ExpenseServer on http://localhost:8080 (REST API + HTML/CSS/JS frontend)
 */
public class Main {
    private static final int PORT = 8080;

    public static void main(String[] args) {
        int port = PORT;
        if (args.length > 0) {
            try {
                port = Integer.parseInt(args[0]);
            } catch (NumberFormatException ignored) {
                System.out.println("Invalid port argument, using default port " + PORT);
            }
        }

        try {
            ExpenseStorage storage = new ExpenseStorage("data");
            ExpenseService service = new ExpenseService(storage);
            ExpenseServer server = new ExpenseServer(port, service, "web");
            server.start();

            System.out.println("=========================================");
            System.out.println("  SpendLite Expense Tracker is running!");
            System.out.println("  Open in browser: http://localhost:" + port);
            System.out.println("  Press Ctrl + C to stop the server.");
            System.out.println("=========================================");
        } catch (IOException e) {
            System.err.println("Failed to start server on port " + port + ": " + e.getMessage());
            System.exit(1);
        }
    }
}
