// SpendLite Frontend (Vanilla JavaScript)
// Talks to our Java 17 REST API using fetch().

const CURRENCIES = {
  INR: { symbol: "₹", locale: "en-IN" },
  USD: { symbol: "$", locale: "en-US" },
  EUR: { symbol: "€", locale: "de-DE" },
};

function getOrCreateWorkspaceId() {
  const key = "spendlite_workspace_id";
  let id = localStorage.getItem(key);
  if (!id || !/^[a-zA-Z0-9_-]{6,64}$/.test(id)) {
    if (window.crypto && typeof window.crypto.randomUUID === "function") {
      id = "ws-" + window.crypto.randomUUID();
    } else {
      id = "ws-" + Date.now().toString(36) + "-" + Math.random().toString(36).slice(2, 10);
    }
    localStorage.setItem(key, id);
  }
  return id;
}

const state = {
  workspaceId: getOrCreateWorkspaceId(),
  category: "All",
  search: "",
  month: "all",
  sort: "newest",
  currency: localStorage.getItem("spendlite_currency") || "INR",
  expenses: [],
  totalCount: 0,
  currentBudget: 0,
  welcomeChecked: false,
  deleteTargetId: null,
  pendingAction: null,
};

let searchTimer = null;
let toastTimer = null;

// --- DOM Elements ---
const el = {
  monthFilter: document.getElementById("monthFilter"),
  currencySelect: document.getElementById("currencySelect"),
  loadDummyBtn: document.getElementById("loadDummyBtn"),
  exportCsvLink: document.getElementById("exportCsvLink"),
  openAddModalBtn: document.getElementById("openAddModalBtn"),
  editBudgetBtn: document.getElementById("editBudgetBtn"),
  clearAllBtn: document.getElementById("clearAllBtn"),

  statTotalSpent: document.getElementById("statTotalSpent"),
  statCount: document.getElementById("statCount"),
  statBudget: document.getElementById("statBudget"),
  statRemaining: document.getElementById("statRemaining"),
  statRemainingMeta: document.getElementById("statRemainingMeta"),
  statTopCategory: document.getElementById("statTopCategory"),
  statTopAmount: document.getElementById("statTopAmount"),

  progressCaption: document.getElementById("progressCaption"),
  progressPercent: document.getElementById("progressPercent"),
  progressTrack: document.getElementById("progressTrack"),
  progressFill: document.getElementById("progressFill"),

  searchInput: document.getElementById("searchInput"),
  sortSelect: document.getElementById("sortSelect"),
  categoryChips: document.getElementById("categoryChips"),
  expenseTableBody: document.getElementById("expenseTableBody"),
  emptyState: document.getElementById("emptyState"),
  emptyTitle: document.getElementById("emptyTitle"),
  emptySubtitle: document.getElementById("emptySubtitle"),
  breakdownList: document.getElementById("breakdownList"),
  breakdownEmpty: document.getElementById("breakdownEmpty"),

  expenseModal: document.getElementById("expenseModal"),
  modalTitle: document.getElementById("modalTitle"),
  expenseForm: document.getElementById("expenseForm"),
  expenseId: document.getElementById("expenseId"),
  titleInput: document.getElementById("titleInput"),
  amountInput: document.getElementById("amountInput"),
  dateInput: document.getElementById("dateInput"),
  categoryInput: document.getElementById("categoryInput"),
  noteInput: document.getElementById("noteInput"),
  formError: document.getElementById("formError"),
  closeExpenseModal: document.getElementById("closeExpenseModal"),
  cancelExpenseModal: document.getElementById("cancelExpenseModal"),

  budgetModal: document.getElementById("budgetModal"),
  budgetForm: document.getElementById("budgetForm"),
  budgetInput: document.getElementById("budgetInput"),
  budgetError: document.getElementById("budgetError"),
  closeBudgetModal: document.getElementById("closeBudgetModal"),
  cancelBudgetModal: document.getElementById("cancelBudgetModal"),

  deleteModal: document.getElementById("deleteModal"),
  deleteConfirmText: document.getElementById("deleteConfirmText"),
  closeDeleteModal: document.getElementById("closeDeleteModal"),
  cancelDeleteBtn: document.getElementById("cancelDeleteBtn"),
  confirmDeleteBtn: document.getElementById("confirmDeleteBtn"),

  actionModal: document.getElementById("actionModal"),
  actionModalTitle: document.getElementById("actionModalTitle"),
  actionConfirmText: document.getElementById("actionConfirmText"),
  closeActionModal: document.getElementById("closeActionModal"),
  cancelActionBtn: document.getElementById("cancelActionBtn"),
  confirmActionBtn: document.getElementById("confirmActionBtn"),

  welcomeBudgetModal: document.getElementById("welcomeBudgetModal"),
  welcomeBudgetForm: document.getElementById("welcomeBudgetForm"),
  welcomeCurrencySelect: document.getElementById("welcomeCurrencySelect"),
  welcomeBudgetInput: document.getElementById("welcomeBudgetInput"),
  welcomeBudgetError: document.getElementById("welcomeBudgetError"),
  skipWelcomeBudgetBtn: document.getElementById("skipWelcomeBudgetBtn"),

  toast: document.getElementById("toast"),
};

