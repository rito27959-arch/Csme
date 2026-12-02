package com.csme.server.application;

import static com.csme.server.application.PartnerService.company;
import static com.csme.server.application.PartnerService.with;

import com.csme.server.domain.error.BusinessRuleException;
import com.csme.server.domain.error.NotFoundException;
import com.csme.server.domain.error.ValidationException;
import com.csme.server.domain.rules.Checks;
import com.csme.shared.dto.TradeDtos.CancelRequest;
import com.csme.shared.dto.TradeDtos.DocumentDto;
import com.csme.shared.dto.TradeDtos.DocumentSummary;
import com.csme.shared.dto.TradeDtos.LineDto;
import com.csme.shared.dto.TradeDtos.LineInput;
import com.csme.shared.dto.TradeDtos.LinkedDocument;
import com.csme.shared.dto.TradeDtos.PaymentDto;
import com.csme.shared.dto.TradeDtos.PaymentRequest;
import com.csme.shared.dto.TradeDtos.ReceiveRequest;
import com.csme.shared.dto.TradeDtos.ReturnLine;
import com.csme.shared.dto.TradeDtos.ReturnRequest;
import com.csme.shared.dto.TradeDtos.SaveDocumentRequest;
import com.csme.shared.dto.TradeDtos.TradeOverview;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Chaîne commerciale, ventes et achats.
 *
 * <ul>
 *   <li>Ventes : devis → commande → facture (numérotée à la validation, sortie de stock, écriture VT) → encaissements
 *       totaux ou partiels → avoir de retour (remise en stock facultative, remboursement).</li>
 *   <li>Achats : demande → validation → bon de commande → réceptions (entrée en stock, coût moyen pondéré) →
 *       facture fournisseur (écriture AC) → paiements → retour fournisseur.</li>
 * </ul>
 * Une facture validée n'est jamais supprimée : elle s'annule avec un motif (contre-passation du stock et de la
 * comptabilité) tant qu'elle n'a reçu aucun paiement, sinon on fait un avoir.
 */
@Service
@Transactional
public class TradeService {

    public static final String SALE = "SALE";
    public static final String PURCHASE = "PURCHASE";
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final Set<String> OPEN_INVOICE = Set.of("VALIDATED", "PARTIAL");

    private final NamedParameterJdbcTemplate jdbc;
    private final Sequences sequences;
    private final StockService stock;
    private final LedgerService ledger;
    private final TreasuryService treasury;
    private final PaymentMethodService methods;
    private final AuditService audit;

    public TradeService(NamedParameterJdbcTemplate jdbc, Sequences sequences, StockService stock, LedgerService ledger,
                        TreasuryService treasury, PaymentMethodService methods, AuditService audit) {
        this.jdbc = jdbc;
        this.sequences = sequences;
        this.stock = stock;
        this.ledger = ledger;
        this.treasury = treasury;
        this.methods = methods;
        this.audit = audit;
    }

    // ========================================================================= lecture

    private static final String SUMMARY_SELECT = """
            select d.id, d.side, d.kind, d.number, d.status, coalesce(d.customer_id, d.supplier_id) as partner_id,
                   coalesce(c.name, s.name) as partner_name, d.issue_date, d.due_date, d.total, d.paid, d.credited,
                   u.full_name as salesperson, src.number as source_number, d.created_at
            from trade_documents d
            left join customers c on c.id = d.customer_id
            left join suppliers s on s.id = d.supplier_id
            left join users u on u.id = d.salesperson_id
            left join trade_documents src on src.id = d.source_id
            where d.company_id = :company""";

    private static final RowMapper<DocumentSummary> SUMMARY = (rs, i) -> {
        BigDecimal total = Rows.money(rs, "total");
        BigDecimal paid = Rows.money(rs, "paid");
        BigDecimal credited = Rows.money(rs, "credited");
        return new DocumentSummary(Rows.uuid(rs, "id"), rs.getString("side"), rs.getString("kind"), rs.getString("number"),
                rs.getString("status"), Rows.uuid(rs, "partner_id"), rs.getString("partner_name"), Rows.date(rs, "issue_date"),
                Rows.date(rs, "due_date"), total, paid, credited, due(rs.getString("kind"), total, paid, credited),
                rs.getString("salesperson"), rs.getString("source_number"), Rows.instant(rs, "created_at"));
    };

    @Transactional(readOnly = true)
    public List<DocumentSummary> list(String side, String kind, UUID partnerId) {
        Map<String, Object> p = with(with(company(), "side", side), "kind", Checks.clean(kind));
        p.put("partner", partnerId);
        return jdbc.query(SUMMARY_SELECT + """
                 and d.side = :side and (cast(:kind as varchar) is null or d.kind = :kind)
                 and (cast(:partner as uuid) is null or d.customer_id = :partner or d.supplier_id = :partner)
                order by d.issue_date desc, d.created_at desc limit 3000""", p, SUMMARY);
    }

    @Transactional(readOnly = true)
    public DocumentDto get(String side, UUID id) {
        Map<String, Object> p = with(with(company(), "id", id), "side", side);
        Map<String, Object> d = jdbc.queryForList("""
                select d.*, coalesce(c.name, s.name) as partner_name, coalesce(c.phone, s.phone) as partner_phone,
                       concat_ws(', ', coalesce(c.address, s.address), coalesce(c.city, s.city)) as partner_address,
                       w.name as warehouse_name, u.full_name as salesperson
                from trade_documents d
                left join customers c on c.id = d.customer_id
                left join suppliers s on s.id = d.supplier_id
                left join warehouses w on w.id = d.warehouse_id
                left join users u on u.id = d.salesperson_id
                where d.id = :id and d.company_id = :company and d.side = :side""", p).stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Document"));
        List<LineDto> lines = jdbc.query("""
                select l.*, p.sku, p.unit from trade_lines l left join products p on p.id = l.product_id
                where l.document_id = :id and l.company_id = :company order by l.line_no""", p, (rs, i) -> new LineDto(
                Rows.uuid(rs, "id"), rs.getInt("line_no"), Rows.uuid(rs, "product_id"), rs.getString("sku"),
                rs.getString("description"), rs.getString("unit"), Rows.money(rs, "quantity"), Rows.money(rs, "unit_price"),
                Rows.money(rs, "discount_rate"), Rows.money(rs, "tax_rate"), Rows.money(rs, "net_amount"),
                Rows.money(rs, "tax_amount"), Rows.money(rs, "processed_qty")));
        List<PaymentDto> payments = jdbc.query("""
                select y.*, m.name as method, m.kind as method_kind from payments y join payment_methods m on m.id = y.method_id
                where y.document_id = :id and y.company_id = :company order by y.created_at""", p, (rs, i) -> new PaymentDto(
                Rows.uuid(rs, "id"), Rows.money(rs, "amount"), rs.getString("method"), rs.getString("method_kind"),
                rs.getString("reference"), Rows.date(rs, "paid_on"), rs.getString("note"), rs.getString("user_email"),
                Rows.instant(rs, "created_at")));
        List<LinkedDocument> linked = jdbc.query("""
                select id, kind, number, status, total from trade_documents
                where company_id = :company and (id = (select source_id from trade_documents where id = :id) or source_id = :id)
                order by created_at""", p, (rs, i) -> new LinkedDocument(Rows.uuid(rs, "id"), rs.getString("kind"),
                rs.getString("number"), rs.getString("status"), Rows.money(rs, "total")));
        BigDecimal total = money(d.get("total"));
        BigDecimal paid = money(d.get("paid"));
        BigDecimal credited = money(d.get("credited"));
        String kind = (String) d.get("kind");
        return new DocumentDto(id, side, kind, (String) d.get("number"), (String) d.get("status"),
                (UUID) (d.get("customer_id") != null ? d.get("customer_id") : d.get("supplier_id")),
                (String) d.get("partner_name"), (String) d.get("partner_phone"), blank((String) d.get("partner_address")),
                (UUID) d.get("warehouse_id"), (String) d.get("warehouse_name"), (UUID) d.get("salesperson_id"),
                (String) d.get("salesperson"), localDate(d.get("issue_date")), localDate(d.get("due_date")),
                money(d.get("discount_rate")), money(d.get("subtotal")), money(d.get("discount_total")), money(d.get("tax_total")),
                total, paid, credited, due(kind, total, paid, credited), (String) d.get("notes"), (String) d.get("cancel_reason"),
                (Boolean) d.get("restock"), (String) d.get("created_by"), instant(d.get("validated_at")),
                (String) d.get("validated_by"), lines, payments, linked, instant(d.get("created_at")));
    }

