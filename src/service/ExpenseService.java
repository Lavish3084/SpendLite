package service;

import model.Expense;
import storage.ExpenseStorage;
import util.SimpleJson;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * ExpenseService holds the core business logic of the application.
 *
 * Each visitor has their own isolated workspace stored in a HashMap
 * (key = sanitized workspaceId, value = that user's expenses & budget).
 * Methods are synchronized so concurrent requests stay thread-safe.
 */
public class ExpenseService {
    public static final Set<String> VALID_CATEGORIES = new HashSet<>(Arrays.asList(
            "Food", "Transport", "Shopping", "Bills", "Entertainment", "Education", "Health", "Other"
    ));

    private final ExpenseStorage storage;
    private final Map<String, WorkspaceState> workspaces = new HashMap<>();

    public ExpenseService(ExpenseStorage storage) {
        this.storage = storage;
    }

    /** Holds in-memory data for one user's private workspace. */
    private static class WorkspaceState {
        final String id;
        List<Expense> expenses;
        double monthlyBudget;
        int nextId;

        WorkspaceState(String id, List<Expense> expenses, double monthlyBudget) {
            this.id = id;
            this.expenses = expenses;
            this.monthlyBudget = monthlyBudget;
            this.nextId = calculateNextId(expenses);
        }

        private static int calculateNextId(List<Expense> list) {
            int max = 0;
            for (Expense e : list) {
                if (e.getId() > max) {
                    max = e.getId();
                }
            }
            return max + 1;
        }
    }

    /** Loads a workspace from disk the first time it is accessed, or returns the cached copy. */
    private WorkspaceState getOrLoadWorkspace(String rawWorkspaceId) {
        String id = ExpenseStorage.sanitizeWorkspaceId(rawWorkspaceId);
        WorkspaceState ws = workspaces.get(id);
        if (ws == null) {
            List<Expense> loaded = new ArrayList<>(storage.loadExpenses(id));
            double budget = storage.loadBudget(id);
            ws = new WorkspaceState(id, loaded, budget);
            workspaces.put(id, ws);
        }
        return ws;
    }

    /** Returns expenses filtered by optional category, search text, and month (YYYY-MM). */
    public synchronized List<Expense> getExpenses(String workspaceId, String category, String search, String month) {
        WorkspaceState ws = getOrLoadWorkspace(workspaceId);
        List<Expense> filtered = new ArrayList<>();
        String normalizedCategory = category == null ? "" : category.trim();
        String normalizedSearch = search == null ? "" : search.trim().toLowerCase();
        String normalizedMonth = month == null ? "" : month.trim();

        for (Expense e : ws.expenses) {
            if (!normalizedCategory.isEmpty() && !"All".equalsIgnoreCase(normalizedCategory)) {
                if (!e.getCategory().equalsIgnoreCase(normalizedCategory)) {
                    continue;
                }
            }
            if (!normalizedMonth.isEmpty() && !"all".equalsIgnoreCase(normalizedMonth)) {
                if (!e.getDate().startsWith(normalizedMonth)) {
                    continue;
                }
            }
            if (!normalizedSearch.isEmpty()) {
                boolean titleMatches = e.getTitle().toLowerCase().contains(normalizedSearch);
                boolean noteMatches = e.getNote().toLowerCase().contains(normalizedSearch);
                boolean catMatches = e.getCategory().toLowerCase().contains(normalizedSearch);
                if (!titleMatches && !noteMatches && !catMatches) {
                    continue;
                }
            }
            filtered.add(e);
        }

        // Sort newest date first; if same date, highest ID first
        filtered.sort(Comparator
                .comparing(Expense::getDate).reversed()
                .thenComparing(Comparator.comparingInt(Expense::getId).reversed()));
        return filtered;
    }

    /** Finds a single expense by ID inside the given workspace, or returns null if not found. */
    public synchronized Expense getExpenseById(String workspaceId, int id) {
        WorkspaceState ws = getOrLoadWorkspace(workspaceId);
        for (Expense e : ws.expenses) {
            if (e.getId() == id) {
                return e;
            }
        }
        return null;
    }

    /** Validates and adds a new expense to the user's workspace, then persists it to CSV. */
    public synchronized Expense addExpense(String workspaceId, String title, double amount, String category, String date, String note) {
        validate(title, amount, category, date);
        WorkspaceState ws = getOrLoadWorkspace(workspaceId);
        Expense expense = new Expense(
                ws.nextId++,
                title.trim(),
                roundTwoDecimals(amount),
                normalizeCategory(category),
                date.trim(),
                note == null ? "" : note.trim()
        );
        ws.expenses.add(expense);
        storage.saveExpenses(ws.id, ws.expenses);
        return expense;
    }

    /** Validates and updates an existing expense by ID. Returns null if ID does not exist. */
    public synchronized Expense updateExpense(String workspaceId, int id, String title, double amount, String category, String date, String note) {
        WorkspaceState ws = getOrLoadWorkspace(workspaceId);
        Expense existing = findInList(ws.expenses, id);
        if (existing == null) {
            return null;
        }
        validate(title, amount, category, date);
        existing.setTitle(title.trim());
        existing.setAmount(roundTwoDecimals(amount));
        existing.setCategory(normalizeCategory(category));
        existing.setDate(date.trim());
        existing.setNote(note == null ? "" : note.trim());
        storage.saveExpenses(ws.id, ws.expenses);
        return existing;
    }

    /** Deletes an expense by ID from the user's workspace. Returns true if deleted. */
    public synchronized boolean deleteExpense(String workspaceId, int id) {
        WorkspaceState ws = getOrLoadWorkspace(workspaceId);
        for (int i = 0; i < ws.expenses.size(); i++) {
            if (ws.expenses.get(i).getId() == id) {
                ws.expenses.remove(i);
                storage.saveExpenses(ws.id, ws.expenses);
                return true;
            }
        }
        return false;
    }

    /** Loads the 8 realistic dummy expenses into the user's workspace (only affects their page). */
    public synchronized List<Expense> loadDemoData(String workspaceId) {
        WorkspaceState ws = getOrLoadWorkspace(workspaceId);
        ws.expenses = new ArrayList<>(storage.createSampleExpenses());
        ws.nextId = WorkspaceState.calculateNextId(ws.expenses);
        ws.monthlyBudget = ExpenseStorage.DEFAULT_BUDGET;
        storage.saveExpenses(ws.id, ws.expenses);
        storage.saveBudget(ws.id, ws.monthlyBudget);
        return getExpenses(ws.id, null, null, null);
    }

    /** Clears all expenses in the user's workspace back to a blank page. */
    public synchronized void clearAllExpenses(String workspaceId) {
        WorkspaceState ws = getOrLoadWorkspace(workspaceId);
        ws.expenses.clear();
        ws.nextId = 1;
        storage.saveExpenses(ws.id, ws.expenses);
    }

    public synchronized double getMonthlyBudget(String workspaceId) {
        return getOrLoadWorkspace(workspaceId).monthlyBudget;
    }

    public synchronized double setMonthlyBudget(String workspaceId, double budget) {
        if (Double.isNaN(budget) || Double.isInfinite(budget) || budget <= 0) {
            throw new IllegalArgumentException("Budget must be a positive number");
        }
        if (budget > 100_000_000) {
            throw new IllegalArgumentException("Budget value is too large");
        }
        WorkspaceState ws = getOrLoadWorkspace(workspaceId);
        ws.monthlyBudget = roundTwoDecimals(budget);
        storage.saveBudget(ws.id, ws.monthlyBudget);
        return ws.monthlyBudget;
    }

    public synchronized String exportCsv(String workspaceId) {
        return storage.getCsvContent(getExpenses(workspaceId, null, null, null));
    }

    /**
     * Builds summary stats JSON for the dashboard (optionally filtered by YYYY-MM month).
     * Includes total spent, remaining budget, count, top category, category breakdown, and available months.
     */
    public synchronized String buildSummaryJson(String workspaceId, String month) {
        WorkspaceState ws = getOrLoadWorkspace(workspaceId);
        List<Expense> scoped = getExpenses(ws.id, null, null, month);
        double totalSpent = 0.0;
        Map<String, Double> categoryTotals = new LinkedHashMap<>();

        for (Expense e : scoped) {
            totalSpent += e.getAmount();
            double current = categoryTotals.getOrDefault(e.getCategory(), 0.0);
            categoryTotals.put(e.getCategory(), roundTwoDecimals(current + e.getAmount()));
        }
        totalSpent = roundTwoDecimals(totalSpent);

        // Sort categories from highest spend to lowest spend
        List<Map.Entry<String, Double>> sortedCats = new ArrayList<>(categoryTotals.entrySet());
        sortedCats.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));

        String topCategory = sortedCats.isEmpty() ? "None" : sortedCats.get(0).getKey();
        double topCategoryAmount = sortedCats.isEmpty() ? 0.0 : sortedCats.get(0).getValue();
        double remaining = roundTwoDecimals(ws.monthlyBudget - totalSpent);

        // Collect all distinct YYYY-MM values for the month filter dropdown (newest first)
        TreeSet<String> months = new TreeSet<>(Comparator.reverseOrder());
        for (Expense e : ws.expenses) {
            if (e.getDate().length() >= 7) {
                months.add(e.getDate().substring(0, 7));
            }
        }

        StringBuilder catJson = new StringBuilder("[");
        for (int i = 0; i < sortedCats.size(); i++) {
            if (i > 0) {
                catJson.append(",");
            }
            Map.Entry<String, Double> entry = sortedCats.get(i);
            double percent = totalSpent > 0 ? roundTwoDecimals((entry.getValue() / totalSpent) * 100.0) : 0.0;
            catJson.append("{")
                    .append("\"category\":\"").append(SimpleJson.escape(entry.getKey())).append("\",")
                    .append("\"amount\":").append(SimpleJson.formatNumber(entry.getValue())).append(",")
                    .append("\"percent\":").append(SimpleJson.formatNumber(percent))
                    .append("}");
        }
        catJson.append("]");

        StringBuilder monthsJson = new StringBuilder("[");
        int idx = 0;
        for (String m : months) {
            if (idx++ > 0) {
                monthsJson.append(",");
            }
            monthsJson.append("\"").append(SimpleJson.escape(m)).append("\"");
        }
        monthsJson.append("]");

        boolean budgetConfigured = storage.hasSavedBudget(ws.id);

        return "{"
                + "\"totalSpent\":" + SimpleJson.formatNumber(totalSpent) + ","
                + "\"budget\":" + SimpleJson.formatNumber(ws.monthlyBudget) + ","
                + "\"budgetConfigured\":" + budgetConfigured + ","
                + "\"remaining\":" + SimpleJson.formatNumber(remaining) + ","
                + "\"count\":" + scoped.size() + ","
                + "\"totalCount\":" + ws.expenses.size() + ","
                + "\"topCategory\":\"" + SimpleJson.escape(topCategory) + "\","
                + "\"topCategoryAmount\":" + SimpleJson.formatNumber(topCategoryAmount) + ","
                + "\"categories\":" + catJson + ","
                + "\"months\":" + monthsJson
                + "}";
    }

    private Expense findInList(List<Expense> list, int id) {
        for (Expense e : list) {
            if (e.getId() == id) {
                return e;
            }
        }
        return null;
    }

    private void validate(String title, double amount, String category, String date) {
        if (title == null || title.trim().isEmpty()) {
            throw new IllegalArgumentException("Title is required");
        }
        if (title.trim().length() > 80) {
            throw new IllegalArgumentException("Title must be 80 characters or fewer");
        }
        if (Double.isNaN(amount) || Double.isInfinite(amount) || amount <= 0) {
            throw new IllegalArgumentException("Amount must be greater than 0");
        }
        if (amount > 10_000_000) {
            throw new IllegalArgumentException("Amount is too large");
        }
        if (category == null || category.trim().isEmpty()) {
            throw new IllegalArgumentException("Category is required");
        }
        if (date == null || date.trim().isEmpty()) {
            throw new IllegalArgumentException("Date is required");
        }
        try {
            LocalDate.parse(date.trim());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Date must be in YYYY-MM-DD format");
        }
    }

    private String normalizeCategory(String category) {
        String trimmed = category.trim();
        for (String valid : VALID_CATEGORIES) {
            if (valid.equalsIgnoreCase(trimmed)) {
                return valid;
            }
        }
        return "Other";
    }

    private double roundTwoDecimals(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