// --- Helpers ---
function formatMoney(value) {
  const cfg = CURRENCIES[state.currency] || CURRENCIES.INR;
  const num = Number(value || 0);
  const absFormatted = Math.abs(num).toLocaleString(cfg.locale, {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  });
  return num < 0 ? `-${cfg.symbol}${absFormatted}` : `${cfg.symbol}${absFormatted}`;
}

// Prevents XSS when putting user-entered text into HTML
function escapeHtml(text) {
  const div = document.createElement("div");
  div.textContent = text == null ? "" : String(text);
  return div.innerHTML;
}

function getTodayIso() {
  const now = new Date();
  const offsetMs = now.getTimezoneOffset() * 60000;
  return new Date(now.getTime() - offsetMs).toISOString().slice(0, 10);
}

function formatMonthLabel(ym) {
  if (!ym || ym === "all") return "All Months";
  const [year, month] = ym.split("-");
  const date = new Date(Number(year), Number(month) - 1, 1);
  return date.toLocaleString("en-US", { month: "long", year: "numeric" });
}

function formatDisplayDate(iso) {
  if (!iso) return "";
  const [year, month, day] = iso.split("-");
  const date = new Date(Number(year), Number(month) - 1, Number(day));
  return date.toLocaleString("en-US", { day: "2-digit", month: "short", year: "numeric" });
}

function showToast(message, isError = false) {
  el.toast.textContent = message;
  el.toast.classList.toggle("is-error", isError);
  el.toast.classList.remove("hidden");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => {
    el.toast.classList.add("hidden");
  }, 2600);
}

async function apiFetch(url, options = {}) {
  const headers = {
    ...(options.headers || {}),
    "X-Workspace-Id": state.workspaceId,
  };
  const res = await fetch(url, { ...options, headers });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    throw new Error(data.error || `Request failed (${res.status})`);
  }
  return data;
}

// --- Data Loading ---
async function refreshAll() {
  try {
    const query = new URLSearchParams();
    if (state.category && state.category !== "All") query.set("category", state.category);
    if (state.search) query.set("search", state.search);
    if (state.month && state.month !== "all") query.set("month", state.month);

    const summaryQuery = new URLSearchParams();
    if (state.month && state.month !== "all") summaryQuery.set("month", state.month);

    const [expenses, summary] = await Promise.all([
      apiFetch(`/api/expenses?${query.toString()}`),
      apiFetch(`/api/summary?${summaryQuery.toString()}`),
    ]);

    state.expenses = expenses;
    state.currentBudget = summary.budget;
    state.totalCount = summary.totalCount != null ? summary.totalCount : expenses.length;
    el.clearAllBtn.classList.toggle("hidden", state.totalCount === 0);

    renderMonths(summary.months);
    renderSummary(summary);
    renderExpenses();
    renderBreakdown(summary.categories);

    // Ask new visitors to set their monthly budget on first visit
    if (!state.welcomeChecked) {
      state.welcomeChecked = true;
      if (summary.budgetConfigured === false && state.totalCount === 0) {
        openWelcomeBudgetModal(summary.budget);
      }
    }
  } catch (err) {
    showToast(err.message || "Could not load data from Java server", true);
  }
}