    @Transactional(readOnly = true)
    public TradeOverview overview(String side) {
        Map<String, Object> p = with(company(), "side", side);
        return jdbc.queryForObject("""
                select
                  coalesce(sum(total - credited) filter (where kind = 'INVOICE' and status in ('VALIDATED','PARTIAL','PAID')
                           and issue_date >= date_trunc('month', current_date)), 0) as this_month,
                  coalesce(sum(total - credited) filter (where kind = 'INVOICE' and status in ('VALIDATED','PARTIAL','PAID')
                           and issue_date >= date_trunc('month', current_date) - interval '1 month'
                           and issue_date < date_trunc('month', current_date)), 0) as last_month,
                  coalesce((select sum(y.amount) from payments y join trade_documents x on x.id = y.document_id
                            where y.company_id = :company and x.side = :side and y.paid_on >= date_trunc('month', current_date)), 0) as collected,
                  coalesce(sum(total - paid - credited) filter (where kind = 'INVOICE' and status in ('VALIDATED','PARTIAL')), 0) as outstanding,
                  coalesce(sum(total - paid - credited) filter (where kind = 'INVOICE' and status in ('VALIDATED','PARTIAL')
                           and due_date < current_date), 0) as overdue,
                  count(*) filter (where kind = 'INVOICE' and status in ('VALIDATED','PARTIAL') and due_date < current_date) as overdue_count,
                  count(*) filter (where kind in ('QUOTE', 'REQUEST') and status in ('DRAFT','VALIDATED')) as open_quotes,
                  coalesce(sum(total) filter (where kind in ('QUOTE', 'REQUEST') and status in ('DRAFT','VALIDATED')), 0) as quotes_amount,
                  count(*) filter (where kind = 'ORDER' and status in ('DRAFT','VALIDATED','PARTIAL','RECEIVED')) as open_orders
                from trade_documents where company_id = :company and side = :side""", p, (rs, i) -> new TradeOverview(
                Rows.money(rs, "this_month"), Rows.money(rs, "last_month"), Rows.money(rs, "collected"),
                Rows.money(rs, "outstanding"), Rows.money(rs, "overdue"), rs.getLong("overdue_count"), rs.getLong("open_quotes"),
                Rows.money(rs, "quotes_amount"), rs.getLong("open_orders")));
    }

    // ========================================================================= création / modification

    public DocumentDto create(String side, SaveDocumentRequest r) {
        String kind = r == null ? null : r.kind();
        Set<String> creatable = side.equals(SALE) ? Set.of("QUOTE", "ORDER", "INVOICE") : Set.of("REQUEST", "ORDER", "INVOICE");
        if (kind == null || !creatable.contains(kind)) {
            throw new ValidationException(Map.of("kind", "Type de document non pris en charge."));
        }
        validateHeader(side, kind, r);
        List<PricedLine> lines = price(side, r.lines(), r.discountRate());
        UUID id = UUID.randomUUID();
        Map<String, Object> p = header(side, id, r);
        p.put("kind", kind);
        p.put("number", kind.equals("INVOICE") ? null : sequences.format(prefix(side, kind) + "-" + year(r.issueDate()), 4));
        p.put("user", TreasuryService.actorEmail());
        jdbc.update("""
                insert into trade_documents (id, company_id, side, kind, number, customer_id, supplier_id, warehouse_id,
                                             salesperson_id, issue_date, due_date, discount_rate, notes, created_by)
                values (:id, :company, :side, :kind, :number, :customer, :supplier, :warehouse, :salesperson, :issueDate,
                        :dueDate, :discountRate, :notes, :user)""", p);
        writeLines(id, lines);
        audit.success(side.equals(SALE) ? "SALES_DOCUMENT_CREATED" : "PURCHASE_DOCUMENT_CREATED", "TradeDocument", id, null,
                Map.of("kind", kind, "total", totals(id)));
        return get(side, id);
    }

    public DocumentDto update(String side, UUID id, SaveDocumentRequest r) {
        Doc doc = doc(side, id);
        if (!"DRAFT".equals(doc.status())) {
            throw new BusinessRuleException("NOT_DRAFT", "Seul un brouillon peut être modifié. Un document validé se corrige par "
                    + "annulation ou par avoir.");
        }
        validateHeader(side, doc.kind(), r);
        List<PricedLine> lines = price(side, r.lines(), r.discountRate());
        Map<String, Object> p = header(side, id, r);
        jdbc.update("""
                update trade_documents set customer_id = :customer, supplier_id = :supplier, warehouse_id = :warehouse,
                       salesperson_id = :salesperson, issue_date = :issueDate, due_date = :dueDate,
                       discount_rate = :discountRate, notes = :notes, updated_at = now(), version = version + 1
                where id = :id and company_id = :company""", p);
        jdbc.update("delete from trade_lines where document_id = :id and company_id = :company", with(company(), "id", id));
        writeLines(id, lines);
        audit.success(side.equals(SALE) ? "SALES_DOCUMENT_UPDATED" : "PURCHASE_DOCUMENT_UPDATED", "TradeDocument", id, null,
                Map.of("total", totals(id)));
        return get(side, id);
    }

    // ========================================================================= validation

