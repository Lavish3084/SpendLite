# SpendLite — Beginner Interview Guide

This guide is written so you can **understand every single part** of your project and answer interview questions clearly and honestly — without needing to memorize advanced Java frameworks like Spring Boot.

---

## 1. Your 30-Second Project Pitch

> "I built **SpendLite**, a full-stack personal expense and budget tracker using **Core Java 17** for the backend and **HTML, CSS, and JavaScript** for the frontend.
> I intentionally used Java's built-in `HttpServer` instead of a heavy framework so I could clearly understand OOP, Collections, File I/O, REST APIs, and separation of concerns.
> Users can add, edit, delete, search, filter, and export expenses, track a monthly budget with a progress bar, and see category-wise spending charts. Everything persists locally in a human-readable CSV file."

---

## 2. How the Project Flows (Draw this on paper if asked!)

```text
Browser (HTML / CSS / JS)
   │  fetch('/api/expenses')
   ▼
ExpenseServer.java    ── receives HTTP request, sends JSON response
   │  calls service methods
   ▼
ExpenseService.java   ── validates input, filters/sorts, computes summary
   │  calls storage methods
   ▼
ExpenseStorage.java   ── reads/writes data/expenses.csv & data/budget.txt
```

Supporting classes:
- **`model/Expense.java`** — holds the data for one expense (`id`, `title`, `amount`, `category`, `date`, `note`).
- **`util/SimpleJson.java`** — converts Java objects to JSON text and parses incoming JSON requests.
- **`Main.java`** — creates the objects (`storage` → `service` → `server`) and starts the server on port `8080`.

---

## 3. Core Java Concepts Used (Exact File Locations)

| Concept | Where it is in your code | Simple 1-line explanation |
| --- | --- | --- |
| **Encapsulation (OOP)** | `src/model/Expense.java` | Fields are `private`; outside code uses public getters and setters. |
| **Constructors** | `src/model/Expense.java`, `ExpenseService.java` | Initializes an object cleanly with required values when created. |
| **Packages** | `model`, `service`, `storage`, `server`, `util` | Groups related classes into folders to keep code organized. |
| **Collections (`ArrayList`)** | `ExpenseService.java`, `ExpenseStorage.java` | Stores a dynamic list of `Expense` objects that can grow/shrink. |
| **Collections (`HashMap` / `LinkedHashMap`)** | `ExpenseService.java` (`buildSummaryJson`) | Maps each category name (key) to its total spend (value). |
| **Collections (`TreeSet`)** | `ExpenseService.java` (`buildSummaryJson`) | Keeps unique `YYYY-MM` months automatically sorted newest-first. |
| **Collections (`HashSet`)** | `ExpenseService.java` (`VALID_CATEGORIES`) | Stores allowed category names without duplicates. |
| **Sorting (`Comparator`)** | `ExpenseService.java`, `app.js` | Sorts expenses newest-first and categories highest-spend-first. |
| **File I/O (`java.nio.file.Files`)** | `src/storage/ExpenseStorage.java` | Reads/writes UTF-8 text files (`expenses.csv`, `budget.txt`). |
| **Exception Handling (`try-catch`)** | `ExpenseServer.java`, `ExpenseService.java` | Catches bad input and returns clean `400 Bad Request` JSON instead of crashing. |
| **Thread Safety (`synchronized`)** | `src/service/ExpenseService.java` | Prevents two simultaneous requests from modifying the list at the exact same time. |
| **Dependency Injection (basic)** | `src/Main.java` | Passes `ExpenseStorage` into `ExpenseService`, and `ExpenseService` into `ExpenseServer`. |

---

## 4. Top 12 Interview Questions & Easy Answers

### Q1. Why didn't you use Spring Boot?
> "Since I'm still strengthening my Core Java fundamentals, I chose Java's built-in `HttpServer` so there's no hidden 'magic'. I wanted to actually write the routing, HTTP status codes, JSON handling, and file persistence myself. As a next step, I'd love to migrate the same architecture to Spring Boot + PostgreSQL."

### Q2. What is REST API and which HTTP methods did you use?
> "REST is a way for the frontend and backend to communicate over HTTP using URLs and standard methods:
> - `GET` to read data (`/api/expenses`, `/api/summary`)
> - `POST` to create a new expense
> - `PUT` to update an expense or the budget
> - `DELETE` to remove an expense"