// --- Rendering ---
function renderMonths(months) {
  const current = state.month;
  const options = ['<option value="all">All Months</option>'];
  for (const m of months || []) {
    options.push(`<option value="${escapeHtml(m)}">${escapeHtml(formatMonthLabel(m))}</option>`);
  }
  el.monthFilter.innerHTML = options.join("");
  const valid = ["all", ...(months || [])];
  state.month = valid.includes(current) ? current : "all";
  el.monthFilter.value = state.month;
}

function renderSummary(summary) {
  el.statTotalSpent.textContent = formatMoney(summary.totalSpent);
  el.statCount.textContent = `${summary.count} transaction${summary.count === 1 ? "" : "s"}`;
  el.statBudget.textContent = formatMoney(summary.budget);
  el.statRemaining.textContent = formatMoney(summary.remaining);

  const percent = summary.budget > 0 ? Math.round((summary.totalSpent / summary.budget) * 100) : 0;
  const cappedWidth = Math.min(100, Math.max(0, percent));

  el.statRemaining.classList.remove("is-good", "is-warning", "is-danger");
  el.progressFill.classList.remove("is-warning", "is-danger");

  if (summary.remaining < 0) {
    el.statRemaining.classList.add("is-danger");
    el.progressFill.classList.add("is-danger");
    el.statRemainingMeta.textContent = `Over budget by ${formatMoney(Math.abs(summary.remaining))}`;
  } else if (percent >= 80) {
    el.statRemaining.classList.add("is-warning");
    el.progressFill.classList.add("is-warning");
    el.statRemainingMeta.textContent = "Approaching your limit";
  } else {
    el.statRemaining.classList.add("is-good");
    el.statRemainingMeta.textContent = "Within budget";
  }

  el.statTopCategory.textContent = summary.topCategory || "None";
  el.statTopAmount.textContent =
    summary.topCategory && summary.topCategory !== "None"
      ? `${formatMoney(summary.topCategoryAmount)} spent`
      : "No expenses yet";

  el.progressPercent.textContent = `${percent}%`;
  el.progressCaption.textContent = `${percent}% of your monthly budget used`;
  el.progressFill.style.width = `${cappedWidth}%`;
  el.progressTrack.setAttribute("aria-valuenow", String(cappedWidth));
}

function getSortedExpenses() {
  const list = [...state.expenses];
  switch (state.sort) {
    case "oldest":
      list.sort((a, b) => a.date.localeCompare(b.date) || a.id - b.id);
      break;
    case "highest":
      list.sort((a, b) => b.amount - a.amount);
      break;
    case "lowest":
      list.sort((a, b) => a.amount - b.amount);
      break;
    default: // newest
      list.sort((a, b) => b.date.localeCompare(a.date) || b.id - a.id);
  }
  return list;
}

function renderExpenses() {
  const sorted = getSortedExpenses();
  if (sorted.length === 0) {
    el.expenseTableBody.innerHTML = "";
    if (state.totalCount === 0) {
      el.emptyTitle.textContent = "Your workspace is blank";
      el.emptySubtitle.innerHTML = 'Click <strong>Add Expense</strong> to start tracking, or try <strong>Load Dummy Data</strong> above to preview with sample entries.';
    } else {
      el.emptyTitle.textContent = "No matching expenses";
      el.emptySubtitle.textContent = "Try clearing your search or category filter.";
    }
    el.emptyState.classList.remove("hidden");
    return;
  }

  el.emptyState.classList.add("hidden");
  el.expenseTableBody.innerHTML = sorted
    .map((e) => {
      const safeTitle = escapeHtml(e.title);
      const safeNote = escapeHtml(e.note);
      const safeCat = escapeHtml(e.category);
      return `
        <tr>
          <td>
            <div class="expense-title">${safeTitle}</div>
            ${safeNote ? `<div class="expense-note">${safeNote}</div>` : ""}
          </td>
          <td><span class="badge badge-${safeCat}">${safeCat}</span></td>
          <td class="date-cell">${escapeHtml(formatDisplayDate(e.date))}</td>
          <td class="text-right amount-cell">${formatMoney(e.amount)}</td>
          <td class="text-right actions-cell">
            <button class="icon-btn" type="button" title="Edit expense" aria-label="Edit ${safeTitle}" data-action="edit" data-id="${e.id}">
              <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
                <path d="M12 20h9"></path>
                <path d="M16.5 3.5a2.121 2.121 0 0 1 3 3L7 19l-4 1 1-4L16.5 3.5z"></path>
              </svg>
            </button>
            <button class="icon-btn danger" type="button" title="Delete expense" aria-label="Delete ${safeTitle}" data-action="delete" data-id="${e.id}">
              <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
                <polyline points="3 6 5 6 21 6"></polyline>
                <path d="M19 6l-1 14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2L5 6"></path>
                <path d="M10 11v6"></path>
                <path d="M14 11v6"></path>
                <path d="M9 6V4a1 1 0 0 1 1-1h4a1 1 0 0 1 1 1v2"></path>
              </svg>
            </button>
          </td>
        </tr>
      `;
    })
    .join("");
}