    public DocumentDto validate(String side, UUID id) {
        Doc doc = doc(side, id);
        if (!"DRAFT".equals(doc.status())) {
            throw new BusinessRuleException("NOT_DRAFT", "Ce document est déjà validé.");
        }
        Map<String, Object> p = with(company(), "id", id);
        p.put("user", TreasuryService.actorEmail());
        if (doc.kind().equals("INVOICE")) {
            if (doc.partnerId() == null) {
                throw new BusinessRuleException("PARTNER_REQUIRED", side.equals(SALE) ? "Choisissez le client." : "Choisissez le fournisseur.");
            }
            String number = sequences.format(prefix(side, "INVOICE") + "-" + doc.issueDate().getYear(), 4);
            p.put("number", number);
            jdbc.update("update trade_documents set number = :number where id = :id and company_id = :company", p);
            doc = doc(side, id);
            if (side.equals(SALE)) {
                checkCreditLimit(doc);
                moveInvoiceStock(doc, false);
                postSaleInvoice(doc, false);
            } else {
                receiveInvoiceStock(doc);
                postPurchaseInvoice(doc, false);
            }
            BigDecimal total = doc.total();
            p.put("status", total.signum() == 0 ? "PAID" : "VALIDATED");
        } else {
            if (side.equals(PURCHASE) && doc.kind().equals("ORDER") && doc.partnerId() == null) {
                throw new BusinessRuleException("PARTNER_REQUIRED", "Choisissez le fournisseur avant d'envoyer la commande.");
            }
            p.put("status", "VALIDATED");
        }
        jdbc.update("""
                update trade_documents set status = :status, validated_at = now(), validated_by = :user, updated_at = now(),
                       version = version + 1 where id = :id and company_id = :company""", p);
        audit.success(side.equals(SALE) ? "SALES_DOCUMENT_VALIDATED" : "PURCHASE_DOCUMENT_VALIDATED", "TradeDocument", id, null,
                Map.of("kind", doc.kind(), "number", String.valueOf(doc.number()), "total", doc.total()));
        return get(side, id);
    }

    /** Vente comptoir : facture créée, validée et encaissée dans une seule transaction. */
    public DocumentDto checkout(SaveDocumentRequest r, PaymentRequest payment) {
        SaveDocumentRequest invoice = new SaveDocumentRequest("INVOICE", r.partnerId(), r.warehouseId(), r.salespersonId(),
                r.issueDate(), r.dueDate(), r.discountRate(), r.notes(), r.lines());
        DocumentDto created = create(SALE, invoice);
        DocumentDto validated = validate(SALE, created.id());
        if (payment != null && payment.amount() != null && payment.amount().signum() > 0) {
            return pay(SALE, validated.id(), payment);
        }
        return validated;
    }

    // ========================================================================= transformation

    public DocumentDto convert(String side, UUID id, String targetKind) {
        Doc doc = doc(side, id);
        boolean allowed = switch (side + ":" + doc.kind() + ":" + targetKind) {
            case "SALE:QUOTE:ORDER", "SALE:QUOTE:INVOICE", "SALE:ORDER:INVOICE",
                 "PURCHASE:REQUEST:ORDER", "PURCHASE:ORDER:INVOICE" -> true;
            default -> false;
        };
        if (!allowed) {
            throw new BusinessRuleException("CONVERSION_NOT_ALLOWED", "Cette transformation n'est pas possible.");
        }
        Set<String> ready = side.equals(PURCHASE) && doc.kind().equals("ORDER")
                ? Set.of("VALIDATED", "PARTIAL", "RECEIVED")
                : side.equals(PURCHASE) ? Set.of("VALIDATED") : Set.of("DRAFT", "VALIDATED");
        if (!ready.contains(doc.status())) {
            throw new BusinessRuleException("NOT_CONVERTIBLE", "CONVERTED".equals(doc.status())
                    ? "Ce document a déjà été transformé." : side.equals(PURCHASE) && doc.kind().equals("REQUEST")
                    ? "La demande d'achat doit d'abord être validée." : "Ce document ne peut plus être transformé.");
        }
        UUID newId = UUID.randomUUID();
        Map<String, Object> p = with(with(company(), "id", newId), "source", id);
        p.put("kind", targetKind);
        p.put("number", targetKind.equals("INVOICE") ? null : sequences.format(prefix(side, targetKind) + "-" + LocalDate.now().getYear(), 4));
        p.put("user", TreasuryService.actorEmail());
        jdbc.update("""
                insert into trade_documents (id, company_id, side, kind, number, customer_id, supplier_id, warehouse_id,
                                             salesperson_id, source_id, issue_date, due_date, discount_rate, notes, created_by)
                select :id, company_id, side, :kind, :number, customer_id, supplier_id, warehouse_id, salesperson_id, id,
                       current_date, due_date, discount_rate, notes, :user
                from trade_documents where id = :source and company_id = :company""", p);
        // Lignes : pour une facture issue d'une commande fournisseur partiellement reçue, on facture ce qui a été reçu.
        boolean receivedOnly = side.equals(PURCHASE) && doc.kind().equals("ORDER") && !doc.status().equals("VALIDATED");
        jdbc.update("""
                insert into trade_lines (id, company_id, document_id, line_no, product_id, description, quantity, unit_price,
                                         discount_rate, tax_rate, net_amount, tax_amount, source_line_id)
                select gen_random_uuid(), company_id, :id, line_no, product_id, description,
                       case when :receivedOnly then processed_qty else quantity end, unit_price, discount_rate, tax_rate,
                       0, 0, id
                from trade_lines where document_id = :source and company_id = :company
                  and (not :receivedOnly or processed_qty > 0)""", with(p, "receivedOnly", receivedOnly));
        recompute(newId);
        jdbc.update("update trade_documents set status = 'CONVERTED', updated_at = now() where id = :source and company_id = :company", p);
        audit.success(side.equals(SALE) ? "SALES_DOCUMENT_CONVERTED" : "PURCHASE_DOCUMENT_CONVERTED", "TradeDocument", id, null,
                Map.of("to", targetKind, "newDocument", newId.toString()));
        return get(side, newId);
    }

    // ========================================================================= annulation

    public DocumentDto cancel(String side, UUID id, CancelRequest r) {
        Doc doc = doc(side, id);
        String reason = r == null ? null : Checks.clean(r.reason());
        if ("CANCELLED".equals(doc.status())) {
            throw new BusinessRuleException("ALREADY_CANCELLED", "Ce document est déjà annulé.");
        }
        if (!"DRAFT".equals(doc.status())) {
            Checks.start().required("reason", reason, "Le motif d'annulation").maxLength("reason", reason, 500, "Le motif")
                    .throwIfInvalid();
        }
        if (Set.of("CREDIT_NOTE", "RECEIPT", "RETURN").contains(doc.kind())) {
            throw new BusinessRuleException("NOT_CANCELLABLE", "Un avoir, une réception ou un retour ne s'annule pas : "
                    + "enregistrez l'opération inverse.");
        }
        if (doc.kind().equals("INVOICE") && !"DRAFT".equals(doc.status())) {
            if (doc.paid().signum() != 0 || doc.credited().signum() != 0) {
                throw new BusinessRuleException("INVOICE_HAS_PAYMENTS", "Cette facture a déjà des paiements ou des avoirs : "
                        + "faites un avoir (retour) plutôt qu'une annulation.");
            }
            if (side.equals(SALE)) {
                moveInvoiceStock(doc, true);
            } else {
                reverseInvoiceReception(doc);
            }
            ledger.reverse("TradeDocument", id, LocalDate.now(), "Annulation " + doc.number() + " : " + reason);
        }
        if (side.equals(PURCHASE) && doc.kind().equals("ORDER") && Set.of("PARTIAL", "RECEIVED").contains(doc.status())) {
            throw new BusinessRuleException("ORDER_RECEIVED", "Des marchandises ont déjà été reçues : faites un retour fournisseur.");
        }
        Map<String, Object> p = with(with(company(), "id", id), "reason", reason);
        jdbc.update("""
                update trade_documents set status = 'CANCELLED', cancel_reason = :reason, updated_at = now(), version = version + 1
                where id = :id and company_id = :company""", p);
        audit.success(side.equals(SALE) ? "SALES_DOCUMENT_CANCELLED" : "PURCHASE_DOCUMENT_CANCELLED", "TradeDocument", id,
                Map.of("status", doc.status()), Map.of("status", "CANCELLED", "reason", reason == null ? "" : reason));
        return get(side, id);
    }

