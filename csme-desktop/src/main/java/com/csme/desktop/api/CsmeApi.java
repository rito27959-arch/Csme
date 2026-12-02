package com.csme.desktop.api;

import com.csme.shared.api.ApiRoutes;
import com.csme.shared.api.PageResponse;
import com.csme.shared.dto.AgencyDtos.AgencyDto;
import com.csme.shared.dto.AgencyDtos.SaveAgencyRequest;
import com.csme.shared.dto.AuditDtos.AuditLogDto;
import com.csme.shared.dto.AuthDtos.ChangePasswordRequest;
import com.csme.shared.dto.AuthDtos.LoginRequest;
import com.csme.shared.dto.AuthDtos.RefreshRequest;
import com.csme.shared.dto.AuthDtos.TokenResponse;
import com.csme.shared.dto.CompanyDtos.CompanyDto;
import com.csme.shared.dto.CompanyDtos.CompanyProfileDto;
import com.csme.shared.dto.CompanyDtos.UpdateCompanyProfileRequest;
import com.csme.shared.dto.DepartmentDtos.DepartmentDto;
import com.csme.shared.dto.SetupDtos.SetupRequest;
import com.csme.shared.dto.SetupDtos.SetupStatus;
import com.csme.shared.dto.DepartmentDtos.SaveDepartmentRequest;
import com.csme.shared.dto.CompanyDtos.CreateCompanyRequest;
import com.csme.shared.dto.CompanyDtos.SetActiveRequest;
import com.csme.shared.dto.DashboardDtos.CompanySummary;
import com.csme.shared.dto.DashboardDtos.PlatformSummary;
import com.csme.shared.dto.UserDtos.CreateUserRequest;
import com.csme.shared.dto.UserDtos.ResetPasswordRequest;
import com.csme.shared.dto.UserDtos.RoleDto;
import com.csme.shared.dto.UserDtos.SaveRoleRequest;
import com.csme.shared.dto.UserDtos.UpdateUserRequest;
import com.csme.shared.dto.UserDtos.UserDto;
import com.csme.shared.dto.CatalogDtos.CategoryDto;
import com.csme.shared.dto.CatalogDtos.ProductDto;
import com.csme.shared.dto.CatalogDtos.SaveCategoryRequest;
import com.csme.shared.dto.CatalogDtos.SaveProductRequest;
import com.csme.shared.dto.PartnerDtos.CustomerDto;
import com.csme.shared.dto.PartnerDtos.SaveCustomerRequest;
import com.csme.shared.dto.PartnerDtos.SaveSupplierRequest;
import com.csme.shared.dto.PartnerDtos.SupplierDto;
import com.csme.shared.dto.StockDtos.InventoryRequest;
import com.csme.shared.dto.StockDtos.InventoryResult;
import com.csme.shared.dto.StockDtos.MovementDto;
import com.csme.shared.dto.StockDtos.SaveWarehouseRequest;
import com.csme.shared.dto.StockDtos.StockLevelDto;
import com.csme.shared.dto.StockDtos.StockOperationRequest;
import com.csme.shared.dto.StockDtos.StockOverview;
import com.csme.shared.dto.StockDtos.TransferRequest;
import com.csme.shared.dto.StockDtos.WarehouseDto;
import com.csme.shared.dto.CashDtos;
import com.csme.shared.dto.FinanceDtos;
import com.csme.shared.dto.HrDtos;
import com.csme.shared.dto.OperationsDtos;
import com.csme.shared.dto.TradeDtos;
import com.fasterxml.jackson.core.type.TypeReference;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/** Façade typée de l'API, utilisée par les ViewModels. */
public final class CsmeApi {

    private final ApiClient client;

    public CsmeApi(ApiClient client) {
        this.client = client;
    }

    public ApiClient client() {
        return client;
    }

    // Premier lancement --------------------------------------------------------------
    public SetupStatus setupStatus() {
        return client.getAnonymous(ApiRoutes.SETUP_STATUS, new TypeReference<>() { });
    }

    public TokenResponse setup(SetupRequest request) {
        return client.postAnonymous(ApiRoutes.SETUP, request, new TypeReference<>() { });
    }

