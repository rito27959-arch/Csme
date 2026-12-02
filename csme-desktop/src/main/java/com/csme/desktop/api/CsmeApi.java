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
}