    // ========================================================================= paiements

    public DocumentDto pay(String side, UUID id, PaymentRequest r) {
        Doc doc = doc(side, id);
        if (!doc.kind().equals("INVOICE") || !OPEN_INVOICE.contains(doc.status())) {
            throw new BusinessRuleException("NOT_PAYABLE", "Seule une facture validée non soldée peut recevoir un paiement.");
        }
        BigDecimal due = doc.total().subtract(doc.paid()).subtract(doc.credited());
        Checks.start()
                .rule(r != null && r.amount() != null && r.amount().signum() > 0, "amount", "Le montant doit être positif.")
                .rule(r == null || r.amount() == null || r.amount().compareTo(due) <= 0, "amount",
                        "Le montant dépasse le reste à payer (" + due.toPlainString() + ").")
                .maxLength("reference", r == null ? null : r.reference(), 64, "La référence")
                .throwIfInvalid();
        PaymentMethodService.Method method = methods.require(r.methodId());
        LocalDate date = r.paidOn() == null ? LocalDate.now() : r.paidOn();
        String label = (side.equals(SALE) ? "Encaissement " : "Règlement ") + doc.number() + " — " + doc.partnerName();
        recordPayment(doc, r.amount(), method, Checks.clean(r.reference()), date, r.cashRegisterId(), r.bankAccountId(),
                Checks.clean(r.note()), label, side.equals(SALE) ? "SALE_RECEIPT" : "PURCHASE_PAYMENT");
        refreshStatus(id);
        audit.success(side.equals(SALE) ? "SALES_PAYMENT" : "PURCHASE_PAYMENT", "TradeDocument", id, null,
                Map.of("amount", r.amount(), "method", method.name()));
        return get(side, id);
    }

    /**
     * Enregistre un paiement (positif : règlement normal ; négatif : remboursement), avec ses effets en caisse ou en
     * banque et l'écriture comptable de trésorerie.
     */
    private void recordPayment(Doc doc, BigDecimal amount, PaymentMethodService.Method method, String reference,
                               LocalDate date, UUID registerId, UUID bankAccountId, String note, String label, String cashKind) {
        UUID sessionId = null;
        boolean sale = doc.side().equals(SALE);
        // Sens de la trésorerie : une vente encaissée fait entrer de l'argent, un achat réglé en fait sortir.
        BigDecimal treasuryFlow = sale ? amount : amount.negate();
        if (method.cash()) {
            sessionId = treasury.requireOpenSession(registerId);
            if (treasuryFlow.signum() < 0) {
                BigDecimal available = treasury.session(sessionId).expectedCash();
                if (available.compareTo(treasuryFlow.negate()) < 0) {
                    throw new BusinessRuleException("INSUFFICIENT_CASH", "Espèces insuffisantes dans la caisse : "
                            + available.toPlainString() + " disponibles.");
                }
            }
        }
        UUID paymentId = UUID.randomUUID();
        Map<String, Object> p = with(with(company(), "id", paymentId), "document", doc.id());
        p.put("amount", amount);
        p.put("method", method.id());
        p.put("reference", reference);
        p.put("date", date);
        p.put("session", sessionId);
        p.put("bank", method.cash() ? null : bankAccountId);
        p.put("note", note);
        p.put("user", TreasuryService.actorEmail());
        jdbc.update("""
                insert into payments (id, company_id, document_id, amount, method_id, reference, paid_on, cash_session_id,
                                      bank_account_id, note, user_email)
                values (:id, :company, :document, :amount, :method, :reference, :date, :session, :bank, :note, :user)""", p);
        jdbc.update("update trade_documents set paid = paid + :amount, updated_at = now() where id = :document and company_id = :company", p);
        if (sessionId != null) {
            treasury.record(sessionId, cashKind, treasuryFlow, method.id(), label, doc.number(), paymentId);
        } else if (bankAccountId != null) {
            treasury.recordBank(bankAccountId, date, label, treasuryFlow, reference == null ? doc.number() : reference, paymentId);
        }
        String treasuryAccount = LedgerService.treasuryAccount(method.kind());
        String partnerAccount = sale ? LedgerService.CUSTOMERS : LedgerService.SUPPLIERS;
        BigDecimal a = amount.abs();
        boolean inflow = treasuryFlow.signum() > 0;
        ledger.post(method.cash() ? "CA" : "BQ", date, label, doc.number(), "Payment", paymentId, inflow
                ? List.of(LedgerService.Line.debit(treasuryAccount, a, null), LedgerService.Line.credit(partnerAccount, a, doc.partnerName()))
                : List.of(LedgerService.Line.debit(partnerAccount, a, doc.partnerName()), LedgerService.Line.credit(treasuryAccount, a, null)));
    }

    // ========================================================================= retours