function renderBreakdown(categories) {
  if (!categories || categories.length === 0) {
    el.breakdownList.innerHTML = "";
    el.breakdownEmpty.classList.remove("hidden");
    return;
  }

  el.breakdownEmpty.classList.add("hidden");
  el.breakdownList.innerHTML = categories
    .map((item) => {
      const safeCat = escapeHtml(item.category);
      const pct = Math.min(100, Math.max(0, Number(item.percent || 0)));
      return `
        <div class="breakdown-item">
          <div class="breakdown-item-top">
            <span class="breakdown-name">${safeCat}</span>
            <span class="breakdown-meta">${formatMoney(item.amount)} (${pct.toFixed(0)}%)</span>
          </div>
          <div class="breakdown-bar-track">
            <div class="breakdown-bar-fill fill-${safeCat}" style="width: ${pct}%;"></div>
          </div>
        </div>
      `;
    })
    .join("");
}

// --- Modal Controls ---
function openAddModal() {
  el.modalTitle.textContent = "Add Expense";
  el.expenseId.value = "";
  el.titleInput.value = "";
  el.amountInput.value = "";
  el.dateInput.value = getTodayIso();
  el.categoryInput.value = "Food";
  el.noteInput.value = "";
  el.formError.classList.add("hidden");
  el.expenseModal.classList.remove("hidden");
  el.titleInput.focus();
}

function openEditModal(expense) {
  el.modalTitle.textContent = "Edit Expense";
  el.expenseId.value = String(expense.id);
  el.titleInput.value = expense.title;
  el.amountInput.value = Number(expense.amount).toFixed(2);
  el.dateInput.value = expense.date;
  el.categoryInput.value = expense.category;
  el.noteInput.value = expense.note || "";
  el.formError.classList.add("hidden");
  el.expenseModal.classList.remove("hidden");
  el.titleInput.focus();
}

function closeExpenseModal() {
  el.expenseModal.classList.add("hidden");
}

function openBudgetModal() {
  el.budgetInput.value = Number(state.currentBudget || 15000).toFixed(2);
  el.budgetError.classList.add("hidden");
  el.budgetModal.classList.remove("hidden");
  el.budgetInput.focus();
}

function closeBudgetModal() {
  el.budgetModal.classList.add("hidden");
}

function openDeleteModal(expense) {
  state.deleteTargetId = expense.id;
  el.deleteConfirmText.textContent = `Delete "${expense.title}" (${formatMoney(expense.amount)})? This will remove it from your workspace.`;
  el.deleteModal.classList.remove("hidden");
}

function closeDeleteModal() {
  state.deleteTargetId = null;
  el.deleteModal.classList.add("hidden");
}

function openActionModal({ title, message, confirmLabel, isDanger, onConfirm }) {
  el.actionModalTitle.textContent = title;
  el.actionConfirmText.textContent = message;
  el.confirmActionBtn.textContent = confirmLabel;
  el.confirmActionBtn.classList.toggle("btn-danger", Boolean(isDanger));
  el.confirmActionBtn.classList.toggle("btn-primary", !isDanger);
  state.pendingAction = onConfirm;
  el.actionModal.classList.remove("hidden");
}

function closeActionModal() {
  state.pendingAction = null;
  el.actionModal.classList.add("hidden");
}

function openWelcomeBudgetModal(defaultBudget) {
  el.welcomeCurrencySelect.value = state.currency;
  el.welcomeBudgetInput.value = Number(defaultBudget || 15000).toFixed(0);
  el.welcomeBudgetError.classList.add("hidden");
  el.welcomeBudgetModal.classList.remove("hidden");
  setTimeout(() => {
    el.welcomeBudgetInput.focus();
    el.welcomeBudgetInput.select();
  }, 40);
}

