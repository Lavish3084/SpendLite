package storage;

import model.Expense;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Handles saving and loading expenses and budget per workspace using CSV & TXT files.
 *
 * Each visitor gets their own isolated folder:
 *   data/workspaces/<workspaceId>/expenses.csv
 *   data/workspaces/<workspaceId>/budget.txt
 *
 * Interview note: Using CSV keeps the app easy to run anywhere and human-readable,
 * and sanitizing workspaceId prevents path-traversal attacks.
 */
public class ExpenseStorage {
    private static final String CSV_HEADER = "id,title,amount,category,date,note";
    public static final double DEFAULT_BUDGET = 15000.00;

    private final Path workspacesDir;

    public ExpenseStorage(String dataFolderPath) {
        this.workspacesDir = Paths.get(dataFolderPath).resolve("workspaces").toAbsolutePath().normalize();
        ensureDirectoryExists(workspacesDir);
    }

    /** Keeps only letters, digits, '-' and '_' (max 64 chars) so IDs are safe folder names. */
    public static String sanitizeWorkspaceId(String rawId) {
        if (rawId == null) {
            return "default";
        }
        String cleaned = rawId.trim().replaceAll("[^a-zA-Z0-9_-]", "");
        if (cleaned.isEmpty()) {
            return "default";
        }
        return cleaned.length() > 64 ? cleaned.substring(0, 64) : cleaned;
    }

    private Path getWorkspaceDir(String workspaceId) {
        String safeId = sanitizeWorkspaceId(workspaceId);
        Path dir = workspacesDir.resolve(safeId).normalize();
        if (!dir.startsWith(workspacesDir)) {
            throw new IllegalArgumentException("Invalid workspace ID");
        }
        ensureDirectoryExists(dir);
        return dir;
    }

    private Path getExpensesFile(String workspaceId) {
        return getWorkspaceDir(workspaceId).resolve("expenses.csv");
    }

    private Path getBudgetFile(String workspaceId) {
        return getWorkspaceDir(workspaceId).resolve("budget.txt");
    }

    private void ensureDirectoryExists(Path dir) {
        try {
            if (!Files.exists(dir)) {
                Files.createDirectories(dir);
            }
        } catch (IOException e) {
            throw new RuntimeException("Could not create data directory: " + dir, e);
        }
    }

    /**
     * Loads expenses for a workspace.
     * New workspaces always start BLANK so every visitor gets a fresh page.
     */
    public List<Expense> loadExpenses(String workspaceId) {
        Path expensesFile = getExpensesFile(workspaceId);
        if (!Files.exists(expensesFile)) {
            return new ArrayList<>();
        }

        List<Expense> result = new ArrayList<>();
        try {
            List<String> lines = Files.readAllLines(expensesFile, StandardCharsets.UTF_8);
            // Start at index 1 to skip the header line
            for (int i = 1; i < lines.size(); i++) {
                String line = lines.get(i).trim();
                if (line.isEmpty()) {
                    continue;
                }
                List<String> cols = parseCsvLine(line);
                if (cols.size() < 5) {
                    continue;
                }
                int id = Integer.parseInt(cols.get(0));
                String title = cols.get(1);
                double amount = Double.parseDouble(cols.get(2));
                String category = cols.get(3);
                String date = cols.get(4);
                String note = cols.size() >= 6 ? cols.get(5) : "";
                result.add(new Expense(id, title, amount, category, date, note));
            }
        } catch (IOException | NumberFormatException e) {
            System.err.println("Warning: Failed to read expenses file for " + workspaceId + ": " + e.getMessage());
        }
        return result;
    }