    public DocumentDto returnGoods(String side, UUID invoiceId, ReturnRequest r) {
        Doc invoice = doc(side, invoiceId);
        if (!invoice.kind().equals("INVOICE") || !Set.of("VALIDATED", "PARTIAL", "PAID").contains(invoice.status())) {
            throw new BusinessRuleException("NOT_RETURNABLE", "Un retour se fait à partir d'une facture validée.");
        }
        Checks.start()
                .rule(r != null && r.lines() != null && r.lines().stream().anyMatch(l -> l.quantity() != null && l.quantity().signum() > 0),
                        "lines", "Indiquez au moins une quantité retournée.")
                .required("reason", r == null ? null : r.reason(), "Le motif du retour")
                .maxLength("reason", r == null ? null : r.reason(), 500, "Le motif")
                .throwIfInvalid();
        Map<UUID, Map<String, Object>> invoiceLines = new HashMap<>();
        for (Map<String, Object> l : jdbc.queryForList("""
                select l.*, coalesce((select sum(c.quantity) from trade_lines c join trade_documents cd on cd.id = c.document_id
                                      where c.source_line_id = l.id and cd.kind in ('CREDIT_NOTE', 'RETURN')), 0) as returned
                from trade_lines l where l.document_id = :id and l.company_id = :company""", with(company(), "id", invoiceId))) {
            invoiceLines.put((UUID) l.get("id"), l);
        }
        UUID warehouseId = r.warehouseId() != null ? r.warehouseId() : invoice.warehouseId();
        UUID noteId = UUID.randomUUID();
        String kind = side.equals(SALE) ? "CREDIT_NOTE" : "RETURN";
        String number = sequences.format(prefix(side, kind) + "-" + LocalDate.now().getYear(), 4);
        Map<String, Object> p = with(with(company(), "id", noteId), "source", invoiceId);
        p.put("kind", kind);
        p.put("number", number);
        p.put("reason", r.reason().strip());
        p.put("restock", side.equals(SALE) ? r.restock() : Boolean.TRUE);
        p.put("warehouse", warehouseId);
        p.put("user", TreasuryService.actorEmail());
        jdbc.update("""
                insert into trade_documents (id, company_id, side, kind, number, status, customer_id, supplier_id, warehouse_id,
                                             source_id, discount_rate, notes, restock, created_by, validated_at, validated_by)
                select :id, company_id, side, :kind, :number, 'VALIDATED', customer_id, supplier_id, :warehouse, id,
                       discount_rate, :reason, :restock, :user, now(), :user
                from trade_documents where id = :source and company_id = :company""", p);
        int lineNo = 1;
        for (ReturnLine rl : r.lines()) {
            if (rl.quantity() == null || rl.quantity().signum() <= 0) {
                continue;
            }
            Map<String, Object> source = invoiceLines.get(rl.lineId());
            if (source == null) {
                throw new BusinessRuleException("UNKNOWN_LINE", "Ligne de facture inconnue.");
            }
            BigDecimal remaining = money(source.get("quantity")).subtract(money(source.get("returned")));
            if (rl.quantity().compareTo(remaining) > 0) {
                throw new BusinessRuleException("RETURN_TOO_LARGE", "« " + source.get("description") + " » : au plus "
                        + remaining.stripTrailingZeros().toPlainString() + " peuvent encore être retournés.");
            }
            UUID productId = (UUID) source.get("product_id");
            boolean moveStock = productId != null && stock.tracked(productId) && (side.equals(PURCHASE) || r.restock());
            if (moveStock && warehouseId == null) {
                throw new ValidationException(Map.of("warehouseId", "Choisissez l'entrepôt concerné par le retour."));
            }
            Map<String, Object> q = with(company(), "doc", noteId);
            q.put("no", lineNo++);
            q.put("product", productId);
            q.put("description", source.get("description"));
            q.put("qty", rl.quantity());
            q.put("price", source.get("unit_price"));
            q.put("discount", source.get("discount_rate"));
            q.put("tax", source.get("tax_rate"));
            q.put("sourceLine", rl.lineId());
            q.put("processed", moveStock ? rl.quantity() : BigDecimal.ZERO);
            jdbc.update("""
                    insert into trade_lines (id, company_id, document_id, line_no, product_id, description, quantity, unit_price,
                                             discount_rate, tax_rate, net_amount, tax_amount, processed_qty, source_line_id)
                    values (gen_random_uuid(), :company, :doc, :no, :product, :description, :qty, :price, :discount, :tax, 0, 0,
                            :processed, :sourceLine)""", q);
            if (moveStock) {
                stock.apply(productId, warehouseId, side.equals(SALE) ? rl.quantity() : rl.quantity().negate(),
                        side.equals(SALE) ? "SALE_RETURN" : "PURCHASE_RETURN", (BigDecimal) source.get("unit_price"), number,
                        r.reason().strip());
            }
        }
        recompute(noteId);
        Doc note = doc(side, noteId);
        jdbc.update("update trade_documents set credited = credited + :total, updated_at = now() where id = :id and company_id = :company",
                with(with(company(), "id", invoiceId), "total", note.total()));
        // Écriture inverse de la facture, au prorata des lignes retournées.
        String partnerAccount = side.equals(SALE) ? LedgerService.CUSTOMERS : LedgerService.SUPPLIERS;
        BigDecimal ht = note.total().subtract(note.taxTotal());
        if (side.equals(SALE)) {
            ledger.post("VT", LocalDate.now(), "Avoir " + number + " sur " + invoice.number(), number, "TradeDocument", noteId, List.of(
                    LedgerService.Line.debit(LedgerService.SALES, ht, null),
                    LedgerService.Line.debit(LedgerService.VAT_COLLECTED, note.taxTotal(), null),
                    LedgerService.Line.credit(partnerAccount, note.total(), invoice.partnerName())));
        } else {
            ledger.post("AC", LocalDate.now(), "Retour " + number + " sur " + invoice.number(), number, "TradeDocument", noteId, List.of(
                    LedgerService.Line.debit(partnerAccount, note.total(), invoice.partnerName()),
                    LedgerService.Line.credit(LedgerService.PURCHASES, ht, null),
                    LedgerService.Line.credit(LedgerService.VAT_DEDUCTIBLE, note.taxTotal(), null)));
        }
        // Trop-perçu (vente) ou trop-payé (achat) : remboursement immédiat si demandé.
        Doc refreshed = doc(side, invoiceId);
        BigDecimal overpaid = refreshed.paid().add(refreshed.credited()).subtract(refreshed.total());
        if (r.refund() && overpaid.signum() > 0) {
            PaymentMethodService.Method method = methods.require(r.refundMethodId());
            String label = (side.equals(SALE) ? "Remboursement client " : "Remboursement fournisseur ") + number;
            recordPayment(refreshed, overpaid.negate(), method, number, LocalDate.now(), r.cashRegisterId(), r.bankAccountId(),
                    r.reason().strip(), label, "REFUND");
        }
        refreshStatus(invoiceId);
        audit.success(side.equals(SALE) ? "SALES_RETURN" : "PURCHASE_RETURN", "TradeDocument", invoiceId, null,
                Map.of("number", number, "total", note.total(), "restock", side.equals(SALE) ? r.restock() : true));
        return get(side, noteId);
    }

    // ========================================================================= réception fournisseur