function closeWelcomeBudgetModal() {
  el.welcomeBudgetModal.classList.add("hidden");
}

async function saveWelcomeBudget(amount) {
  await apiFetch("/api/budget", {
    method: "PUT",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ budget: amount }),
  });
  closeWelcomeBudgetModal();
  await refreshAll();
}

async function triggerLoadDummyData() {
  try {
    await apiFetch("/api/expenses/demo", { method: "POST" });
    state.category = "All";
    state.search = "";
    state.month = "all";
    el.searchInput.value = "";
    for (const chip of el.categoryChips.querySelectorAll(".chip")) {
      chip.classList.toggle("active", chip.dataset.category === "All");
    }
    showToast("Dummy sample data loaded");
    await refreshAll();
  } catch (err) {
    showToast(err.message, true);
  }
}

async function triggerClearAll() {
  try {
    await apiFetch("/api/expenses", { method: "DELETE" });
    state.category = "All";
    state.search = "";
    state.month = "all";
    el.searchInput.value = "";
    for (const chip of el.categoryChips.querySelectorAll(".chip")) {
      chip.classList.toggle("active", chip.dataset.category === "All");
    }
    showToast("Workspace cleared to blank");
    await refreshAll();
  } catch (err) {
    showToast(err.message, true);
  }
}

// --- Event Listeners ---
el.openAddModalBtn.addEventListener("click", openAddModal);
el.closeExpenseModal.addEventListener("click", closeExpenseModal);
el.cancelExpenseModal.addEventListener("click", closeExpenseModal);

el.editBudgetBtn.addEventListener("click", openBudgetModal);
el.closeBudgetModal.addEventListener("click", closeBudgetModal);
el.cancelBudgetModal.addEventListener("click", closeBudgetModal);

el.closeDeleteModal.addEventListener("click", closeDeleteModal);
el.cancelDeleteBtn.addEventListener("click", closeDeleteModal);

el.closeActionModal.addEventListener("click", closeActionModal);
el.cancelActionBtn.addEventListener("click", closeActionModal);

el.welcomeCurrencySelect.addEventListener("change", (e) => {
  state.currency = e.target.value;
  el.currencySelect.value = state.currency;
  localStorage.setItem("spendlite_currency", state.currency);
});

el.welcomeBudgetForm.addEventListener("submit", async (e) => {
  e.preventDefault();
  el.welcomeBudgetError.classList.add("hidden");
  const budget = Number(el.welcomeBudgetInput.value);
  if (!Number.isFinite(budget) || budget <= 0) {
    el.welcomeBudgetError.textContent = "Please enter a monthly budget greater than 0.";
    el.welcomeBudgetError.classList.remove("hidden");
    return;
  }
  try {
    await saveWelcomeBudget(budget);
    showToast("Monthly budget saved — you're all set!");
  } catch (err) {
    el.welcomeBudgetError.textContent = err.message;
    el.welcomeBudgetError.classList.remove("hidden");
  }
});

el.skipWelcomeBudgetBtn.addEventListener("click", async () => {
  try {
    await saveWelcomeBudget(Number(state.currentBudget || 15000));
    showToast("Using default monthly budget (you can edit it anytime)");
  } catch (err) {
    closeWelcomeBudgetModal();
  }
});
el.confirmActionBtn.addEventListener("click", async () => {
  const fn = state.pendingAction;
  closeActionModal();
  if (fn) await fn();
});

el.loadDummyBtn.addEventListener("click", () => {
  if (state.totalCount === 0) {
    triggerLoadDummyData();
  } else {
    openActionModal({
      title: "Load Dummy Data?",
      message: "This will replace your current expenses with 8 sample entries (only in your own workspace).",
      confirmLabel: "Load Dummy Data",
      isDanger: false,
      onConfirm: triggerLoadDummyData,
    });
  }
});

el.clearAllBtn.addEventListener("click", () => {
  openActionModal({
    title: "Clear All Expenses?",
    message: "This will delete all entries in your workspace and give you a blank page again.",
    confirmLabel: "Clear All",
    isDanger: true,
    onConfirm: triggerClearAll,
  });
});