    // Authentification ---------------------------------------------------------------
    public TokenResponse login(String email, String password) {
        return client.postAnonymous(ApiRoutes.AUTH_LOGIN, new LoginRequest(email, password), new TypeReference<>() { });
    }

    public void logout(String refreshToken) {
        client.postAnonymous(ApiRoutes.AUTH_LOGOUT, new RefreshRequest(refreshToken), null);
    }

    public void changePassword(String current, String next) {
        client.postNoContent(ApiRoutes.AUTH_CHANGE_PASSWORD, new ChangePasswordRequest(current, next));
    }

    // Tableaux de bord ---------------------------------------------------------------
    public CompanySummary companySummary() {
        return client.get(ApiRoutes.DASHBOARD_SUMMARY, new TypeReference<>() { });
    }

    public PlatformSummary platformSummary() {
        return client.get(ApiRoutes.PLATFORM_SUMMARY, new TypeReference<>() { });
    }

    // Plateforme ---------------------------------------------------------------------
    public List<CompanyDto> companies() {
        return client.get(ApiRoutes.PLATFORM_COMPANIES, new TypeReference<>() { });
    }

    public CompanyDto createCompany(CreateCompanyRequest request) {
        return client.post(ApiRoutes.PLATFORM_COMPANIES, request, new TypeReference<>() { });
    }

    public CompanyDto setCompanyActive(UUID id, boolean active) {
        return client.patch(ApiRoutes.PLATFORM_COMPANIES + "/" + id + "/active", new SetActiveRequest(active), new TypeReference<>() { });
    }

    public PageResponse<AuditLogDto> platformAudit(int page, int size) {
        return client.get(ApiRoutes.PLATFORM + "/audit?page=" + page + "&size=" + size, new TypeReference<>() { });
    }

    // Agences ------------------------------------------------------------------------
    public List<AgencyDto> agencies() {
        return client.get(ApiRoutes.AGENCIES, new TypeReference<>() { });
    }

    public AgencyDto createAgency(SaveAgencyRequest request) {
        return client.post(ApiRoutes.AGENCIES, request, new TypeReference<>() { });
    }

    public AgencyDto updateAgency(UUID id, SaveAgencyRequest request) {
        return client.put(ApiRoutes.AGENCIES + "/" + id, request, new TypeReference<>() { });
    }

    public AgencyDto setAgencyActive(UUID id, boolean active) {
        return client.patch(ApiRoutes.AGENCIES + "/" + id + "/active", new SetActiveRequest(active), new TypeReference<>() { });
    }

    // Départements -------------------------------------------------------------------
    public List<DepartmentDto> departments() {
        return client.get(ApiRoutes.DEPARTMENTS, new TypeReference<>() { });
    }

    public DepartmentDto createDepartment(SaveDepartmentRequest request) {
        return client.post(ApiRoutes.DEPARTMENTS, request, new TypeReference<>() { });
    }

    public DepartmentDto updateDepartment(UUID id, SaveDepartmentRequest request) {
        return client.put(ApiRoutes.DEPARTMENTS + "/" + id, request, new TypeReference<>() { });
    }

    public DepartmentDto setDepartmentActive(UUID id, boolean active) {
        return client.patch(ApiRoutes.DEPARTMENTS + "/" + id + "/active", new SetActiveRequest(active), new TypeReference<>() { });
    }

    // Paramètres de l'entreprise --------------------------------------------------------
    public CompanyProfileDto companyProfile() {
        return client.get(ApiRoutes.COMPANY_PROFILE, new TypeReference<>() { });
    }

    public CompanyProfileDto updateCompanyProfile(UpdateCompanyProfileRequest request) {
        return client.put(ApiRoutes.COMPANY_PROFILE, request, new TypeReference<>() { });
    }

    // Utilisateurs & rôles -----------------------------------------------------------
    public PageResponse<UserDto> users(String query, int page, int size) {
        String q = query == null || query.isBlank() ? "" : "&q=" + URLEncoder.encode(query.strip(), StandardCharsets.UTF_8);
        return client.get(ApiRoutes.USERS + "?page=" + page + "&size=" + size + q, new TypeReference<>() { });
    }

    public UserDto createUser(CreateUserRequest request) {
        return client.post(ApiRoutes.USERS, request, new TypeReference<>() { });
    }