    public DocumentDto receive(UUID orderId, ReceiveRequest r) {
        Doc order = doc(PURCHASE, orderId);
        if (!order.kind().equals("ORDER") || !Set.of("VALIDATED", "PARTIAL").contains(order.status())) {
            throw new BusinessRuleException("NOT_RECEIVABLE", "Seul un bon de commande envoyé et pas entièrement reçu peut être réceptionné.");
        }
        Checks.start()
                .rule(r != null && r.warehouseId() != null, "warehouseId", "Choisissez l'entrepôt de réception.")
                .rule(r != null && r.lines() != null && r.lines().stream().anyMatch(l -> l.quantity() != null && l.quantity().signum() > 0),
                        "lines", "Indiquez au moins une quantité reçue.")
                .throwIfInvalid();
        Map<UUID, Map<String, Object>> lines = new HashMap<>();
        for (Map<String, Object> l : jdbc.queryForList("select * from trade_lines where document_id = :id and company_id = :company",
                with(company(), "id", orderId))) {
            lines.put((UUID) l.get("id"), l);
        }
        UUID receiptId = UUID.randomUUID();
        String number = sequences.format(prefix(PURCHASE, "RECEIPT") + "-" + LocalDate.now().getYear(), 4);
        Map<String, Object> p = with(with(company(), "id", receiptId), "source", orderId);
        p.put("number", number);
        p.put("warehouse", r.warehouseId());
        p.put("notes", Checks.clean(r.reference()));
        p.put("user", TreasuryService.actorEmail());
        jdbc.update("""
                insert into trade_documents (id, company_id, side, kind, number, status, supplier_id, warehouse_id, source_id,
                                             discount_rate, notes, created_by, validated_at, validated_by)
                select :id, company_id, side, 'RECEIPT', :number, 'VALIDATED', supplier_id, :warehouse, id, discount_rate, :notes,
                       :user, now(), :user
                from trade_documents where id = :source and company_id = :company""", p);
        int no = 1;
        for (ReturnLine rl : r.lines()) {
            if (rl.quantity() == null || rl.quantity().signum() <= 0) {
                continue;
            }
            Map<String, Object> line = lines.get(rl.lineId());
            if (line == null) {
                throw new BusinessRuleException("UNKNOWN_LINE", "Ligne de commande inconnue.");
            }
            BigDecimal remaining = money(line.get("quantity")).subtract(money(line.get("processed_qty")));
            if (rl.quantity().compareTo(remaining) > 0) {
                throw new BusinessRuleException("RECEIVE_TOO_MUCH", "« " + line.get("description") + " » : il reste "
                        + remaining.stripTrailingZeros().toPlainString() + " à recevoir.");
            }
            UUID productId = (UUID) line.get("product_id");
            BigDecimal unitCost = netUnitCost(line, order.discountRate());
            Map<String, Object> q = with(company(), "doc", receiptId);
            q.put("no", no++);
            q.put("product", productId);
            q.put("description", line.get("description"));
            q.put("qty", rl.quantity());
            q.put("price", line.get("unit_price"));
            q.put("discount", line.get("discount_rate"));
            q.put("tax", line.get("tax_rate"));
            q.put("sourceLine", rl.lineId());
            jdbc.update("""
                    insert into trade_lines (id, company_id, document_id, line_no, product_id, description, quantity, unit_price,
                                             discount_rate, tax_rate, net_amount, tax_amount, processed_qty, source_line_id)
                    values (gen_random_uuid(), :company, :doc, :no, :product, :description, :qty, :price, :discount, :tax, 0, 0,
                            :qty, :sourceLine)""", q);
            jdbc.update("update trade_lines set processed_qty = processed_qty + :qty where id = :sourceLine and company_id = :company", q);
            if (productId != null && stock.tracked(productId)) {
                updateAverageCost(productId, rl.quantity(), unitCost);
                stock.apply(productId, r.warehouseId(), rl.quantity(), "PURCHASE", unitCost, number, "Réception " + order.number());
            }
        }
        recompute(receiptId);
        Boolean complete = jdbc.queryForObject("""
                select not exists(select 1 from trade_lines where document_id = :id and company_id = :company and processed_qty < quantity)""",
                with(company(), "id", orderId), Boolean.class);
        jdbc.update("update trade_documents set status = :status, warehouse_id = coalesce(warehouse_id, :warehouse), updated_at = now() "
                        + "where id = :id and company_id = :company",
                with(with(with(company(), "id", orderId), "status", Boolean.TRUE.equals(complete) ? "RECEIVED" : "PARTIAL"),
                        "warehouse", r.warehouseId()));
        audit.success("PURCHASE_RECEIVED", "TradeDocument", orderId, null, Map.of("receipt", number));
        return get(PURCHASE, receiptId);
    }

    // ========================================================================= effets stock et comptables

    private void checkCreditLimit(Doc doc) {
        Map<String, Object> row = jdbc.queryForList("""
                select c.credit_limit, coalesce((select sum(d.total - d.paid - d.credited) from trade_documents d
                       where d.customer_id = c.id and d.kind = 'INVOICE' and d.status in ('VALIDATED', 'PARTIAL')), 0) as balance
                from customers c where c.id = :id and c.company_id = :company""", with(company(), "id", doc.partnerId()))
                .stream().findFirst().orElse(Map.of());
        BigDecimal limit = (BigDecimal) row.get("credit_limit");
        if (limit != null) {
            BigDecimal after = money(row.get("balance")).add(doc.total());
            if (after.compareTo(limit) > 0) {
                throw new BusinessRuleException("CREDIT_LIMIT", "Plafond de crédit dépassé pour " + doc.partnerName() + " : encours "
                        + "après facture " + after.toPlainString() + " pour un plafond de " + limit.toPlainString()
                        + ". Encaissez un acompte ou relevez le plafond.");
            }
        }
    }

    /** Sortie de stock d'une facture de vente (ou remise en stock lors de son annulation). */
    private void moveInvoiceStock(Doc doc, boolean reverse) {
        List<Map<String, Object>> lines = jdbc.queryForList("""
                select l.id, l.product_id, l.quantity, l.processed_qty from trade_lines l join products p on p.id = l.product_id
                where l.document_id = :id and l.company_id = :company and p.track_stock""", with(company(), "id", doc.id()));
        if (lines.isEmpty()) {
            return;
        }
        if (doc.warehouseId() == null) {
            throw new ValidationException(Map.of("warehouseId", "Choisissez l'entrepôt d'où sortent les produits."));
        }
        for (Map<String, Object> l : lines) {
            BigDecimal qty = reverse ? money(l.get("processed_qty")) : money(l.get("quantity"));
            if (qty.signum() == 0) {
                continue;
            }
            stock.apply((UUID) l.get("product_id"), doc.warehouseId(), reverse ? qty : qty.negate(), reverse ? "SALE_RETURN" : "SALE",
                    null, doc.number(), reverse ? "Annulation de la facture" : doc.partnerName());
            jdbc.update("update trade_lines set processed_qty = :qty where id = :id and company_id = :company",
                    with(with(company(), "id", l.get("id")), "qty", reverse ? BigDecimal.ZERO : qty));
        }
    }

    /** Facture fournisseur : entre en stock ce qui n'a pas déjà été reçu par la commande d'origine. */
    private void receiveInvoiceStock(Doc doc) {
        List<Map<String, Object>> lines = jdbc.queryForList("""
                select l.*, coalesce(s.quantity - s.processed_qty, null) as source_remaining, s.processed_qty as source_processed
                from trade_lines l join products p on p.id = l.product_id left join trade_lines s on s.id = l.source_line_id
                where l.document_id = :id and l.company_id = :company and p.track_stock""", with(company(), "id", doc.id()));
        for (Map<String, Object> l : lines) {
            BigDecimal qty = money(l.get("quantity"));
            BigDecimal toReceive = l.get("source_line_id") == null ? qty
                    : qty.subtract(money(l.get("source_processed"))).max(BigDecimal.ZERO);
            if (toReceive.signum() == 0) {
                continue;
            }
            if (doc.warehouseId() == null) {
                throw new ValidationException(Map.of("warehouseId", "Choisissez l'entrepôt qui reçoit la marchandise."));
            }
            UUID productId = (UUID) l.get("product_id");
            BigDecimal unitCost = netUnitCost(l, doc.discountRate());
            updateAverageCost(productId, toReceive, unitCost);
            stock.apply(productId, doc.warehouseId(), toReceive, "PURCHASE", unitCost, doc.number(), doc.partnerName());
            Map<String, Object> q = with(with(company(), "id", l.get("id")), "qty", toReceive);
            jdbc.update("update trade_lines set processed_qty = :qty where id = :id and company_id = :company", q);
            if (l.get("source_line_id") != null) {
                jdbc.update("update trade_lines set processed_qty = processed_qty + :qty where id = :src and company_id = :company",
                        with(q, "src", l.get("source_line_id")));
            }
        }
    }