    /** Writes all expenses for a workspace back to its CSV file. */
    public void saveExpenses(String workspaceId, List<Expense> expenses) {
        Path expensesFile = getExpensesFile(workspaceId);
        StringBuilder sb = new StringBuilder();
        sb.append(CSV_HEADER).append(System.lineSeparator());
        for (Expense e : expenses) {
            sb.append(e.getId()).append(",")
                    .append(escapeCsv(e.getTitle())).append(",")
                    .append(String.format(java.util.Locale.US, "%.2f", e.getAmount())).append(",")
                    .append(escapeCsv(e.getCategory())).append(",")
                    .append(escapeCsv(e.getDate())).append(",")
                    .append(escapeCsv(e.getNote()))
                    .append(System.lineSeparator());
        }
        try {
            Files.writeString(expensesFile, sb.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException("Could not save expenses file", e);
        }
    }

    /** Returns raw CSV text for download/export. */
    public String getCsvContent(List<Expense> expenses) {
        StringBuilder sb = new StringBuilder();
        sb.append(CSV_HEADER).append("\n");
        for (Expense e : expenses) {
            sb.append(e.getId()).append(",")
                    .append(escapeCsv(e.getTitle())).append(",")
                    .append(String.format(java.util.Locale.US, "%.2f", e.getAmount())).append(",")
                    .append(escapeCsv(e.getCategory())).append(",")
                    .append(escapeCsv(e.getDate())).append(",")
                    .append(escapeCsv(e.getNote()))
                    .append("\n");
        }
        return sb.toString();
    }

    /** Returns true if this workspace has already saved/chosen a monthly budget. */
    public boolean hasSavedBudget(String workspaceId) {
        return Files.exists(getBudgetFile(workspaceId));
    }

    /** Loads the monthly budget for a workspace (defaults to 15000.00). */
    public double loadBudget(String workspaceId) {
        Path budgetFile = getBudgetFile(workspaceId);
        if (!Files.exists(budgetFile)) {
            return DEFAULT_BUDGET;
        }
        try {
            String text = Files.readString(budgetFile, StandardCharsets.UTF_8).trim();
            double value = Double.parseDouble(text);
            return value > 0 ? value : DEFAULT_BUDGET;
        } catch (IOException | NumberFormatException e) {
            return DEFAULT_BUDGET;
        }
    }

    /** Saves the monthly budget for a workspace. */
    public void saveBudget(String workspaceId, double budget) {
        Path budgetFile = getBudgetFile(workspaceId);
        try {
            Files.writeString(budgetFile,
                    String.format(java.util.Locale.US, "%.2f", budget),
                    StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException("Could not save budget file", e);
        }
    }

    /** Generates 8 realistic dummy expenses anchored to the current month (used by "Load Dummy Data"). */
    public List<Expense> createSampleExpenses() {
        LocalDate today = LocalDate.now();
        String monthPrefix = today.toString().substring(0, 7); // YYYY-MM
        int maxDay = Math.max(1, today.getDayOfMonth());

        List<Expense> samples = new ArrayList<>();
        samples.add(new Expense(1, "Monthly Wi-Fi Bill", 799.00, "Bills",
                dateInMonth(monthPrefix, 1, maxDay), "Fiber broadband plan"));
        samples.add(new Expense(2, "Grocery Run", 1450.00, "Food",
                dateInMonth(monthPrefix, 3, maxDay), "Vegetables, milk, rice & snacks"));
        samples.add(new Expense(3, "Metro Card Recharge", 500.00, "Transport",
                dateInMonth(monthPrefix, 5, maxDay), "Daily college commute"));
        samples.add(new Expense(4, "Java DSA Course Book", 649.00, "Education",
                dateInMonth(monthPrefix, 7, maxDay), "Interview prep paperback"));
        samples.add(new Expense(5, "Lunch with Friends", 480.00, "Food",
                dateInMonth(monthPrefix, 9, maxDay), "Canteen and cold coffee"));
        samples.add(new Expense(6, "Movie Tickets", 380.00, "Entertainment",
                dateInMonth(monthPrefix, 12, maxDay), "Weekend evening show"));
        samples.add(new Expense(7, "Gym Membership", 1200.00, "Health",
                dateInMonth(monthPrefix, 14, maxDay), "Monthly student pass"));
        samples.add(new Expense(8, "USB-C Cable & Mouse Pad", 890.00, "Shopping",
                dateInMonth(monthPrefix, 16, maxDay), "Desk setup upgrade"));
        return samples;
    }

    private String dateInMonth(String monthPrefix, int preferredDay, int maxDay) {
        int day = Math.min(preferredDay, maxDay);
        return String.format("%s-%02d", monthPrefix, day);
    }

    /** Escapes quotes and commas for valid CSV output. */
    private String escapeCsv(String value) {
        if (value == null) {
            return "";
        }
        String clean = value.replace("\r", " ").replace("\n", " ");
        if (clean.contains(",") || clean.contains("\"")) {
            return "\"" + clean.replace("\"", "\"\"") + "\"";
        }
        return clean;
    }

    /** Parses a single CSV line, properly handling quoted values containing commas. */
    private List<String> parseCsvLine(String line) {
        List<String> fields = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;

        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    // Double quotes ("") inside a quoted field represent a literal quote
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        current.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    current.append(c);
                }
            } else {
                if (c == '"') {
                    inQuotes = true;
                } else if (c == ',') {
                    fields.add(current.toString());
                    current.setLength(0);
                } else {
                    current.append(c);
                }
            }
        }
        fields.add(current.toString());
        return fields;
    }
}
