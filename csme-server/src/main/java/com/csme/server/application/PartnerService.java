package com.csme.server.application;

import com.csme.server.domain.error.ConflictException;
import com.csme.server.domain.error.NotFoundException;
import com.csme.server.domain.rules.Checks;
import com.csme.server.tenancy.TenantContext;
import com.csme.shared.dto.PartnerDtos.CustomerDto;
import com.csme.shared.dto.PartnerDtos.SaveCustomerRequest;
import com.csme.shared.dto.PartnerDtos.SaveSupplierRequest;
import com.csme.shared.dto.PartnerDtos.SupplierDto;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Clients et fournisseurs de l'entreprise connectée. */
@Service
@Transactional
public class PartnerService {

    static final Pattern CODE = Pattern.compile("^[A-Z0-9][A-Z0-9_-]{0,31}$");

    private static final String CUSTOMER_SELECT = """
            select c.*,
                   coalesce((select sum(d.total - d.paid - d.credited) from trade_documents d where d.customer_id = c.id
                             and d.kind = 'INVOICE' and d.status in ('VALIDATED', 'PARTIAL')), 0) as balance,
                   coalesce((select sum(d.total - d.credited) from trade_documents d where d.customer_id = c.id
                             and d.kind = 'INVOICE' and d.status in ('VALIDATED', 'PARTIAL', 'PAID')), 0) as revenue
            from customers c where c.company_id = :company""";

    private static final String SUPPLIER_SELECT = """
            select s.*,
                   coalesce((select sum(d.total - d.paid - d.credited) from trade_documents d where d.supplier_id = s.id
                             and d.kind = 'INVOICE' and d.status in ('VALIDATED', 'PARTIAL')), 0) as balance,
                   coalesce((select sum(d.total - d.credited) from trade_documents d where d.supplier_id = s.id
                             and d.kind = 'INVOICE' and d.status in ('VALIDATED', 'PARTIAL', 'PAID')), 0) as purchases
            from suppliers s where s.company_id = :company""";

    private static final RowMapper<CustomerDto> CUSTOMER = (rs, i) -> new CustomerDto(
            Rows.uuid(rs, "id"), rs.getString("code"), rs.getString("name"), rs.getString("kind"), rs.getString("phone"),
            rs.getString("email"), rs.getString("address"), rs.getString("city"), rs.getString("tax_id"),
            Rows.nullableMoney(rs, "credit_limit"), rs.getString("notes"), rs.getBoolean("active"),
            Rows.money(rs, "balance"), Rows.money(rs, "revenue"), Rows.instant(rs, "created_at"));

    private static final RowMapper<SupplierDto> SUPPLIER = (rs, i) -> new SupplierDto(
            Rows.uuid(rs, "id"), rs.getString("code"), rs.getString("name"), rs.getString("contact"), rs.getString("phone"),
            rs.getString("email"), rs.getString("address"), rs.getString("city"), rs.getString("tax_id"),
            rs.getString("notes"), rs.getBoolean("active"), Rows.money(rs, "balance"), Rows.money(rs, "purchases"),
            Rows.instant(rs, "created_at"));

    private final NamedParameterJdbcTemplate jdbc;
    private final Sequences sequences;
    private final AuditService audit;

    public PartnerService(NamedParameterJdbcTemplate jdbc, Sequences sequences, AuditService audit) {
        this.jdbc = jdbc;
        this.sequences = sequences;
        this.audit = audit;
    }

    // ------------------------------------------------------------------------- clients

    @Transactional(readOnly = true)
    public List<CustomerDto> customers() {
        return jdbc.query(CUSTOMER_SELECT + " order by lower(c.name)", company(), CUSTOMER);
    }

    @Transactional(readOnly = true)
    public CustomerDto customer(UUID id) {
        return jdbc.query(CUSTOMER_SELECT + " and c.id = :id", with(company(), "id", id), CUSTOMER).stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Client"));
    }