    private void reverseInvoiceReception(Doc doc) {
        List<Map<String, Object>> lines = jdbc.queryForList("""
                select id, product_id, processed_qty, source_line_id from trade_lines
                where document_id = :id and company_id = :company and processed_qty > 0 and product_id is not null""",
                with(company(), "id", doc.id()));
        for (Map<String, Object> l : lines) {
            BigDecimal qty = money(l.get("processed_qty"));
            stock.apply((UUID) l.get("product_id"), doc.warehouseId(), qty.negate(), "PURCHASE_RETURN", null, doc.number(),
                    "Annulation de la facture fournisseur");
            Map<String, Object> q = with(with(company(), "id", l.get("id")), "qty", qty);
            jdbc.update("update trade_lines set processed_qty = 0 where id = :id and company_id = :company", q);
            if (l.get("source_line_id") != null) {
                jdbc.update("update trade_lines set processed_qty = greatest(processed_qty - :qty, 0) where id = :src and company_id = :company",
                        with(q, "src", l.get("source_line_id")));
            }
        }
    }

    /** Coût moyen pondéré : le prix d'achat du produit tient compte du stock existant et de l'entrée. */
    private void updateAverageCost(UUID productId, BigDecimal qty, BigDecimal unitCost) {
        Map<String, Object> p = with(with(company(), "id", productId), "qty", qty);
        p.put("cost", unitCost);
        jdbc.update("""
                update products p set purchase_price = round(
                    case when coalesce(s.q, 0) <= 0 then :cost
                         else (s.q * p.purchase_price + :qty * :cost) / (s.q + :qty) end, 2), updated_at = now()
                from (select coalesce(sum(quantity), 0) as q from stock_levels where product_id = :id) s
                where p.id = :id and p.company_id = :company""", p);
    }

    private static BigDecimal netUnitCost(Map<String, Object> line, BigDecimal globalDiscount) {
        BigDecimal price = money(line.get("unit_price"));
        BigDecimal d = money(line.get("discount_rate"));
        BigDecimal factor = BigDecimal.ONE.subtract(d.divide(HUNDRED, 6, RoundingMode.HALF_UP))
                .multiply(BigDecimal.ONE.subtract(globalDiscount.divide(HUNDRED, 6, RoundingMode.HALF_UP)));
        return price.multiply(factor).setScale(2, RoundingMode.HALF_UP);
    }

    private void postSaleInvoice(Doc doc, boolean reverse) {
        BigDecimal ht = doc.total().subtract(doc.taxTotal());
        boolean services = Boolean.TRUE.equals(jdbc.queryForObject("""
                select coalesce(bool_and(p.id is null or not p.track_stock), false) from trade_lines l
                left join products p on p.id = l.product_id where l.document_id = :id""", with(company(), "id", doc.id()), Boolean.class));
        ledger.post("VT", doc.issueDate(), "Facture " + doc.number() + " — " + doc.partnerName(), doc.number(), "TradeDocument",
                doc.id(), List.of(
                        LedgerService.Line.debit(LedgerService.CUSTOMERS, doc.total(), doc.partnerName()),
                        LedgerService.Line.credit(services ? "706" : LedgerService.SALES, ht, null),
                        LedgerService.Line.credit(LedgerService.VAT_COLLECTED, doc.taxTotal(), null)));
    }

    private void postPurchaseInvoice(Doc doc, boolean reverse) {
        BigDecimal ht = doc.total().subtract(doc.taxTotal());
        ledger.post("AC", doc.issueDate(), "Facture fournisseur " + doc.number() + " — " + doc.partnerName(), doc.number(),
                "TradeDocument", doc.id(), List.of(
                        LedgerService.Line.debit(LedgerService.PURCHASES, ht, null),
                        LedgerService.Line.debit(LedgerService.VAT_DEDUCTIBLE, doc.taxTotal(), null),
                        LedgerService.Line.credit(LedgerService.SUPPLIERS, doc.total(), doc.partnerName())));
    }

    private void refreshStatus(UUID id) {
        jdbc.update("""
                update trade_documents set status = case
                        when total - paid - credited <= 0 then 'PAID'
                        when paid > 0 or credited > 0 then 'PARTIAL'
                        else 'VALIDATED' end, updated_at = now(), version = version + 1
                where id = :id and company_id = :company and kind = 'INVOICE' and status in ('VALIDATED', 'PARTIAL', 'PAID')""",
                with(company(), "id", id));
    }

    // ========================================================================= calcul des montants

    private record PricedLine(UUID productId, String description, BigDecimal quantity, BigDecimal unitPrice,
                              BigDecimal discountRate, BigDecimal taxRate) {
    }

    private List<PricedLine> price(String side, List<LineInput> inputs, BigDecimal globalDiscount) {
        if (inputs == null || inputs.isEmpty()) {
            throw new ValidationException(Map.of("lines", "Ajoutez au moins une ligne."));
        }
        List<PricedLine> result = new ArrayList<>();
        Map<String, String> errors = new java.util.LinkedHashMap<>();
        int i = 0;
        for (LineInput in : inputs) {
            i++;
            if (in == null) {
                continue;
            }
            Map<String, Object> product = in.productId() == null ? null : jdbc.queryForList("""
                    select name, sale_price, purchase_price, tax_rate, active from products where id = :id and company_id = :company""",
                    with(company(), "id", in.productId())).stream().findFirst()
                    .orElseThrow(() -> new NotFoundException("Produit"));
            String description = Checks.clean(in.description()) != null ? in.description().strip()
                    : product == null ? null : (String) product.get("name");
            BigDecimal unitPrice = in.unitPrice() != null ? in.unitPrice()
                    : product == null ? null : money(product.get(side.equals(SALE) ? "sale_price" : "purchase_price"));
            BigDecimal tax = in.taxRate() != null ? in.taxRate() : product == null ? BigDecimal.ZERO : money(product.get("tax_rate"));
            BigDecimal discount = in.discountRate() == null ? BigDecimal.ZERO : in.discountRate();
            if (description == null) {
                errors.putIfAbsent("lines", "Ligne " + i + " : choisissez un produit ou saisissez un libellé.");
            } else if (description.length() > 255) {
                errors.putIfAbsent("lines", "Ligne " + i + " : libellé trop long.");
            }
            if (in.quantity() == null || in.quantity().signum() <= 0) {
                errors.putIfAbsent("lines", "Ligne " + i + " : la quantité doit être positive.");
            }
            if (unitPrice == null || unitPrice.signum() < 0) {
                errors.putIfAbsent("lines", "Ligne " + i + " : prix unitaire invalide.");
            }
            if (discount.signum() < 0 || discount.compareTo(HUNDRED) > 0 || tax.signum() < 0 || tax.compareTo(HUNDRED) > 0) {
                errors.putIfAbsent("lines", "Ligne " + i + " : remise et taxe entre 0 et 100 %.");
            }
            if (product != null && !Boolean.TRUE.equals(product.get("active"))) {
                errors.putIfAbsent("lines", "« " + product.get("name") + " » est archivé.");
            }
            result.add(new PricedLine(in.productId(), description, in.quantity(), unitPrice, discount, tax));
        }
        if (globalDiscount != null && (globalDiscount.signum() < 0 || globalDiscount.compareTo(HUNDRED) > 0)) {
            errors.putIfAbsent("discountRate", "La remise globale doit être comprise entre 0 et 100 %.");
        }
        if (!errors.isEmpty()) {
            throw new ValidationException(errors);
        }
        return result;
    }