    public UserDto updateUser(UUID id, UpdateUserRequest request) {
        return client.put(ApiRoutes.USERS + "/" + id, request, new TypeReference<>() { });
    }

    public UserDto setUserActive(UUID id, boolean active) {
        return client.patch(ApiRoutes.USERS + "/" + id + "/active", new SetActiveRequest(active), new TypeReference<>() { });
    }

    public UserDto unlockUser(UUID id) {
        return client.post(ApiRoutes.USERS + "/" + id + "/unlock", null, new TypeReference<>() { });
    }

    public void resetPassword(UUID id, String newPassword) {
        client.postNoContent(ApiRoutes.USERS + "/" + id + "/reset-password", new ResetPasswordRequest(newPassword));
    }

    public List<RoleDto> roles() {
        return client.get(ApiRoutes.ROLES, new TypeReference<>() { });
    }

    public RoleDto createRole(SaveRoleRequest request) {
        return client.post(ApiRoutes.ROLES, request, new TypeReference<>() { });
    }

    public RoleDto updateRole(UUID id, SaveRoleRequest request) {
        return client.put(ApiRoutes.ROLES + "/" + id, request, new TypeReference<>() { });
    }

    public void deleteRole(UUID id) {
        client.delete(ApiRoutes.ROLES + "/" + id);
    }

    public PageResponse<AuditLogDto> loginHistory(UUID userId, int page, int size) {
        return client.get(ApiRoutes.USERS + "/" + userId + "/logins?page=" + page + "&size=" + size, new TypeReference<>() { });
    }

    // Audit --------------------------------------------------------------------------
    public PageResponse<AuditLogDto> audit(String action, int page, int size) {
        String a = action == null || action.isBlank() ? "" : "&action=" + URLEncoder.encode(action, StandardCharsets.UTF_8);
        return client.get(ApiRoutes.AUDIT + "?page=" + page + "&size=" + size + a, new TypeReference<>() { });
    }

    // Clients et fournisseurs ---------------------------------------------------------
    public List<CustomerDto> customers() {
        return client.get(ApiRoutes.CUSTOMERS, new TypeReference<>() { });
    }

    public CustomerDto createCustomer(SaveCustomerRequest request) {
        return client.post(ApiRoutes.CUSTOMERS, request, new TypeReference<>() { });
    }

    public CustomerDto updateCustomer(UUID id, SaveCustomerRequest request) {
        return client.put(ApiRoutes.CUSTOMERS + "/" + id, request, new TypeReference<>() { });
    }

    public CustomerDto setCustomerActive(UUID id, boolean active) {
        return client.patch(ApiRoutes.CUSTOMERS + "/" + id + "/active", new SetActiveRequest(active), new TypeReference<>() { });
    }

    public List<SupplierDto> suppliers() {
        return client.get(ApiRoutes.SUPPLIERS, new TypeReference<>() { });
    }

    public SupplierDto createSupplier(SaveSupplierRequest request) {
        return client.post(ApiRoutes.SUPPLIERS, request, new TypeReference<>() { });
    }

    public SupplierDto updateSupplier(UUID id, SaveSupplierRequest request) {
        return client.put(ApiRoutes.SUPPLIERS + "/" + id, request, new TypeReference<>() { });
    }

    public SupplierDto setSupplierActive(UUID id, boolean active) {
        return client.patch(ApiRoutes.SUPPLIERS + "/" + id + "/active", new SetActiveRequest(active), new TypeReference<>() { });
    }

    // Catalogue ------------------------------------------------------------------------
    public List<CategoryDto> categories() {
        return client.get(ApiRoutes.CATEGORIES, new TypeReference<>() { });
    }

    public CategoryDto createCategory(String name) {
        return client.post(ApiRoutes.CATEGORIES, new SaveCategoryRequest(name), new TypeReference<>() { });
    }

    public CategoryDto renameCategory(UUID id, String name) {
        return client.put(ApiRoutes.CATEGORIES + "/" + id, new SaveCategoryRequest(name), new TypeReference<>() { });
    }

    public void deleteCategory(UUID id) {
        client.delete(ApiRoutes.CATEGORIES + "/" + id);
    }

    public List<ProductDto> products() {
        return client.get(ApiRoutes.PRODUCTS, new TypeReference<>() { });
    }

