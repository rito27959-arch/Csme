package com.csme.server.application;

import static com.csme.server.application.PartnerService.company;
import static com.csme.server.application.PartnerService.upper;
import static com.csme.server.application.PartnerService.with;

import com.csme.server.domain.error.BusinessRuleException;
import com.csme.server.domain.error.ConflictException;
import com.csme.server.domain.error.NotFoundException;
import com.csme.server.domain.rules.Checks;
import com.csme.shared.dto.CatalogDtos.CategoryDto;
import com.csme.shared.dto.CatalogDtos.ProductDto;
import com.csme.shared.dto.CatalogDtos.SaveCategoryRequest;
import com.csme.shared.dto.CatalogDtos.SaveProductRequest;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Catalogue : catégories et produits (référence, code-barres, prix, seuil d'alerte, unité, statut). */
@Service
@Transactional
public class CatalogService {

    private static final Pattern SKU = Pattern.compile("^[A-Z0-9][A-Z0-9._/-]{0,63}$");
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    static final String PRODUCT_SELECT = """
            select p.*, c.name as category_name,
                   coalesce((select sum(l.quantity) from stock_levels l where l.product_id = p.id), 0) as stock
            from products p left join product_categories c on c.id = p.category_id
            where p.company_id = :company""";

    static final RowMapper<ProductDto> PRODUCT = (rs, i) -> new ProductDto(
            Rows.uuid(rs, "id"), rs.getString("sku"), rs.getString("barcode"), rs.getString("name"),
            rs.getString("description"), Rows.uuid(rs, "category_id"), rs.getString("category_name"), rs.getString("brand"),
            rs.getString("unit"), Rows.money(rs, "purchase_price"), Rows.money(rs, "sale_price"), Rows.money(rs, "tax_rate"),
            Rows.money(rs, "min_stock"), rs.getBoolean("track_stock"), rs.getBoolean("active"), Rows.money(rs, "stock"),
            Rows.instant(rs, "created_at"));

    private final NamedParameterJdbcTemplate jdbc;
    private final Sequences sequences;
    private final AuditService audit;

    public CatalogService(NamedParameterJdbcTemplate jdbc, Sequences sequences, AuditService audit) {
        this.jdbc = jdbc;
        this.sequences = sequences;
        this.audit = audit;
    }

    // ------------------------------------------------------------------------- catégories

    @Transactional(readOnly = true)
    public List<CategoryDto> categories() {
        return jdbc.query("""
                select c.id, c.name, (select count(*) from products p where p.category_id = c.id) as n
                from product_categories c where c.company_id = :company order by lower(c.name)""", company(),
                (rs, i) -> new CategoryDto(Rows.uuid(rs, "id"), rs.getString("name"), rs.getLong("n")));
    }

    public CategoryDto createCategory(SaveCategoryRequest r) {
        String name = categoryName(r, null);
        UUID id = UUID.randomUUID();
        jdbc.update("insert into product_categories (id, company_id, name) values (:id, :company, :name)",
                with(with(company(), "id", id), "name", name));
        audit.success("CATEGORY_CREATED", "ProductCategory", id, null, Map.of("name", name));
        return new CategoryDto(id, name, 0);
    }

    public CategoryDto renameCategory(UUID id, SaveCategoryRequest r) {
        String name = categoryName(r, id);
        int n = jdbc.update("update product_categories set name = :name, updated_at = now() where id = :id and company_id = :company",
                with(with(company(), "id", id), "name", name));
        if (n == 0) {
            throw new NotFoundException("Catégorie");
        }
        audit.success("CATEGORY_UPDATED", "ProductCategory", id, null, Map.of("name", name));
        return categories().stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
    }

    public void deleteCategory(UUID id) {
        Long used = jdbc.queryForObject("select count(*) from products where category_id = :id and company_id = :company",
                with(company(), "id", id), Long.class);
        if (used != null && used > 0) {
            throw new BusinessRuleException("CATEGORY_IN_USE",
                    "Cette catégorie contient " + used + " produit(s) : reclassez-les avant de la supprimer.");
        }
        if (jdbc.update("delete from product_categories where id = :id and company_id = :company", with(company(), "id", id)) == 0) {
            throw new NotFoundException("Catégorie");
        }
        audit.success("CATEGORY_DELETED", "ProductCategory", id, null, null);
    }

    private String categoryName(SaveCategoryRequest r, UUID self) {
        String name = r == null ? null : Checks.clean(r.name());
        Checks.start().required("name", name, "Le nom").maxLength("name", name, 120, "Le nom").throwIfInvalid();
        Map<String, Object> p = with(company(), "name", name);
        p.put("self", self);
        Boolean taken = jdbc.queryForObject("""
                select exists(select 1 from product_categories where company_id = :company and lower(name) = lower(:name)
                              and (cast(:self as uuid) is null or id <> :self))""", p, Boolean.class);
        if (Boolean.TRUE.equals(taken)) {
            throw new ConflictException("La catégorie « " + name + " » existe déjà.");
        }
        return name;
    }

    // ------------------------------------------------------------------------- produits

    @Transactional(readOnly = true)
    public List<ProductDto> products() {
        return jdbc.query(PRODUCT_SELECT + " order by lower(p.name)", company(), PRODUCT);
    }

    @Transactional(readOnly = true)
    public ProductDto product(UUID id) {
        return jdbc.query(PRODUCT_SELECT + " and p.id = :id", with(company(), "id", id), PRODUCT).stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Produit"));
    }

    public ProductDto createProduct(SaveProductRequest r) {
        validate(r);
        String sku = sku(r.sku(), null);
        checkBarcode(r.barcode(), null);
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into products (id, company_id, sku, barcode, name, description, category_id, brand, unit,
                                      purchase_price, sale_price, tax_rate, min_stock, track_stock)
                values (:id, :company, :sku, :barcode, :name, :description, :categoryId, :brand, :unit, :purchasePrice,
                        :salePrice, :taxRate, :minStock, :trackStock)""", params(id, sku, r));
        ProductDto created = product(id);
        audit.success("PRODUCT_CREATED", "Product", id, null, snapshot(created));
        return created;
    }

    public ProductDto updateProduct(UUID id, SaveProductRequest r) {
        ProductDto before = product(id);
        validate(r);
        String sku = sku(r.sku(), id);
        checkBarcode(r.barcode(), id);
        jdbc.update("""
                update products set sku = :sku, barcode = :barcode, name = :name, description = :description,
                       category_id = :categoryId, brand = :brand, unit = :unit, purchase_price = :purchasePrice,
                       sale_price = :salePrice, tax_rate = :taxRate, min_stock = :minStock, track_stock = :trackStock,
                       updated_at = now(), version = version + 1
                where id = :id and company_id = :company""", params(id, sku, r));
        ProductDto after = product(id);
        audit.success("PRODUCT_UPDATED", "Product", id, snapshot(before), snapshot(after));
        return after;
    }

    public ProductDto setProductActive(UUID id, boolean active) {
        product(id);
        jdbc.update("update products set active = :active, updated_at = now() where id = :id and company_id = :company",
                with(with(company(), "id", id), "active", active));
        audit.success(active ? "PRODUCT_ACTIVATED" : "PRODUCT_DEACTIVATED", "Product", id, null, Map.of("active", active));
        return product(id);
    }

    private void validate(SaveProductRequest r) {
        Checks checks = Checks.start()
                .required("name", r == null ? null : r.name(), "Le nom")
                .maxLength("name", r == null ? null : r.name(), 200, "Le nom");
        if (r != null) {
            checks.matches("sku", upper(r.sku()), SKU, "Référence : lettres majuscules, chiffres, « . - _ / » (64 max).")
                    .maxLength("barcode", r.barcode(), 64, "Le code-barres")
                    .maxLength("brand", r.brand(), 120, "La marque")
                    .maxLength("unit", r.unit(), 24, "L'unité")
                    .maxLength("description", r.description(), 2000, "La description")
                    .rule(r.purchasePrice() == null || r.purchasePrice().signum() >= 0, "purchasePrice", "Prix d'achat invalide.")
                    .rule(r.salePrice() == null || r.salePrice().signum() >= 0, "salePrice", "Prix de vente invalide.")
                    .rule(r.taxRate() == null || (r.taxRate().signum() >= 0 && r.taxRate().compareTo(HUNDRED) <= 0),
                            "taxRate", "Taux de taxe entre 0 et 100 %.")
                    .rule(r.minStock() == null || r.minStock().signum() >= 0, "minStock", "Seuil d'alerte invalide.");
            if (r.categoryId() != null) {
                Boolean exists = jdbc.queryForObject(
                        "select exists(select 1 from product_categories where id = :id and company_id = :company)",
                        with(company(), "id", r.categoryId()), Boolean.class);
                checks.rule(Boolean.TRUE.equals(exists), "categoryId", "Catégorie inconnue.");
            }
        }
        checks.throwIfInvalid();
    }

    private String sku(String requested, UUID self) {
        String sku = upper(requested);
        if (sku == null) {
            do {
                sku = sequences.format("ART", 4);
            } while (skuTaken(sku, self));
            return sku;
        }
        if (skuTaken(sku, self)) {
            throw new ConflictException("La référence " + sku + " est déjà utilisée.");
        }
        return sku;
    }

    private boolean skuTaken(String sku, UUID self) {
        Map<String, Object> p = with(company(), "sku", sku);
        p.put("self", self);
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from products where company_id = :company and sku = :sku
                              and (cast(:self as uuid) is null or id <> :self))""", p, Boolean.class));
    }

    private void checkBarcode(String barcode, UUID self) {
        String code = Checks.clean(barcode);
        if (code == null) {
            return;
        }
        Map<String, Object> p = with(company(), "barcode", code);
        p.put("self", self);
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from products where company_id = :company and barcode = :barcode
                              and (cast(:self as uuid) is null or id <> :self))""", p, Boolean.class))) {
            throw new ConflictException("Le code-barres " + code + " est déjà attribué à un autre produit.");
        }
    }

    private Map<String, Object> params(UUID id, String sku, SaveProductRequest r) {
        Map<String, Object> p = company();
        p.put("id", id);
        p.put("sku", sku);
        p.put("barcode", Checks.clean(r.barcode()));
        p.put("name", r.name().strip());
        p.put("description", Checks.clean(r.description()));
        p.put("categoryId", r.categoryId());
        p.put("brand", Checks.clean(r.brand()));
        p.put("unit", Checks.clean(r.unit()) == null ? "unité" : r.unit().strip());
        p.put("purchasePrice", PartnerService.zero(r.purchasePrice()));
        p.put("salePrice", PartnerService.zero(r.salePrice()));
        p.put("taxRate", PartnerService.zero(r.taxRate()));
        p.put("minStock", PartnerService.zero(r.minStock()));
        p.put("trackStock", r.trackStock() == null || r.trackStock());
        return p;
    }

    private static Map<String, Object> snapshot(ProductDto p) {
        return Map.of("sku", p.sku(), "name", p.name(), "purchasePrice", p.purchasePrice(), "salePrice", p.salePrice(),
                "taxRate", p.taxRate(), "minStock", p.minStock(), "active", p.active());
    }
}
