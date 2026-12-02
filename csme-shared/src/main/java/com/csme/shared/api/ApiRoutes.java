package com.csme.shared.api;

/** Routes de l'API REST, partagées pour éviter toute divergence entre client et serveur. */
public final class ApiRoutes {

    public static final String BASE = "/api/v1";

    public static final String AUTH = BASE + "/auth";
    public static final String AUTH_LOGIN = AUTH + "/login";
    public static final String AUTH_REFRESH = AUTH + "/refresh";
    public static final String AUTH_LOGOUT = AUTH + "/logout";
    public static final String AUTH_ME = AUTH + "/me";
    public static final String AUTH_CHANGE_PASSWORD = AUTH + "/change-password";

    /** Premier lancement d'une installation locale : création de l'entreprise et du premier compte. */
    public static final String SETUP = BASE + "/setup";
    public static final String SETUP_STATUS = SETUP + "/status";

    public static final String DASHBOARD_SUMMARY = BASE + "/dashboard/summary";

    public static final String PLATFORM = BASE + "/platform";
    public static final String PLATFORM_SUMMARY = PLATFORM + "/summary";
    public static final String PLATFORM_COMPANIES = PLATFORM + "/companies";

    public static final String AGENCIES = BASE + "/agencies";
    public static final String DEPARTMENTS = BASE + "/departments";
    public static final String COMPANY_PROFILE = BASE + "/company";
    public static final String USERS = BASE + "/users";
    public static final String ROLES = BASE + "/roles";
    public static final String AUDIT = BASE + "/audit";

    public static final String CUSTOMERS = BASE + "/customers";
    public static final String SUPPLIERS = BASE + "/suppliers";
    public static final String CATEGORIES = BASE + "/categories";
    public static final String PRODUCTS = BASE + "/products";
    public static final String WAREHOUSES = BASE + "/warehouses";
    public static final String STOCK = BASE + "/stock";
    public static final String STOCK_LEVELS = STOCK + "/levels";
    public static final String STOCK_MOVEMENTS = STOCK + "/movements";
    public static final String STOCK_OPERATIONS = STOCK + "/operations";
    public static final String STOCK_TRANSFERS = STOCK + "/transfers";
    public static final String STOCK_INVENTORIES = STOCK + "/inventories";
    public static final String STOCK_OVERVIEW = STOCK + "/overview";

    public static final String SALES = BASE + "/sales";
    public static final String SALES_DOCUMENTS = SALES + "/documents";
    public static final String SALES_OVERVIEW = SALES + "/overview";
    public static final String SALES_CHECKOUT = SALES + "/checkout";
    public static final String SALES_TARGETS = SALES + "/targets";
    public static final String SALESPEOPLE = SALES + "/salespeople";
    public static final String PURCHASES = BASE + "/purchases";
    public static final String PURCHASE_DOCUMENTS = PURCHASES + "/documents";
    public static final String PURCHASES_OVERVIEW = PURCHASES + "/overview";

    public static final String PAYMENT_METHODS = BASE + "/payment-methods";
    public static final String CASH_REGISTERS = BASE + "/cash/registers";
    public static final String CASH_SESSIONS = BASE + "/cash/sessions";
    public static final String BANK_ACCOUNTS = BASE + "/bank/accounts";

    public static final String ACCOUNTING = BASE + "/accounting";
    public static final String ACCOUNTS = ACCOUNTING + "/accounts";
    public static final String ENTRIES = ACCOUNTING + "/entries";
    public static final String LEDGER = ACCOUNTING + "/ledger";
    public static final String TRIAL_BALANCE = ACCOUNTING + "/trial-balance";
    public static final String STATEMENTS = ACCOUNTING + "/statements";
    public static final String PERIODS = ACCOUNTING + "/periods";
    public static final String FINANCE = BASE + "/finance";
    public static final String FINANCE_OVERVIEW = FINANCE + "/overview";
    public static final String EXPENSES = FINANCE + "/expenses";
    public static final String EXPENSE_CATEGORIES = FINANCE + "/expense-categories";
    public static final String BUDGETS = FINANCE + "/budgets";
    public static final String AGING = FINANCE + "/aging";

    public static final String HR = BASE + "/hr";
    public static final String EMPLOYEES = HR + "/employees";
    public static final String LEAVES = HR + "/leaves";
    public static final String PAYROLL = HR + "/payroll";
    public static final String PAYROLL_SETTINGS = HR + "/payroll-settings";
    public static final String HR_OVERVIEW = HR + "/overview";
    public static final String ASSETS = BASE + "/assets";
    public static final String OPPORTUNITIES = BASE + "/crm/opportunities";
    public static final String CAMPAIGNS = BASE + "/marketing/campaigns";
    public static final String TASKS = BASE + "/tasks";
    public static final String REPORTS_SALES = BASE + "/reports/sales";
    public static final String BUSINESS_SUMMARY = BASE + "/dashboard/business";

    public static final String STOCK_POLICY = STOCK + "/policy";

    public static final String HEALTH = "/actuator/health";

    private ApiRoutes() {
    }
}