    public CustomerDto createCustomer(SaveCustomerRequest r) {
        validate(r);
        String code = code(r.code(), "CLI", "customers", null);
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into customers (id, company_id, code, name, kind, phone, email, address, city, tax_id, credit_limit, notes)
                values (:id, :company, :code, :name, :kind, :phone, :email, :address, :city, :taxId, :creditLimit, :notes)""",
                customerParams(id, code, r));
        CustomerDto created = customer(id);
        audit.success("CUSTOMER_CREATED", "Customer", id, null, Map.of("code", code, "name", created.name()));
        return created;
    }

    public CustomerDto updateCustomer(UUID id, SaveCustomerRequest r) {
        CustomerDto before = customer(id);
        validate(r);
        String code = code(r.code(), "CLI", "customers", id);
        jdbc.update("""
                update customers set code = :code, name = :name, kind = :kind, phone = :phone, email = :email,
                       address = :address, city = :city, tax_id = :taxId, credit_limit = :creditLimit, notes = :notes,
                       updated_at = now(), version = version + 1
                where id = :id and company_id = :company""", customerParams(id, code, r));
        CustomerDto after = customer(id);
        audit.success("CUSTOMER_UPDATED", "Customer", id, Map.of("name", before.name(), "code", before.code()),
                Map.of("name", after.name(), "code", after.code()));
        return after;
    }

    public CustomerDto setCustomerActive(UUID id, boolean active) {
        customer(id);
        jdbc.update("update customers set active = :active, updated_at = now() where id = :id and company_id = :company",
                with(with(company(), "id", id), "active", active));
        audit.success(active ? "CUSTOMER_ACTIVATED" : "CUSTOMER_DEACTIVATED", "Customer", id, null, Map.of("active", active));
        return customer(id);
    }

    private void validate(SaveCustomerRequest r) {
        Checks.start()
                .required("name", r == null ? null : r.name(), "Le nom")
                .maxLength("name", r == null ? null : r.name(), 200, "Le nom")
                .matches("code", r == null ? null : upper(r.code()), CODE,
                        "Code : jusqu'à 32 caractères, lettres majuscules, chiffres, « - » ou « _ ».")
                .email("email", r == null ? null : r.email())
                .maxLength("phone", r == null ? null : r.phone(), 40, "Le téléphone")
                .maxLength("address", r == null ? null : r.address(), 255, "L'adresse")
                .maxLength("city", r == null ? null : r.city(), 120, "La ville")
                .maxLength("taxId", r == null ? null : r.taxId(), 64, "Le numéro fiscal")
                .maxLength("notes", r == null ? null : r.notes(), 1000, "Les notes")
                .rule(r == null || r.kind() == null || r.kind().equals("INDIVIDUAL") || r.kind().equals("COMPANY"),
                        "kind", "Type de client inconnu.")
                .rule(r == null || r.creditLimit() == null || r.creditLimit().signum() >= 0, "creditLimit",
                        "Le plafond de crédit ne peut pas être négatif.")
                .throwIfInvalid();
    }

    private Map<String, Object> customerParams(UUID id, String code, SaveCustomerRequest r) {
        Map<String, Object> p = company();
        p.put("id", id);
        p.put("code", code);
        p.put("name", r.name().strip());
        p.put("kind", r.kind() == null ? "COMPANY" : r.kind());
        p.put("phone", Checks.clean(r.phone()));
        p.put("email", Checks.normalizeEmail(Checks.clean(r.email())));
        p.put("address", Checks.clean(r.address()));
        p.put("city", Checks.clean(r.city()));
        p.put("taxId", Checks.clean(r.taxId()));
        p.put("creditLimit", r.creditLimit());
        p.put("notes", Checks.clean(r.notes()));
        return p;
    }

    // ------------------------------------------------------------------------- fournisseurs

    @Transactional(readOnly = true)
    public List<SupplierDto> suppliers() {
        return jdbc.query(SUPPLIER_SELECT + " order by lower(s.name)", company(), SUPPLIER);
    }

    @Transactional(readOnly = true)
    public SupplierDto supplier(UUID id) {
        return jdbc.query(SUPPLIER_SELECT + " and s.id = :id", with(company(), "id", id), SUPPLIER).stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Fournisseur"));
    }

    public SupplierDto createSupplier(SaveSupplierRequest r) {
        validate(r);
        String code = code(r.code(), "FRN", "suppliers", null);
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into suppliers (id, company_id, code, name, contact, phone, email, address, city, tax_id, notes)
                values (:id, :company, :code, :name, :contact, :phone, :email, :address, :city, :taxId, :notes)""",
                supplierParams(id, code, r));
        SupplierDto created = supplier(id);
        audit.success("SUPPLIER_CREATED", "Supplier", id, null, Map.of("code", code, "name", created.name()));
        return created;
    }

    public SupplierDto updateSupplier(UUID id, SaveSupplierRequest r) {
        SupplierDto before = supplier(id);
        validate(r);
        String code = code(r.code(), "FRN", "suppliers", id);
        jdbc.update("""
                update suppliers set code = :code, name = :name, contact = :contact, phone = :phone, email = :email,
                       address = :address, city = :city, tax_id = :taxId, notes = :notes, updated_at = now(),
                       version = version + 1
                where id = :id and company_id = :company""", supplierParams(id, code, r));
        SupplierDto after = supplier(id);
        audit.success("SUPPLIER_UPDATED", "Supplier", id, Map.of("name", before.name()), Map.of("name", after.name()));
        return after;
    }

    public SupplierDto setSupplierActive(UUID id, boolean active) {
        supplier(id);
        jdbc.update("update suppliers set active = :active, updated_at = now() where id = :id and company_id = :company",
                with(with(company(), "id", id), "active", active));
        audit.success(active ? "SUPPLIER_ACTIVATED" : "SUPPLIER_DEACTIVATED", "Supplier", id, null, Map.of("active", active));
        return supplier(id);
    }

    private void validate(SaveSupplierRequest r) {
        Checks.start()
                .required("name", r == null ? null : r.name(), "Le nom")
                .maxLength("name", r == null ? null : r.name(), 200, "Le nom")
                .matches("code", r == null ? null : upper(r.code()), CODE,
                        "Code : jusqu'à 32 caractères, lettres majuscules, chiffres, « - » ou « _ ».")
                .email("email", r == null ? null : r.email())
                .maxLength("contact", r == null ? null : r.contact(), 160, "Le contact")
                .maxLength("phone", r == null ? null : r.phone(), 40, "Le téléphone")
                .maxLength("address", r == null ? null : r.address(), 255, "L'adresse")
                .maxLength("city", r == null ? null : r.city(), 120, "La ville")
                .maxLength("taxId", r == null ? null : r.taxId(), 64, "Le numéro fiscal")
                .maxLength("notes", r == null ? null : r.notes(), 1000, "Les notes")
                .throwIfInvalid();
    }

    private Map<String, Object> supplierParams(UUID id, String code, SaveSupplierRequest r) {
        Map<String, Object> p = company();
        p.put("id", id);
        p.put("code", code);
        p.put("name", r.name().strip());
        p.put("contact", Checks.clean(r.contact()));
        p.put("phone", Checks.clean(r.phone()));
        p.put("email", Checks.normalizeEmail(Checks.clean(r.email())));
        p.put("address", Checks.clean(r.address()));
        p.put("city", Checks.clean(r.city()));
        p.put("taxId", Checks.clean(r.taxId()));
        p.put("notes", Checks.clean(r.notes()));
        return p;
    }

    // ------------------------------------------------------------------------- utilitaires

    /** Code saisi (normalisé, unique) ou attribué automatiquement. */
    private String code(String requested, String prefix, String table, UUID self) {
        String code = upper(requested);
        if (code == null) {
            do {
                code = sequences.format(prefix, 4);
            } while (codeTaken(table, code, self));
            return code;
        }
        if (codeTaken(table, code, self)) {
            throw new ConflictException("Le code " + code + " est déjà utilisé.");
        }
        return code;
    }

    private boolean codeTaken(String table, String code, UUID self) {
        Map<String, Object> p = with(company(), "code", code);
        p.put("self", self);
        Boolean taken = jdbc.queryForObject("select exists(select 1 from " + table
                + " where company_id = :company and code = :code and (cast(:self as uuid) is null or id <> :self))", p, Boolean.class);
        return Boolean.TRUE.equals(taken);
    }

    static String upper(String value) {
        String v = Checks.clean(value);
        return v == null ? null : v.toUpperCase(Locale.ROOT);
    }

    static Map<String, Object> company() {
        Map<String, Object> p = new HashMap<>();
        p.put("company", TenantContext.requireCompanyId());
        return p;
    }

    static Map<String, Object> with(Map<String, Object> p, String key, Object value) {
        p.put(key, value);
        return p;
    }

    static BigDecimal zero(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