    public ProductDto createProduct(SaveProductRequest request) {
        return client.post(ApiRoutes.PRODUCTS, request, new TypeReference<>() { });
    }

    public ProductDto updateProduct(UUID id, SaveProductRequest request) {
        return client.put(ApiRoutes.PRODUCTS + "/" + id, request, new TypeReference<>() { });
    }

    public ProductDto setProductActive(UUID id, boolean active) {
        return client.patch(ApiRoutes.PRODUCTS + "/" + id + "/active", new SetActiveRequest(active), new TypeReference<>() { });
    }

    // Stocks ---------------------------------------------------------------------------
    public List<WarehouseDto> warehouses() {
        return client.get(ApiRoutes.WAREHOUSES, new TypeReference<>() { });
    }

    public WarehouseDto createWarehouse(SaveWarehouseRequest request) {
        return client.post(ApiRoutes.WAREHOUSES, request, new TypeReference<>() { });
    }

    public WarehouseDto updateWarehouse(UUID id, SaveWarehouseRequest request) {
        return client.put(ApiRoutes.WAREHOUSES + "/" + id, request, new TypeReference<>() { });
    }

    public WarehouseDto setWarehouseActive(UUID id, boolean active) {
        return client.patch(ApiRoutes.WAREHOUSES + "/" + id + "/active", new SetActiveRequest(active), new TypeReference<>() { });
    }

    public List<StockLevelDto> stockLevels(UUID warehouseId) {
        return client.get(ApiRoutes.STOCK_LEVELS + (warehouseId == null ? "" : "?warehouseId=" + warehouseId),
                new TypeReference<>() { });
    }

    public StockOverview stockOverview() {
        return client.get(ApiRoutes.STOCK_OVERVIEW, new TypeReference<>() { });
    }

    public PageResponse<MovementDto> stockMovements(UUID productId, UUID warehouseId, String kind, int page, int size) {
        StringBuilder q = new StringBuilder("?page=" + page + "&size=" + size);
        if (productId != null) {
            q.append("&productId=").append(productId);
        }
        if (warehouseId != null) {
            q.append("&warehouseId=").append(warehouseId);
        }
        if (kind != null) {
            q.append("&kind=").append(kind);
        }
        return client.get(ApiRoutes.STOCK_MOVEMENTS + q, new TypeReference<>() { });
    }

    public MovementDto stockOperation(StockOperationRequest request) {
        return client.post(ApiRoutes.STOCK_OPERATIONS, request, new TypeReference<>() { });
    }

    public List<MovementDto> stockTransfer(TransferRequest request) {
        return client.post(ApiRoutes.STOCK_TRANSFERS, request, new TypeReference<>() { });
    }

    public InventoryResult stockInventory(InventoryRequest request) {
        return client.post(ApiRoutes.STOCK_INVENTORIES, request, new TypeReference<>() { });
    }

    // Documents commerciaux (ventes : ApiRoutes.SALES_DOCUMENTS ; achats : ApiRoutes.PURCHASE_DOCUMENTS) ------------
    public List<TradeDtos.DocumentSummary> documents(String base, String kind) {
        return client.get(base + (kind == null ? "" : "?kind=" + kind), new TypeReference<>() { });
    }

    public List<TradeDtos.DocumentSummary> documentsOf(String base, String partnerParam, UUID partnerId) {
        return client.get(base + "?" + partnerParam + "=" + partnerId, new TypeReference<>() { });
    }

    public TradeDtos.DocumentDto document(String base, UUID id) {
        return client.get(base + "/" + id, new TypeReference<>() { });
    }

    public TradeDtos.TradeOverview tradeOverview(String route) {
        return client.get(route, new TypeReference<>() { });
    }

    public TradeDtos.DocumentDto createDocument(String base, TradeDtos.SaveDocumentRequest request) {
        return client.post(base, request, new TypeReference<>() { });
    }

    public TradeDtos.DocumentDto updateDocument(String base, UUID id, TradeDtos.SaveDocumentRequest request) {
        return client.put(base + "/" + id, request, new TypeReference<>() { });
    }

    public TradeDtos.DocumentDto validateDocument(String base, UUID id) {
        return client.post(base + "/" + id + "/validate", null, new TypeReference<>() { });
    }