    private void writeLines(UUID documentId, List<PricedLine> lines) {
        int no = 1;
        for (PricedLine l : lines) {
            Map<String, Object> q = with(company(), "doc", documentId);
            q.put("no", no++);
            q.put("product", l.productId());
            q.put("description", l.description());
            q.put("qty", l.quantity());
            q.put("price", l.unitPrice());
            q.put("discount", l.discountRate());
            q.put("tax", l.taxRate());
            jdbc.update("""
                    insert into trade_lines (id, company_id, document_id, line_no, product_id, description, quantity, unit_price,
                                             discount_rate, tax_rate, net_amount, tax_amount)
                    values (gen_random_uuid(), :company, :doc, :no, :product, :description, :qty, :price, :discount, :tax, 0, 0)""", q);
        }
        recompute(documentId);
    }

    /**
     * Recalcule les montants des lignes et du document : remise de ligne, puis remise globale, puis taxe ligne à ligne.
     * Total = sous-total HT − remise globale + taxes.
     */
    private void recompute(UUID documentId) {
        Map<String, Object> p = with(company(), "id", documentId);
        jdbc.update("""
                update trade_lines set net_amount = round(quantity * unit_price * (1 - discount_rate / 100), 2)
                where document_id = :id and company_id = :company""", p);
        jdbc.update("""
                update trade_lines l set tax_amount = round(l.net_amount * (1 - d.discount_rate / 100) * l.tax_rate / 100, 2)
                from trade_documents d where d.id = l.document_id and l.document_id = :id and l.company_id = :company""", p);
        jdbc.update("""
                update trade_documents d set
                    subtotal = t.net, discount_total = round(t.net * d.discount_rate / 100, 2), tax_total = t.tax,
                    total = t.net - round(t.net * d.discount_rate / 100, 2) + t.tax
                from (select coalesce(sum(net_amount), 0) as net, coalesce(sum(tax_amount), 0) as tax from trade_lines
                      where document_id = :id) t
                where d.id = :id and d.company_id = :company""", p);
    }

    private BigDecimal totals(UUID id) {
        return jdbc.queryForObject("select total from trade_documents where id = :id and company_id = :company",
                with(company(), "id", id), BigDecimal.class);
    }

    // ========================================================================= utilitaires

    private void validateHeader(String side, String kind, SaveDocumentRequest r) {
        Checks c = Checks.start().maxLength("notes", r.notes(), 1000, "Les notes")
                .rule(r.dueDate() == null || r.issueDate() == null || !r.dueDate().isBefore(r.issueDate()), "dueDate",
                        "L'échéance ne peut pas précéder la date du document.");
        if (side.equals(SALE)) {
            c.rule(r.partnerId() != null, "partnerId", "Choisissez le client.");
        } else if (!kind.equals("REQUEST")) {
            c.rule(r.partnerId() != null, "partnerId", "Choisissez le fournisseur.");
        }
        if (r.partnerId() != null) {
            String table = side.equals(SALE) ? "customers" : "suppliers";
            c.rule(Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from " + table
                    + " where id = :id and company_id = :company and active)", with(company(), "id", r.partnerId()), Boolean.class)),
                    "partnerId", side.equals(SALE) ? "Client inconnu ou archivé." : "Fournisseur inconnu ou archivé.");
        }
        if (r.warehouseId() != null) {
            c.rule(Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from warehouses where id = :id and company_id = :company and active)",
                    with(company(), "id", r.warehouseId()), Boolean.class)), "warehouseId", "Entrepôt inconnu ou fermé.");
        }
        if (r.salespersonId() != null) {
            c.rule(Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from users where id = :id and company_id = :company)",
                    with(company(), "id", r.salespersonId()), Boolean.class)), "salespersonId", "Commercial inconnu.");
        }
        c.throwIfInvalid();
    }

    private Map<String, Object> header(String side, UUID id, SaveDocumentRequest r) {
        Map<String, Object> p = with(with(company(), "id", id), "side", side);
        p.put("customer", side.equals(SALE) ? r.partnerId() : null);
        p.put("supplier", side.equals(PURCHASE) ? r.partnerId() : null);
        p.put("warehouse", r.warehouseId());
        p.put("salesperson", r.salespersonId());
        p.put("issueDate", r.issueDate() == null ? LocalDate.now() : r.issueDate());
        p.put("dueDate", r.dueDate());
        p.put("discountRate", r.discountRate() == null ? BigDecimal.ZERO : r.discountRate());
        p.put("notes", Checks.clean(r.notes()));
        return p;
    }

    private record Doc(UUID id, String side, String kind, String number, String status, UUID partnerId, String partnerName,
                       UUID warehouseId, LocalDate issueDate, BigDecimal discountRate, BigDecimal taxTotal, BigDecimal total,
                       BigDecimal paid, BigDecimal credited) {
    }

    private Doc doc(String side, UUID id) {
        // Verrou de ligne : deux paiements simultanés sur la même facture sont sérialisés.
        return jdbc.query("""
                select d.*, coalesce(c.name, s.name) as partner_name from trade_documents d
                left join customers c on c.id = d.customer_id left join suppliers s on s.id = d.supplier_id
                where d.id = :id and d.company_id = :company and d.side = :side for update of d""",
                with(with(company(), "id", id), "side", side), (rs, i) -> new Doc(Rows.uuid(rs, "id"), rs.getString("side"),
                        rs.getString("kind"), rs.getString("number"), rs.getString("status"),
                        rs.getObject("customer_id") != null ? Rows.uuid(rs, "customer_id") : Rows.uuid(rs, "supplier_id"),
                        rs.getString("partner_name"), Rows.uuid(rs, "warehouse_id"), Rows.date(rs, "issue_date"),
                        Rows.money(rs, "discount_rate"), Rows.money(rs, "tax_total"), Rows.money(rs, "total"),
                        Rows.money(rs, "paid"), Rows.money(rs, "credited"))).stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Document"));
    }

    static String prefix(String side, String kind) {
        return switch (side + ":" + kind) {
            case "SALE:QUOTE" -> "DEV";
            case "SALE:ORDER" -> "CMD";
            case "SALE:INVOICE" -> "FAC";
            case "SALE:CREDIT_NOTE" -> "AV";
            case "PURCHASE:REQUEST" -> "DA";
            case "PURCHASE:ORDER" -> "BC";
            case "PURCHASE:RECEIPT" -> "BR";
            case "PURCHASE:INVOICE" -> "FF";
            case "PURCHASE:RETURN" -> "RF";
            default -> "DOC";
        };
    }

    private static int year(LocalDate date) {
        return (date == null ? LocalDate.now() : date).getYear();
    }

    static BigDecimal due(String kind, BigDecimal total, BigDecimal paid, BigDecimal credited) {
        return "INVOICE".equals(kind) ? total.subtract(paid).subtract(credited).max(BigDecimal.ZERO) : BigDecimal.ZERO;
    }

    private static BigDecimal money(Object v) {
        return v == null ? BigDecimal.ZERO : (BigDecimal) v;
    }

    private static LocalDate localDate(Object v) {
        return v == null ? null : v instanceof java.sql.Date d ? d.toLocalDate() : (LocalDate) v;
    }

    private static java.time.Instant instant(Object v) {
        return v == null ? null : v instanceof java.sql.Timestamp t ? t.toInstant()
                : v instanceof java.time.OffsetDateTime o ? o.toInstant() : (java.time.Instant) v;
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