### Q3. Which HTTP status codes does your backend return?
> - `200 OK` — request succeeded (GET, PUT, DELETE)
> - `201 Created` — new expense was created (POST)
> - `400 Bad Request` — invalid input (e.g., negative amount, empty title)
> - `404 Not Found` — expense ID or file doesn't exist
> - `405 Method Not Allowed` — wrong HTTP method on a route
> - `500 Internal Server Error` — unexpected server error

### Q4. Why did you split the code into Model, Storage, Service, and Server?
> "That's called **Separation of Concerns** (or layered architecture). If tomorrow I switch from CSV storage to a MySQL database, I only need to change `ExpenseStorage.java` without rewriting the HTTP routes or frontend."

### Q5. How does the app remember data after restarting?
> "Whenever an expense is added, edited, or deleted, `ExpenseService` calls `storage.saveExpenses(expenses)`, which writes the whole list to `data/expenses.csv`. When the app starts again, `loadExpenses()` reads that CSV file back into memory. The monthly budget is saved the same way in `data/budget.txt`."

### Q6. What happens if someone types a comma inside an expense title, like `"Coffee, sandwich"`?
> "A normal `.split(\",\")` would break the CSV columns! So in `ExpenseStorage.java`, `escapeCsv()` wraps any field containing commas or quotes in double quotes, and `parseCsvLine()` carefully ignores commas that are inside quotes."

### Q7. How did you handle security in this beginner project?
> Three simple protections I added:
> 1. **Input validation** on the backend (title length, positive amount, valid date format).
> 2. **XSS protection** on the frontend (`escapeHtml()` in `app.js`) so user text can't inject `<script>` tags.
> 3. **Path traversal protection** in `ExpenseServer.java` (`filePath.startsWith(webRoot)`) so nobody can request `../../` files outside `web/`."

### Q8. What happens if two users/tabs send requests at the same time?
> "I marked the public methods in `ExpenseService` as `synchronized` so only one thread can read or write the in-memory list and CSV file at a time, preventing data corruption."

### Q9. How does search and filtering work?
> "When you type in the search box, click a category chip, or pick a month, `app.js` sends query parameters like `GET /api/expenses?category=Food&search=coffee&month=2026-12`. `ExpenseService.getExpenses()` loops through the list, skips non-matching items, and returns the sorted matches as JSON."

### Q10. Why do you store dates as `YYYY-MM-DD` strings?
> "ISO format (`YYYY-MM-DD`) sorts alphabetically in the exact same order as chronological order, and filtering by month is as simple as `date.startsWith(\"2026-12\")`. I also validate it with `LocalDate.parse()`."

### Q11. Any known limitation of your project? *(Interviewers LOVE honest answers!)*
> "Yes! Two clear ones:
> 1. Money is stored as `double` (rounded to 2 decimals). For a banking app, `BigDecimal` should be used to avoid binary floating-point rounding issues.
> 2. CSV file storage works great for a single user, but for multiple concurrent users I should replace it with a real SQL database like SQLite or PostgreSQL."

### Q12. How does each visitor get their own blank page without login?
> "When a browser visits SpendLite for the first time, `app.js` generates a random workspace ID and stores it in `localStorage`. Every API request sends that ID in the `X-Workspace-Id` header (or `?workspace=` for CSV downloads). On the Java backend, `ExpenseStorage.sanitizeWorkspaceId()` strips any unsafe characters, and each workspace gets its own folder (`data/workspaces/<id>/expenses.csv`). So every visitor starts with a private blank page — and can click **Load Dummy Data** to preview with sample entries without affecting anyone else."

### Q13. How would you improve this project next?
> - Replace `ExpenseStorage` with **JDBC + SQLite/PostgreSQL**
> - Add **user login/authentication**
> - Use **`BigDecimal`** for money calculations
> - Add **JUnit unit tests** for `ExpenseService`
> - Migrate backend to **Spring Boot** + **Jackson** for JSON

---

## 5. Quick Practice Checklist Before Your Interview

1. Run `.\run.bat` and open `http://localhost:8080`.
2. Add a new expense with a comma in the title (like `"Tea, samosa"`).
3. Open `data/expenses.csv` in Notepad or Excel to see it saved in real time!
4. Stop the server (`Ctrl + C`), restart it, and verify your new expense is still there.
5. Open `src/Main.java`, `src/model/Expense.java`, and `src/service/ExpenseService.java` once so the file names feel familiar.