    public TradeDtos.DocumentDto convertDocument(String base, UUID id, String targetKind) {
        return client.post(base + "/" + id + "/convert", new TradeDtos.ConvertRequest(targetKind), new TypeReference<>() { });
    }

    public TradeDtos.DocumentDto cancelDocument(String base, UUID id, String reason) {
        return client.post(base + "/" + id + "/cancel", new TradeDtos.CancelRequest(reason), new TypeReference<>() { });
    }

    public TradeDtos.DocumentDto payDocument(String base, UUID id, TradeDtos.PaymentRequest request) {
        return client.post(base + "/" + id + "/payments", request, new TypeReference<>() { });
    }

    public TradeDtos.DocumentDto returnDocument(String base, UUID id, TradeDtos.ReturnRequest request) {
        return client.post(base + "/" + id + "/returns", request, new TypeReference<>() { });
    }

    public TradeDtos.DocumentDto receiveOrder(UUID id, TradeDtos.ReceiveRequest request) {
        return client.post(ApiRoutes.PURCHASE_DOCUMENTS + "/" + id + "/receipts", request, new TypeReference<>() { });
    }

    public TradeDtos.DocumentDto checkout(TradeDtos.SaveDocumentRequest document, TradeDtos.PaymentRequest payment) {
        java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("document", document);
        body.put("payment", payment);
        return client.post(ApiRoutes.SALES_CHECKOUT, body, new TypeReference<>() { });
    }

    public List<TradeDtos.SalespersonDto> salespeople() {
        return client.get(ApiRoutes.SALESPEOPLE, new TypeReference<>() { });
    }

    public List<TradeDtos.SalesTargetDto> salesTargets(java.time.LocalDate month) {
        return client.get(ApiRoutes.SALES_TARGETS + "?month=" + month, new TypeReference<>() { });
    }

    public List<TradeDtos.SalesTargetDto> saveSalesTarget(TradeDtos.SaveSalesTargetRequest request) {
        return client.post(ApiRoutes.SALES_TARGETS, request, new TypeReference<>() { });
    }

    public List<TradeDtos.PaymentMethodDto> paymentMethods() {
        return client.get(ApiRoutes.PAYMENT_METHODS, new TypeReference<>() { });
    }

    public TradeDtos.PaymentMethodDto createPaymentMethod(String name, String kind) {
        return client.post(ApiRoutes.PAYMENT_METHODS, new TradeDtos.SavePaymentMethodRequest(name, kind), new TypeReference<>() { });
    }

    public TradeDtos.PaymentMethodDto setPaymentMethodActive(UUID id, boolean active) {
        return client.patch(ApiRoutes.PAYMENT_METHODS + "/" + id + "/active", new SetActiveRequest(active), new TypeReference<>() { });
    }

    // Caisse et banque -------------------------------------------------------------------
    public List<CashDtos.CashRegisterDto> cashRegisters() {
        return client.get(ApiRoutes.CASH_REGISTERS, new TypeReference<>() { });
    }

    public CashDtos.CashRegisterDto createCashRegister(CashDtos.SaveCashRegisterRequest request) {
        return client.post(ApiRoutes.CASH_REGISTERS, request, new TypeReference<>() { });
    }

    public CashDtos.CashSessionDto openCash(UUID registerId, java.math.BigDecimal openingFloat) {
        return client.post(ApiRoutes.CASH_REGISTERS + "/" + registerId + "/open", new CashDtos.OpenSessionRequest(openingFloat),
                new TypeReference<>() { });
    }

    public CashDtos.CashOperationDto cashOperation(UUID registerId, CashDtos.CashOperationRequest request) {
        return client.post(ApiRoutes.CASH_REGISTERS + "/" + registerId + "/operations", request, new TypeReference<>() { });
    }

    public List<CashDtos.CashSessionDto> cashSessions(UUID registerId) {
        return client.get(ApiRoutes.CASH_SESSIONS + (registerId == null ? "" : "?registerId=" + registerId), new TypeReference<>() { });
    }

    public CashDtos.CashSessionDto cashSession(UUID id) {
        return client.get(ApiRoutes.CASH_SESSIONS + "/" + id, new TypeReference<>() { });
    }

