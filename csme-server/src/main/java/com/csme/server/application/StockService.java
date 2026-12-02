package com.csme.server.application;

import static com.csme.server.application.PartnerService.company;
import static com.csme.server.application.PartnerService.upper;
import static com.csme.server.application.PartnerService.with;

import com.csme.server.domain.error.BusinessRuleException;
import com.csme.server.domain.error.ConflictException;
import com.csme.server.domain.error.NotFoundException;
import com.csme.server.domain.rules.Checks;
import com.csme.server.infrastructure.security.CurrentActor;
import com.csme.shared.api.PageResponse;
import com.csme.shared.dto.StockDtos.InventoryLine;
import com.csme.shared.dto.StockDtos.InventoryRequest;
import com.csme.shared.dto.StockDtos.InventoryResult;
import com.csme.shared.dto.StockDtos.MovementDto;
import com.csme.shared.dto.StockDtos.SaveWarehouseRequest;
import com.csme.shared.dto.StockDtos.StockLevelDto;
import com.csme.shared.dto.StockDtos.StockOperationRequest;
import com.csme.shared.dto.StockDtos.StockOverview;
import com.csme.shared.dto.StockDtos.TransferRequest;
import com.csme.shared.dto.StockDtos.WarehouseDto;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Entrepôts et stocks. Toute variation passe par {@link #apply} : mise à jour atomique du niveau (ligne verrouillée),
 * refus du stock négatif sauf politique contraire de l'entreprise, et écriture du mouvement dans l'historique immuable.
 */
@Service
@Transactional
public class StockService {

    public static final Set<String> MANUAL_KINDS = Set.of("ENTRY", "EXIT", "DAMAGED", "EXPIRED");

    private static final RowMapper<WarehouseDto> WAREHOUSE = (rs, i) -> new WarehouseDto(
            Rows.uuid(rs, "id"), rs.getString("code"), rs.getString("name"), Rows.uuid(rs, "agency_id"),
            rs.getString("agency_name"), rs.getBoolean("active"), rs.getLong("products"), Rows.money(rs, "value"));

    private static final RowMapper<StockLevelDto> LEVEL = (rs, i) -> new StockLevelDto(
            Rows.uuid(rs, "product_id"), rs.getString("sku"), rs.getString("product_name"), rs.getString("unit"),
            Rows.uuid(rs, "warehouse_id"), rs.getString("warehouse_name"), Rows.money(rs, "quantity"),
            Rows.money(rs, "min_stock"), Rows.money(rs, "purchase_price"), Rows.money(rs, "value"));

    private static final RowMapper<MovementDto> MOVEMENT = (rs, i) -> new MovementDto(
            rs.getLong("id"), Rows.instant(rs, "occurred_at"), rs.getString("kind"), Rows.uuid(rs, "product_id"),
            rs.getString("sku"), rs.getString("product_name"), rs.getString("warehouse_name"), Rows.money(rs, "quantity"),
            Rows.money(rs, "balance"), Rows.nullableMoney(rs, "unit_cost"), rs.getString("reference"),
            rs.getString("reason"), rs.getString("user_email"));

    private final NamedParameterJdbcTemplate jdbc;
    private final Sequences sequences;
    private final AuditService audit;

    public StockService(NamedParameterJdbcTemplate jdbc, Sequences sequences, AuditService audit) {
        this.jdbc = jdbc;
        this.sequences = sequences;
        this.audit = audit;
    }

    // ------------------------------------------------------------------------- entrepôts

    @Transactional(readOnly = true)
    public List<WarehouseDto> warehouses() {
        return jdbc.query("""
                select w.*, a.name as agency_name,
                       (select count(*) from stock_levels l where l.warehouse_id = w.id and l.quantity <> 0) as products,
                       coalesce((select sum(l.quantity * p.purchase_price) from stock_levels l join products p on p.id = l.product_id
                                 where l.warehouse_id = w.id), 0) as value
                from warehouses w join agencies a on a.id = w.agency_id
                where w.company_id = :company order by lower(w.name)""", company(), WAREHOUSE);
    }

    private WarehouseDto warehouse(UUID id) {
        return warehouses().stream().filter(w -> w.id().equals(id)).findFirst()
                .orElseThrow(() -> new NotFoundException("Entrepôt"));
    }

    public WarehouseDto createWarehouse(SaveWarehouseRequest r) {
        String code = validate(r, null);
        UUID id = UUID.randomUUID();
        Map<String, Object> p = with(with(company(), "id", id), "code", code);
        p.put("name", r.name().strip());
        p.put("agency", r.agencyId());
        jdbc.update("insert into warehouses (id, company_id, agency_id, code, name) values (:id, :company, :agency, :code, :name)", p);
        audit.success("WAREHOUSE_CREATED", "Warehouse", id, null, Map.of("code", code, "name", r.name().strip()));
        return warehouse(id);
    }

    public WarehouseDto updateWarehouse(UUID id, SaveWarehouseRequest r) {
        warehouse(id);
        String code = validate(r, id);
        Map<String, Object> p = with(with(company(), "id", id), "code", code);
        p.put("name", r.name().strip());
        p.put("agency", r.agencyId());
        jdbc.update("""
                update warehouses set code = :code, name = :name, agency_id = :agency, updated_at = now(), version = version + 1
                where id = :id and company_id = :company""", p);
        audit.success("WAREHOUSE_UPDATED", "Warehouse", id, null, Map.of("code", code, "name", r.name().strip()));
        return warehouse(id);
    }

    public WarehouseDto setWarehouseActive(UUID id, boolean active) {
        WarehouseDto w = warehouse(id);
        if (!active && w.products() > 0) {
            throw new BusinessRuleException("WAREHOUSE_NOT_EMPTY",
                    "L'entrepôt contient encore " + w.products() + " produit(s) : transférez-les avant de le fermer.");
        }
        jdbc.update("update warehouses set active = :active, updated_at = now() where id = :id and company_id = :company",
                with(with(company(), "id", id), "active", active));
        audit.success(active ? "WAREHOUSE_ACTIVATED" : "WAREHOUSE_DEACTIVATED", "Warehouse", id, null, Map.of("active", active));
        return warehouse(id);
    }

    private String validate(SaveWarehouseRequest r, UUID self) {
        String code = r == null ? null : upper(r.code());
        Checks checks = Checks.start()
                .required("code", code, "Le code")
                .matches("code", code, PartnerService.CODE, "Code : lettres majuscules, chiffres, « - » ou « _ ».")
                .required("name", r == null ? null : r.name(), "Le nom")
                .maxLength("name", r == null ? null : r.name(), 160, "Le nom")
                .rule(r != null && r.agencyId() != null, "agencyId", "Choisissez l'agence de rattachement.");
        if (r != null && r.agencyId() != null) {
            checks.rule(Boolean.TRUE.equals(jdbc.queryForObject(
                    "select exists(select 1 from agencies where id = :id and company_id = :company)",
                    with(company(), "id", r.agencyId()), Boolean.class)), "agencyId", "Agence inconnue.");
        }
        checks.throwIfInvalid();
        Map<String, Object> p = with(company(), "code", code);
        p.put("self", self);
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from warehouses where company_id = :company and code = :code
                              and (cast(:self as uuid) is null or id <> :self))""", p, Boolean.class))) {
            throw new ConflictException("Un entrepôt utilise déjà le code " + code + ".");
        }
        return code;
    }

    // ------------------------------------------------------------------------- consultation

    @Transactional(readOnly = true)
    public List<StockLevelDto> levels(UUID warehouseId) {
        Map<String, Object> p = with(company(), "warehouse", warehouseId);
        return jdbc.query("""
                select l.product_id, p.sku, p.name as product_name, p.unit, l.warehouse_id, w.name as warehouse_name,
                       l.quantity, p.min_stock, p.purchase_price, l.quantity * p.purchase_price as value
                from stock_levels l join products p on p.id = l.product_id join warehouses w on w.id = l.warehouse_id
                where l.company_id = :company and (cast(:warehouse as uuid) is null or l.warehouse_id = :warehouse)
                  and (l.quantity <> 0 or p.active)
                order by lower(p.name), lower(w.name)""", p, LEVEL);
    }

    @Transactional(readOnly = true)
    public PageResponse<MovementDto> movements(UUID productId, UUID warehouseId, String kind, int page, int size) {
        int safeSize = Math.max(1, Math.min(size, 200));
        int safePage = Math.max(0, page);
        Map<String, Object> p = with(company(), "product", productId);
        p.put("warehouse", warehouseId);
        p.put("kind", Checks.clean(kind));
        p.put("limit", safeSize);
        p.put("offset", safePage * safeSize);
        String where = """
                from stock_movements m join products p on p.id = m.product_id join warehouses w on w.id = m.warehouse_id
                where m.company_id = :company and (cast(:product as uuid) is null or m.product_id = :product)
                  and (cast(:warehouse as uuid) is null or m.warehouse_id = :warehouse)
                  and (cast(:kind as varchar) is null or m.kind = :kind)""";
        Long total = jdbc.queryForObject("select count(*) " + where, p, Long.class);
        List<MovementDto> items = jdbc.query("select m.*, p.sku, p.name as product_name, w.name as warehouse_name " + where
                + " order by m.occurred_at desc, m.id desc limit :limit offset :offset", p, MOVEMENT);
        long n = total == null ? 0 : total;
        return new PageResponse<>(items, safePage, safeSize, n, (int) ((n + safeSize - 1) / safeSize));
    }

    @Transactional(readOnly = true)
    public StockOverview overview() {
        return jdbc.queryForObject("""
                with totals as (select p.id, p.min_stock, p.purchase_price, coalesce(sum(l.quantity), 0) as qty
                                from products p left join stock_levels l on l.product_id = p.id
                                where p.company_id = :company and p.track_stock and p.active group by p.id)
                select coalesce(sum(qty * purchase_price), 0) as value, count(*) as tracked,
                       count(*) filter (where qty > 0 and qty <= min_stock) as low,
                       count(*) filter (where qty <= 0) as out_of_stock,
                       (select count(*) from stock_movements m where m.company_id = :company
                          and m.occurred_at >= date_trunc('day', now())) as today
                from totals""", company(), (rs, i) -> new StockOverview(Rows.money(rs, "value"), rs.getLong("tracked"),
                rs.getLong("low"), rs.getLong("out_of_stock"), rs.getLong("today")));
    }

    // ------------------------------------------------------------------------- opérations

    public MovementDto operation(StockOperationRequest r) {
        Checks.start()
                .rule(r != null && r.kind() != null && MANUAL_KINDS.contains(r.kind()), "kind", "Type d'opération inconnu.")
                .rule(r != null && r.productId() != null, "productId", "Choisissez un produit.")
                .rule(r != null && r.warehouseId() != null, "warehouseId", "Choisissez un entrepôt.")
                .rule(r != null && r.quantity() != null && r.quantity().signum() > 0, "quantity", "La quantité doit être positive.")
                .rule(r == null || r.unitCost() == null || r.unitCost().signum() >= 0, "unitCost", "Coût unitaire invalide.")
                .maxLength("reason", r == null ? null : r.reason(), 255, "Le motif")
                .rule(r == null || "ENTRY".equals(r.kind()) || "EXIT".equals(r.kind()) || Checks.clean(r.reason()) != null,
                        "reason", "Indiquez le motif (produit abîmé ou périmé).")
                .throwIfInvalid();
        BigDecimal delta = "ENTRY".equals(r.kind()) ? r.quantity() : r.quantity().negate();
        String reference = Checks.clean(r.reference()) != null ? r.reference().strip() : sequences.format("MVT", 6);
        long id = apply(r.productId(), r.warehouseId(), delta, r.kind(), r.unitCost(), reference, Checks.clean(r.reason()));
        audit.success("STOCK_" + r.kind(), "Product", r.productId(), null,
                Map.of("warehouse", r.warehouseId().toString(), "quantity", delta, "reference", reference));
        return movement(id);
    }

    public List<MovementDto> transfer(TransferRequest r) {
        Checks.start()
                .rule(r != null && r.productId() != null, "productId", "Choisissez un produit.")
                .rule(r != null && r.fromWarehouseId() != null, "fromWarehouseId", "Choisissez l'entrepôt de départ.")
                .rule(r != null && r.toWarehouseId() != null, "toWarehouseId", "Choisissez l'entrepôt d'arrivée.")
                .rule(r == null || r.fromWarehouseId() == null || !r.fromWarehouseId().equals(r.toWarehouseId()),
                        "toWarehouseId", "Les deux entrepôts doivent être différents.")
                .rule(r != null && r.quantity() != null && r.quantity().signum() > 0, "quantity", "La quantité doit être positive.")
                .maxLength("reason", r == null ? null : r.reason(), 255, "Le motif")
                .throwIfInvalid();
        String reference = sequences.format("TRF", 6);
        // Transfert atomique : les deux écritures sont dans la même transaction ; un refus annule tout.
        // Verrouillage dans un ordre stable pour éviter tout interblocage entre transferts croisés.
        long out = apply(r.productId(), r.fromWarehouseId(), r.quantity().negate(), "TRANSFER_OUT", null, reference,
                Checks.clean(r.reason()), true);
        long in = apply(r.productId(), r.toWarehouseId(), r.quantity(), "TRANSFER_IN", null, reference, Checks.clean(r.reason()));
        audit.success("STOCK_TRANSFER", "Product", r.productId(), null, Map.of("from", r.fromWarehouseId().toString(),
                "to", r.toWarehouseId().toString(), "quantity", r.quantity(), "reference", reference));
        return List.of(movement(out), movement(in));
    }

    public InventoryResult inventory(InventoryRequest r) {
        Checks.start()
                .rule(r != null && r.warehouseId() != null, "warehouseId", "Choisissez l'entrepôt inventorié.")
                .rule(r != null && r.lines() != null && !r.lines().isEmpty(), "lines", "Saisissez au moins une quantité comptée.")
                .maxLength("reason", r == null ? null : r.reason(), 255, "Le motif")
                .throwIfInvalid();
        requireWarehouse(r.warehouseId());
        String reference = sequences.format("INV", 6);
        Set<UUID> seen = new HashSet<>();
        int adjusted = 0;
        BigDecimal valueDiff = BigDecimal.ZERO;
        for (InventoryLine line : r.lines()) {
            if (line == null || line.productId() == null || line.countedQuantity() == null || line.countedQuantity().signum() < 0) {
                throw new BusinessRuleException("INVALID_COUNT", "Chaque ligne doit indiquer un produit et une quantité positive ou nulle.");
            }
            if (!seen.add(line.productId())) {
                throw new BusinessRuleException("DUPLICATE_LINE", "Un même produit apparaît deux fois dans l'inventaire.");
            }
            Map<String, Object> p = with(with(company(), "product", line.productId()), "warehouse", r.warehouseId());
            BigDecimal current = jdbc.query("""
                    select quantity from stock_levels where product_id = :product and warehouse_id = :warehouse
                    and company_id = :company for update""", p, (rs, i) -> rs.getBigDecimal(1)).stream().findFirst()
                    .orElse(BigDecimal.ZERO);
            BigDecimal diff = line.countedQuantity().subtract(current);
            if (diff.signum() != 0) {
                apply(line.productId(), r.warehouseId(), diff, "ADJUSTMENT", null, reference,
                        Checks.clean(r.reason()) == null ? "Inventaire" : r.reason().strip(), true);
                adjusted++;
                BigDecimal cost = jdbc.queryForObject("select purchase_price from products where id = :product and company_id = :company",
                        p, BigDecimal.class);
                valueDiff = valueDiff.add(diff.multiply(cost == null ? BigDecimal.ZERO : cost));
            }
        }
        audit.success("STOCK_INVENTORY", "Warehouse", r.warehouseId(), null,
                Map.of("reference", reference, "adjustedLines", adjusted, "valueDifference", valueDiff));
        return new InventoryResult(reference, adjusted, valueDiff.setScale(2, RoundingMode.HALF_UP));
    }

    // ------------------------------------------------------------------------- noyau

    /** Variation de stock respectant la politique de l'entreprise sur le stock négatif. Renvoie l'id du mouvement. */
    public long apply(UUID productId, UUID warehouseId, BigDecimal delta, String kind, BigDecimal unitCost,
                      String reference, String reason) {
        return apply(productId, warehouseId, delta, kind, unitCost, reference, reason, false);
    }

    long apply(UUID productId, UUID warehouseId, BigDecimal delta, String kind, BigDecimal unitCost, String reference,
               String reason, boolean forceNegativeCheck) {
        Map<String, Object> p = with(with(company(), "product", productId), "warehouse", warehouseId);
        Map<String, Object> product = jdbc.query("""
                select name, track_stock, active from products where id = :product and company_id = :company""", p,
                (rs, i) -> Map.<String, Object>of("name", rs.getString("name"), "track", rs.getBoolean("track_stock"),
                        "active", rs.getBoolean("active"))).stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Produit"));
        if (!(Boolean) product.get("track")) {
            throw new BusinessRuleException("NOT_STOCKED", "« " + product.get("name") + " » n'est pas géré en stock (service).");
        }
        WarehouseState w = requireWarehouse(warehouseId);
        if (!w.active()) {
            throw new BusinessRuleException("WAREHOUSE_CLOSED", "L'entrepôt « " + w.name() + " » est fermé.");
        }
        p.put("delta", delta);
        BigDecimal balance = jdbc.queryForObject("""
                insert into stock_levels (company_id, product_id, warehouse_id, quantity) values (:company, :product, :warehouse, :delta)
                on conflict (product_id, warehouse_id) do update set quantity = stock_levels.quantity + excluded.quantity,
                                                                    updated_at = now()
                returning quantity""", p, BigDecimal.class);
        if (balance != null && balance.signum() < 0 && delta.signum() < 0 && !allowNegative()) {
            BigDecimal available = balance.subtract(delta);
            throw new BusinessRuleException("INSUFFICIENT_STOCK", "Stock insuffisant pour « " + product.get("name")
                    + " » dans « " + w.name() + " » : disponible " + plain(available) + ", demandé " + plain(delta.negate()) + ".");
        }
        CurrentActor actor = CurrentActor.current().orElse(null);
        p.put("kind", kind);
        p.put("balance", balance);
        p.put("unitCost", unitCost);
        p.put("reference", reference);
        p.put("reason", reason);
        p.put("userId", actor == null ? null : actor.userId());
        p.put("userEmail", actor == null ? null : actor.email());
        Long id = jdbc.queryForObject("""
                insert into stock_movements (company_id, product_id, warehouse_id, kind, quantity, balance, unit_cost,
                                             reference, reason, user_id, user_email)
                values (:company, :product, :warehouse, :kind, :delta, :balance, :unitCost, :reference, :reason, :userId, :userEmail)
                returning id""", p, Long.class);
        return id == null ? 0 : id;
    }

    /** Le produit est-il géré en stock ? (les services ne le sont pas) */
    public boolean tracked(UUID productId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select coalesce((select track_stock from products where id = :id and company_id = :company), false)",
                with(company(), "id", productId), Boolean.class));
    }

    /** Politique de stock négatif de l'entreprise (désactivée par défaut). */
    @Transactional(readOnly = true)
    public boolean negativeStockAllowed() {
        return allowNegative();
    }

    public boolean setNegativeStockAllowed(boolean allowed) {
        jdbc.update("update companies set allow_negative_stock = :allowed, updated_at = now() where id = :company",
                with(company(), "allowed", allowed));
        audit.success("COMPANY_POLICY_UPDATED", "Company", PartnerService.company().get("company"), null,
                Map.of("allowNegativeStock", allowed));
        return allowNegative();
    }

    private boolean allowNegative() {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select allow_negative_stock from companies where id = :company", company(), Boolean.class));
    }

    private record WarehouseState(String name, boolean active) {
    }

    private WarehouseState requireWarehouse(UUID id) {
        return jdbc.query("select name, active from warehouses where id = :id and company_id = :company",
                        with(company(), "id", id), (rs, i) -> new WarehouseState(rs.getString(1), rs.getBoolean(2)))
                .stream().findFirst().orElseThrow(() -> new NotFoundException("Entrepôt"));
    }

    private MovementDto movement(long id) {
        return jdbc.queryForObject("""
                select m.*, p.sku, p.name as product_name, w.name as warehouse_name
                from stock_movements m join products p on p.id = m.product_id join warehouses w on w.id = m.warehouse_id
                where m.id = :id and m.company_id = :company""", with(company(), "id", id), MOVEMENT);
    }

    private static String plain(BigDecimal v) {
        return v.stripTrailingZeros().toPlainString();
    }
}