// Keep Export CSV link scoped to this visitor's private workspace
el.exportCsvLink.href = `/api/expenses/export?workspace=${encodeURIComponent(state.workspaceId)}`;

el.monthFilter.addEventListener("change", (e) => {
  state.month = e.target.value;
  refreshAll();
});

el.currencySelect.value = state.currency;
el.currencySelect.addEventListener("change", (e) => {
  state.currency = e.target.value;
  localStorage.setItem("spendlite_currency", state.currency);
  refreshAll();
});

el.sortSelect.addEventListener("change", (e) => {
  state.sort = e.target.value;
  renderExpenses();
});

el.searchInput.addEventListener("input", (e) => {
  clearTimeout(searchTimer);
  searchTimer = setTimeout(() => {
    state.search = e.target.value.trim();
    refreshAll();
  }, 180);
});

el.categoryChips.addEventListener("click", (e) => {
  const btn = e.target.closest(".chip");
  if (!btn) return;
  state.category = btn.dataset.category;
  for (const chip of el.categoryChips.querySelectorAll(".chip")) {
    chip.classList.toggle("active", chip === btn);
  }
  refreshAll();
});

el.expenseTableBody.addEventListener("click", (e) => {
  const btn = e.target.closest("button[data-action]");
  if (!btn) return;
  const id = Number(btn.dataset.id);
  const expense = state.expenses.find((item) => item.id === id);
  if (!expense) return;
  if (btn.dataset.action === "edit") openEditModal(expense);
  if (btn.dataset.action === "delete") openDeleteModal(expense);
});

el.expenseForm.addEventListener("submit", async (e) => {
  e.preventDefault();
  el.formError.classList.add("hidden");

  const payload = {
    title: el.titleInput.value.trim(),
    amount: Number(el.amountInput.value),
    category: el.categoryInput.value,
    date: el.dateInput.value,
    note: el.noteInput.value.trim(),
  };

  if (!payload.title) {
    el.formError.textContent = "Please enter a title.";
    el.formError.classList.remove("hidden");
    return;
  }
  if (!Number.isFinite(payload.amount) || payload.amount <= 0) {
    el.formError.textContent = "Please enter an amount greater than 0.";
    el.formError.classList.remove("hidden");
    return;
  }

  const editingId = el.expenseId.value;
  const url = editingId ? `/api/expenses/${editingId}` : "/api/expenses";
  const method = editingId ? "PUT" : "POST";

  try {
    await apiFetch(url, {
      method,
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(payload),
    });
    closeExpenseModal();
    showToast(editingId ? "Expense updated" : "Expense added");
    await refreshAll();
  } catch (err) {
    el.formError.textContent = err.message;
    el.formError.classList.remove("hidden");
  }
});

el.budgetForm.addEventListener("submit", async (e) => {
  e.preventDefault();
  el.budgetError.classList.add("hidden");
  const budget = Number(el.budgetInput.value);
  if (!Number.isFinite(budget) || budget <= 0) {
    el.budgetError.textContent = "Budget must be a positive number.";
    el.budgetError.classList.remove("hidden");
    return;
  }
  try {
    await apiFetch("/api/budget", {
      method: "PUT",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ budget }),
    });
    closeBudgetModal();
    showToast("Monthly budget saved");
    await refreshAll();
  } catch (err) {
    el.budgetError.textContent = err.message;
    el.budgetError.classList.remove("hidden");
  }
});

el.confirmDeleteBtn.addEventListener("click", async () => {
  if (state.deleteTargetId == null) return;
  try {
    await apiFetch(`/api/expenses/${state.deleteTargetId}`, { method: "DELETE" });
    closeDeleteModal();
    showToast("Expense deleted");
    await refreshAll();
  } catch (err) {
    showToast(err.message, true);
  }
});

// Close modals on Escape key or clicking backdrop
[el.expenseModal, el.budgetModal, el.deleteModal, el.actionModal].forEach((backdrop) => {
  backdrop.addEventListener("click", (e) => {
    if (e.target === backdrop) backdrop.classList.add("hidden");
  });
});

document.addEventListener("keydown", (e) => {
  if (e.key === "Escape") {
    closeExpenseModal();
    closeBudgetModal();
    closeDeleteModal();
    closeActionModal();
  }
});

// Initial load
refreshAll();