    public List<CashDtos.CashOperationDto> cashOperations(UUID sessionId) {
        return client.get(ApiRoutes.CASH_SESSIONS + "/" + sessionId + "/operations", new TypeReference<>() { });
    }

    public CashDtos.CashSessionDto closeCash(UUID sessionId, CashDtos.CloseSessionRequest request) {
        return client.post(ApiRoutes.CASH_SESSIONS + "/" + sessionId + "/close", request, new TypeReference<>() { });
    }

    public List<CashDtos.BankAccountDto> bankAccounts() {
        return client.get(ApiRoutes.BANK_ACCOUNTS, new TypeReference<>() { });
    }

    public CashDtos.BankAccountDto createBankAccount(CashDtos.SaveBankAccountRequest request) {
        return client.post(ApiRoutes.BANK_ACCOUNTS, request, new TypeReference<>() { });
    }

    public List<CashDtos.BankTransactionDto> bankTransactions(UUID accountId) {
        return client.get(ApiRoutes.BANK_ACCOUNTS + "/" + accountId + "/transactions", new TypeReference<>() { });
    }

    public CashDtos.BankTransactionDto addBankTransaction(UUID accountId, CashDtos.BankTransactionRequest request) {
        return client.post(ApiRoutes.BANK_ACCOUNTS + "/" + accountId + "/transactions", request, new TypeReference<>() { });
    }

    public CashDtos.BankAccountDto reconcile(UUID accountId, List<UUID> ids) {
        return client.post(ApiRoutes.BANK_ACCOUNTS + "/" + accountId + "/reconcile", new CashDtos.ReconcileRequest(ids),
                new TypeReference<>() { });
    }

    // Comptabilité et finances ---------------------------------------------------------------
    public List<FinanceDtos.AccountDto> accounts() {
        return client.get(ApiRoutes.ACCOUNTS, new TypeReference<>() { });
    }

    public FinanceDtos.AccountDto createAccount(FinanceDtos.SaveAccountRequest request) {
        return client.post(ApiRoutes.ACCOUNTS, request, new TypeReference<>() { });
    }

    public PageResponse<FinanceDtos.EntryDto> entries(String journal, String query, int page, int size) {
        StringBuilder q = new StringBuilder("?page=" + page + "&size=" + size);
        if (journal != null) {
            q.append("&journal=").append(journal);
        }
        if (query != null && !query.isBlank()) {
            q.append("&q=").append(URLEncoder.encode(query.strip(), StandardCharsets.UTF_8));
        }
        return client.get(ApiRoutes.ENTRIES + q, new TypeReference<>() { });
    }

    public FinanceDtos.EntryDto manualEntry(FinanceDtos.ManualEntryRequest request) {
        return client.post(ApiRoutes.ENTRIES, request, new TypeReference<>() { });
    }

    public List<FinanceDtos.LedgerLine> ledger(String account, java.time.LocalDate from, java.time.LocalDate to) {
        return client.get(ApiRoutes.LEDGER + "?account=" + account + (from == null ? "" : "&from=" + from)
                + (to == null ? "" : "&to=" + to), new TypeReference<>() { });
    }

    public List<FinanceDtos.TrialBalanceLine> trialBalance(java.time.LocalDate from, java.time.LocalDate to) {
        return client.get(ApiRoutes.TRIAL_BALANCE + "?" + (from == null ? "" : "from=" + from + "&") + (to == null ? "" : "to=" + to),
                new TypeReference<>() { });
    }

    public FinanceDtos.Statements statements(java.time.LocalDate from, java.time.LocalDate to) {
        return client.get(ApiRoutes.STATEMENTS + "?from=" + from + "&to=" + to, new TypeReference<>() { });
    }

    public List<FinanceDtos.PeriodDto> periods(int year) {
        return client.get(ApiRoutes.PERIODS + "?year=" + year, new TypeReference<>() { });
    }

    public List<FinanceDtos.PeriodDto> closePeriod(java.time.LocalDate period) {
        return client.post(ApiRoutes.PERIODS + "/close", java.util.Map.of("period", period), new TypeReference<>() { });
    }

    public FinanceDtos.FinanceOverview financeOverview() {
        return client.get(ApiRoutes.FINANCE_OVERVIEW, new TypeReference<>() { });
    }

    public List<FinanceDtos.ExpenseDto> expenses() {
        return client.get(ApiRoutes.EXPENSES, new TypeReference<>() { });
    }

    public FinanceDtos.ExpenseDto recordExpense(FinanceDtos.ExpenseRequest request) {
        return client.post(ApiRoutes.EXPENSES, request, new TypeReference<>() { });
    }

    public List<FinanceDtos.ExpenseCategory> expenseCategories() {
        return client.get(ApiRoutes.EXPENSE_CATEGORIES, new TypeReference<>() { });
    }

    public List<FinanceDtos.BudgetDto> budgets(int year) {
        return client.get(ApiRoutes.BUDGETS + "?year=" + year, new TypeReference<>() { });
    }

    public List<FinanceDtos.BudgetDto> saveBudget(FinanceDtos.SaveBudgetRequest request) {
        return client.post(ApiRoutes.BUDGETS, request, new TypeReference<>() { });
    }

    public List<FinanceDtos.AgingLine> aging(String side) {
        return client.get(ApiRoutes.AGING + "?side=" + side, new TypeReference<>() { });
    }

    // Ressources humaines ------------------------------------------------------------------
    public HrDtos.HrOverview hrOverview() {
        return client.get(ApiRoutes.HR_OVERVIEW, new TypeReference<>() { });
    }

    public List<HrDtos.EmployeeDto> employees() {
        return client.get(ApiRoutes.EMPLOYEES, new TypeReference<>() { });
    }

    public HrDtos.EmployeeDto createEmployee(HrDtos.SaveEmployeeRequest request) {
        return client.post(ApiRoutes.EMPLOYEES, request, new TypeReference<>() { });
    }

    public HrDtos.EmployeeDto updateEmployee(UUID id, HrDtos.SaveEmployeeRequest request) {
        return client.put(ApiRoutes.EMPLOYEES + "/" + id, request, new TypeReference<>() { });
    }

    public HrDtos.EmployeeDto setEmployeeStatus(UUID id, String status, java.time.LocalDate exitDate) {
        return client.patch(ApiRoutes.EMPLOYEES + "/" + id + "/status", new HrDtos.EmployeeStatusRequest(status, exitDate),
                new TypeReference<>() { });
    }

    public List<HrDtos.LeaveDto> leaves() {
        return client.get(ApiRoutes.LEAVES, new TypeReference<>() { });
    }

    public HrDtos.LeaveDto requestLeave(HrDtos.LeaveRequest request) {
        return client.post(ApiRoutes.LEAVES, request, new TypeReference<>() { });
    }

    public HrDtos.LeaveDto decideLeave(UUID id, boolean approved, String note) {
        return client.post(ApiRoutes.LEAVES + "/" + id + "/decision", new HrDtos.LeaveDecision(approved, note), new TypeReference<>() { });
    }

    public HrDtos.PayrollSettingsDto payrollSettings() {
        return client.get(ApiRoutes.PAYROLL_SETTINGS, new TypeReference<>() { });
    }

    public HrDtos.PayrollSettingsDto savePayrollSettings(HrDtos.PayrollSettingsDto request) {
        return client.put(ApiRoutes.PAYROLL_SETTINGS, request, new TypeReference<>() { });
    }

    public List<HrDtos.PayrollRunDto> payrollRuns() {
        return client.get(ApiRoutes.PAYROLL, new TypeReference<>() { });
    }

    public HrDtos.PayrollRunDto payrollRun(UUID id) {
        return client.get(ApiRoutes.PAYROLL + "/" + id, new TypeReference<>() { });
    }

    public HrDtos.PayrollRunDto generatePayroll(java.time.LocalDate period) {
        return client.post(ApiRoutes.PAYROLL, java.util.Map.of("period", period), new TypeReference<>() { });
    }

    public HrDtos.PayrollRunDto adjustPayslip(UUID runId, UUID payslipId, HrDtos.PayslipAdjustment request) {
        return client.put(ApiRoutes.PAYROLL + "/" + runId + "/payslips/" + payslipId, request, new TypeReference<>() { });
    }

    public HrDtos.PayrollRunDto validatePayroll(UUID runId) {
        return client.post(ApiRoutes.PAYROLL + "/" + runId + "/validate", null, new TypeReference<>() { });
    }

    // Patrimoine, CRM, marketing, tâches, rapports ----------------------------------------------
    public List<OperationsDtos.AssetDto> assets() {
        return client.get(ApiRoutes.ASSETS, new TypeReference<>() { });
    }

    public OperationsDtos.AssetDto saveAsset(UUID id, OperationsDtos.SaveAssetRequest request) {
        return id == null ? client.post(ApiRoutes.ASSETS, request, new TypeReference<>() { })
                : client.put(ApiRoutes.ASSETS + "/" + id, request, new TypeReference<>() { });
    }

    public OperationsDtos.AssetDto setAssetStatus(UUID id, String status) {
        return client.patch(ApiRoutes.ASSETS + "/" + id + "/status", new OperationsDtos.AssetStatusRequest(status, null),
                new TypeReference<>() { });
    }

    public List<OperationsDtos.AssetEventDto> assetEvents(UUID id) {
        return client.get(ApiRoutes.ASSETS + "/" + id + "/events", new TypeReference<>() { });
    }

    public List<OperationsDtos.AssetEventDto> addAssetEvent(UUID id, OperationsDtos.AssetEventRequest request) {
        return client.post(ApiRoutes.ASSETS + "/" + id + "/events", request, new TypeReference<>() { });
    }

    public List<OperationsDtos.OpportunityDto> opportunities() {
        return client.get(ApiRoutes.OPPORTUNITIES, new TypeReference<>() { });
    }

    public OperationsDtos.OpportunityDto saveOpportunity(UUID id, OperationsDtos.SaveOpportunityRequest request) {
        return id == null ? client.post(ApiRoutes.OPPORTUNITIES, request, new TypeReference<>() { })
                : client.put(ApiRoutes.OPPORTUNITIES + "/" + id, request, new TypeReference<>() { });
    }

    public OperationsDtos.OpportunityDto moveOpportunity(UUID id, String stage, String lostReason) {
        return client.patch(ApiRoutes.OPPORTUNITIES + "/" + id + "/stage", new OperationsDtos.StageRequest(stage, lostReason),
                new TypeReference<>() { });
    }

    public List<OperationsDtos.CampaignDto> campaigns() {
        return client.get(ApiRoutes.CAMPAIGNS, new TypeReference<>() { });
    }

    public OperationsDtos.CampaignDto saveCampaign(UUID id, OperationsDtos.SaveCampaignRequest request) {
        return id == null ? client.post(ApiRoutes.CAMPAIGNS, request, new TypeReference<>() { })
                : client.put(ApiRoutes.CAMPAIGNS + "/" + id, request, new TypeReference<>() { });
    }

    public List<OperationsDtos.TaskDto> tasks() {
        return client.get(ApiRoutes.TASKS, new TypeReference<>() { });
    }

    public OperationsDtos.TaskDto saveTask(UUID id, OperationsDtos.SaveTaskRequest request) {
        return id == null ? client.post(ApiRoutes.TASKS, request, new TypeReference<>() { })
                : client.put(ApiRoutes.TASKS + "/" + id, request, new TypeReference<>() { });
    }

    public OperationsDtos.TaskDto moveTask(UUID id, String status) {
        return client.patch(ApiRoutes.TASKS + "/" + id + "/status", new OperationsDtos.TaskStatusRequest(status), new TypeReference<>() { });
    }

    public void deleteTask(UUID id) {
        client.delete(ApiRoutes.TASKS + "/" + id);
    }

    public OperationsDtos.SalesReport salesReport(java.time.LocalDate from, java.time.LocalDate to) {
        return client.get(ApiRoutes.REPORTS_SALES + "?from=" + from + "&to=" + to, new TypeReference<>() { });
    }

    public OperationsDtos.BusinessSummary businessSummary() {
        return client.get(ApiRoutes.BUSINESS_SUMMARY, new TypeReference<>() { });
    }

    public com.csme.shared.dto.StockDtos.StockPolicy stockPolicy() {
        return client.get(ApiRoutes.STOCK_POLICY, new TypeReference<>() { });
    }

    public com.csme.shared.dto.StockDtos.StockPolicy setStockPolicy(boolean allow) {
        return client.put(ApiRoutes.STOCK_POLICY, new com.csme.shared.dto.StockDtos.StockPolicy(allow), new TypeReference<>() { });
    }
}
