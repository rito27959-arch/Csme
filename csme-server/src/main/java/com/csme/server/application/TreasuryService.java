package com.csme.server.application;

import static com.csme.server.application.PartnerService.company;
import static com.csme.server.application.PartnerService.with;

import com.csme.server.domain.error.BusinessRuleException;
import com.csme.server.domain.error.ConflictException;
import com.csme.server.domain.error.NotFoundException;
import com.csme.server.domain.rules.Checks;
import com.csme.server.infrastructure.security.CurrentActor;
import com.csme.shared.dto.CashDtos.BankAccountDto;
import com.csme.shared.dto.CashDtos.BankTransactionDto;
import com.csme.shared.dto.CashDtos.BankTransactionRequest;
import com.csme.shared.dto.CashDtos.CashOperationDto;
import com.csme.shared.dto.CashDtos.CashOperationRequest;
import com.csme.shared.dto.CashDtos.CashRegisterDto;
import com.csme.shared.dto.CashDtos.CashSessionDto;
import com.csme.shared.dto.CashDtos.CloseSessionRequest;
import com.csme.shared.dto.CashDtos.MethodTotal;
import com.csme.shared.dto.CashDtos.OpenSessionRequest;
import com.csme.shared.dto.CashDtos.SaveBankAccountRequest;
import com.csme.shared.dto.CashDtos.SaveCashRegisterRequest;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Trésorerie : caisses (ouverture avec fond de caisse, opérations, clôture avec écart théorique / réel)
 * et comptes bancaires (mouvements, rapprochement).
 */
@Service
@Transactional
public class TreasuryService {

    private static final Set<String> MANUAL = Set.of("RECEIPT", "DISBURSEMENT", "WITHDRAWAL", "DEPOSIT");

    private final NamedParameterJdbcTemplate jdbc;
    private final PaymentMethodService methods;
    private final LedgerService ledger;
    private final AuditService audit;

    public TreasuryService(NamedParameterJdbcTemplate jdbc, PaymentMethodService methods, LedgerService ledger,
                           AuditService audit) {
        this.jdbc = jdbc;
        this.methods = methods;
        this.ledger = ledger;
        this.audit = audit;
    }

    // ------------------------------------------------------------------------- caisses

    @Transactional(readOnly = true)
    public List<CashRegisterDto> registers() {
        return jdbc.query("""
                select r.id, r.name, r.agency_id, a.name as agency_name, r.active, s.id as session_id, s.opened_by, s.opened_at,
                       case when s.id is null then null else s.opening_float + coalesce((
                           select sum(o.amount) from cash_operations o join payment_methods m on m.id = o.method_id
                           where o.session_id = s.id and m.kind = 'CASH'), 0) end as current_cash
                from cash_registers r join agencies a on a.id = r.agency_id
                left join cash_sessions s on s.register_id = r.id and s.status = 'OPEN'
                where r.company_id = :company order by lower(r.name)""", company(), (rs, i) -> new CashRegisterDto(
                Rows.uuid(rs, "id"), rs.getString("name"), Rows.uuid(rs, "agency_id"), rs.getString("agency_name"),
                rs.getBoolean("active"), Rows.uuid(rs, "session_id"), rs.getString("opened_by"), Rows.instant(rs, "opened_at"),
                Rows.nullableMoney(rs, "current_cash")));
    }

    public CashRegisterDto createRegister(SaveCashRegisterRequest r) {
        String name = r == null ? null : Checks.clean(r.name());
        Checks c = Checks.start().required("name", name, "Le nom").maxLength("name", name, 120, "Le nom")
                .rule(r != null && r.agencyId() != null, "agencyId", "Choisissez l'agence.");
        if (r != null && r.agencyId() != null) {
            c.rule(Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from agencies where id = :id and company_id = :company)",
                    with(company(), "id", r.agencyId()), Boolean.class)), "agencyId", "Agence inconnue.");
        }
        c.throwIfInvalid();
        if (Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select 1 from cash_registers where company_id = :company and lower(name) = lower(:name))",
                with(company(), "name", name), Boolean.class))) {
            throw new ConflictException("Une caisse porte déjà le nom « " + name + " ».");
        }
        UUID id = UUID.randomUUID();
        Map<String, Object> p = with(with(company(), "id", id), "name", name);
        p.put("agency", r.agencyId());
        jdbc.update("insert into cash_registers (id, company_id, agency_id, name) values (:id, :company, :agency, :name)", p);
        audit.success("CASH_REGISTER_CREATED", "CashRegister", id, null, Map.of("name", name));
        return registers().stream().filter(x -> x.id().equals(id)).findFirst().orElseThrow();
    }

    public CashSessionDto open(UUID registerId, OpenSessionRequest r) {
        CashRegisterDto register = register(registerId);
        if (!register.active()) {
            throw new BusinessRuleException("REGISTER_INACTIVE", "Cette caisse est désactivée.");
        }
        if (register.openSessionId() != null) {
            throw new BusinessRuleException("SESSION_ALREADY_OPEN", "La caisse « " + register.name() + " » est déjà ouverte par "
                    + register.openedBy() + ".");
        }
        BigDecimal opening = r == null || r.openingFloat() == null ? BigDecimal.ZERO : r.openingFloat();
        Checks.start().rule(opening.signum() >= 0, "openingFloat", "Le fond de caisse ne peut pas être négatif.").throwIfInvalid();
        UUID id = UUID.randomUUID();
        Map<String, Object> p = with(with(company(), "id", id), "register", registerId);
        p.put("user", actorEmail());
        p.put("float", opening);
        jdbc.update("""
                insert into cash_sessions (id, company_id, register_id, opened_by, opening_float)
                values (:id, :company, :register, :user, :float)""", p);
        audit.success("CASH_SESSION_OPENED", "CashSession", id, null, Map.of("register", register.name(), "openingFloat", opening));
        return session(id);
    }

    public CashSessionDto close(UUID sessionId, CloseSessionRequest r) {
        CashSessionDto s = session(sessionId);
        if (!"OPEN".equals(s.status())) {
            throw new BusinessRuleException("SESSION_CLOSED", "Cette session de caisse est déjà clôturée.");
        }
        Checks.start().rule(r != null && r.countedCash() != null && r.countedCash().signum() >= 0, "countedCash",
                        "Saisissez le montant compté dans le tiroir.")
                .maxLength("note", r == null ? null : r.note(), 500, "La note")
                .rule(r == null || r.countedCash() == null || r.countedCash().compareTo(s.expectedCash()) == 0
                        || Checks.clean(r.note()) != null, "note", "Expliquez l'écart de caisse.")
                .throwIfInvalid();
        BigDecimal diff = r.countedCash().subtract(s.expectedCash());
        Map<String, Object> p = with(company(), "id", sessionId);
        p.put("user", actorEmail());
        p.put("expected", s.expectedCash());
        p.put("counted", r.countedCash());
        p.put("diff", diff);
        p.put("note", Checks.clean(r.note()));
        jdbc.update("""
                update cash_sessions set status = 'CLOSED', closed_at = now(), closed_by = :user, expected_cash = :expected,
                       counted_cash = :counted, difference = :diff, closing_note = :note
                where id = :id and company_id = :company and status = 'OPEN'""", p);
        if (diff.signum() != 0) {
            // Écart de caisse : produit ou charge divers.
            ledger.post("CA", LocalDate.now(), "Écart de caisse " + s.registerName(), null, "CashSession", sessionId,
                    diff.signum() > 0
                            ? List.of(LedgerService.Line.debit(LedgerService.CASH, diff, null),
                                      LedgerService.Line.credit(LedgerService.OTHER_INCOME, diff, null))
                            : List.of(LedgerService.Line.debit(LedgerService.OTHER_EXPENSES, diff.negate(), null),
                                      LedgerService.Line.credit(LedgerService.CASH, diff.negate(), null)));
        }
        audit.success("CASH_SESSION_CLOSED", "CashSession", sessionId, null,
                Map.of("expected", s.expectedCash(), "counted", r.countedCash(), "difference", diff));
        return session(sessionId);
    }

    @Transactional(readOnly = true)
    public List<CashSessionDto> sessions(UUID registerId) {
        List<UUID> ids = jdbc.queryForList("""
                select id from cash_sessions where company_id = :company and (cast(:register as uuid) is null or register_id = :register)
                order by opened_at desc limit 100""", with(company(), "register", registerId), UUID.class);
        return ids.stream().map(this::session).toList();
    }

    @Transactional(readOnly = true)
    public CashSessionDto session(UUID id) {
        Map<String, Object> p = with(company(), "id", id);
        List<MethodTotal> byMethod = jdbc.query("""
                select m.name, m.kind, sum(o.amount) as total from cash_operations o join payment_methods m on m.id = o.method_id
                where o.session_id = :id and o.company_id = :company group by m.name, m.kind order by m.name""", p,
                (rs, i) -> new MethodTotal(rs.getString(1), rs.getString(2), Rows.money(rs, "total")));
        return jdbc.query("""
                select s.*, r.name as register_name,
                       coalesce((select sum(o.amount) from cash_operations o where o.session_id = s.id and o.amount > 0), 0) as receipts,
                       coalesce((select -sum(o.amount) from cash_operations o where o.session_id = s.id and o.amount < 0), 0) as disbursements,
                       s.opening_float + coalesce((select sum(o.amount) from cash_operations o join payment_methods m on m.id = o.method_id
                                                   where o.session_id = s.id and m.kind = 'CASH'), 0) as live_expected
                from cash_sessions s join cash_registers r on r.id = s.register_id
                where s.id = :id and s.company_id = :company""", p, (rs, i) -> new CashSessionDto(
                Rows.uuid(rs, "id"), Rows.uuid(rs, "register_id"), rs.getString("register_name"), rs.getString("status"),
                Rows.instant(rs, "opened_at"), rs.getString("opened_by"), Rows.money(rs, "opening_float"),
                Rows.instant(rs, "closed_at"), rs.getString("closed_by"),
                "OPEN".equals(rs.getString("status")) ? Rows.money(rs, "live_expected") : Rows.money(rs, "expected_cash"),
                Rows.nullableMoney(rs, "counted_cash"), Rows.nullableMoney(rs, "difference"), rs.getString("closing_note"),
                Rows.money(rs, "receipts"), Rows.money(rs, "disbursements"), byMethod)).stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Session de caisse"));
    }

    @Transactional(readOnly = true)
    public List<CashOperationDto> operations(UUID sessionId) {
        return jdbc.query("""
                select o.*, m.name as method, m.kind as method_kind from cash_operations o join payment_methods m on m.id = o.method_id
                where o.session_id = :id and o.company_id = :company order by o.occurred_at desc""", with(company(), "id", sessionId),
                (rs, i) -> new CashOperationDto(Rows.uuid(rs, "id"), rs.getString("kind"), Rows.money(rs, "amount"),
                        rs.getString("method"), rs.getString("method_kind"), rs.getString("label"), rs.getString("reference"),
                        rs.getString("user_email"), Rows.instant(rs, "occurred_at")));
    }

    /** Opération manuelle sur la caisse ouverte. */
    public CashOperationDto manualOperation(UUID registerId, CashOperationRequest r) {
        Checks.start()
                .rule(r != null && r.kind() != null && MANUAL.contains(r.kind()), "kind", "Type d'opération inconnu.")
                .rule(r != null && r.amount() != null && r.amount().signum() > 0, "amount", "Le montant doit être positif.")
                .required("label", r == null ? null : r.label(), "Le libellé")
                .maxLength("label", r == null ? null : r.label(), 255, "Le libellé")
                .throwIfInvalid();
        PaymentMethodService.Method method = methods.require(r.methodId());
        BigDecimal signed = r.kind().equals("RECEIPT") || r.kind().equals("DEPOSIT") ? r.amount() : r.amount().negate();
        UUID sessionId = requireOpenSession(registerId);
        if (signed.signum() < 0 && method.cash()) {
            BigDecimal available = session(sessionId).expectedCash();
            if (available.compareTo(r.amount()) < 0) {
                throw new BusinessRuleException("INSUFFICIENT_CASH", "Espèces insuffisantes dans la caisse : "
                        + available.toPlainString() + " disponibles.");
            }
        }
        UUID id = record(sessionId, r.kind(), signed, method.id(), r.label().strip(), Checks.clean(r.reference()), null);
        String treasury = LedgerService.treasuryAccount(method.kind());
        String counterpart = switch (r.kind()) {
            case "RECEIPT" -> LedgerService.OTHER_INCOME;
            case "DISBURSEMENT" -> LedgerService.OTHER_EXPENSES;
            default -> LedgerService.TRANSFERS;
        };
        ledger.post("CA", LocalDate.now(), r.label().strip(), Checks.clean(r.reference()), "CashOperation", id, signed.signum() > 0
                ? List.of(LedgerService.Line.debit(treasury, r.amount(), null), LedgerService.Line.credit(counterpart, r.amount(), null))
                : List.of(LedgerService.Line.debit(counterpart, r.amount(), null), LedgerService.Line.credit(treasury, r.amount(), null)));
        audit.success("CASH_OPERATION", "CashSession", sessionId, null, Map.of("kind", r.kind(), "amount", signed));
        return operations(sessionId).stream().filter(o -> o.id().equals(id)).findFirst().orElseThrow();
    }

    /** Session ouverte de la caisse, sinon erreur explicite (règle : pas d'encaissement en espèces sans caisse ouverte). */
    public UUID requireOpenSession(UUID registerId) {
        if (registerId == null) {
            throw new com.csme.server.domain.error.ValidationException(Map.of("cashRegisterId",
                    "Choisissez la caisse qui encaisse ou décaisse."));
        }
        CashRegisterDto r = register(registerId);
        if (r.openSessionId() == null) {
            throw new BusinessRuleException("REGISTER_CLOSED", "La caisse « " + r.name() + " » n'est pas ouverte.");
        }
        return r.openSessionId();
    }

    /** Écrit une opération de caisse (appelé aussi par les paiements de factures et les dépenses). */
    public UUID record(UUID sessionId, String kind, BigDecimal signedAmount, UUID methodId, String label, String reference,
                       UUID paymentId) {
        UUID id = UUID.randomUUID();
        Map<String, Object> p = with(with(company(), "id", id), "session", sessionId);
        p.put("kind", kind);
        p.put("amount", signedAmount);
        p.put("method", methodId);
        p.put("label", label.length() > 255 ? label.substring(0, 255) : label);
        p.put("reference", reference);
        p.put("payment", paymentId);
        p.put("user", actorEmail());
        jdbc.update("""
                insert into cash_operations (id, company_id, session_id, kind, amount, method_id, label, reference, payment_id, user_email)
                values (:id, :company, :session, :kind, :amount, :method, :label, :reference, :payment, :user)""", p);
        return id;
    }

    private CashRegisterDto register(UUID id) {
        return registers().stream().filter(r -> r.id().equals(id)).findFirst().orElseThrow(() -> new NotFoundException("Caisse"));
    }

    // ------------------------------------------------------------------------- banque

    @Transactional(readOnly = true)
    public List<BankAccountDto> bankAccounts() {
        return jdbc.query("""
                select b.*,
                       b.opening_balance + coalesce((select sum(t.amount) from bank_transactions t where t.account_id = b.id), 0) as balance,
                       b.opening_balance + coalesce((select sum(t.amount) from bank_transactions t where t.account_id = b.id and t.reconciled), 0) as rec,
                       (select count(*) from bank_transactions t where t.account_id = b.id and not t.reconciled) as pending
                from bank_accounts b where b.company_id = :company order by lower(b.name)""", company(), (rs, i) -> new BankAccountDto(
                Rows.uuid(rs, "id"), rs.getString("name"), rs.getString("bank"), rs.getString("account_number"),
                Rows.money(rs, "opening_balance"), Rows.money(rs, "balance"), Rows.money(rs, "rec"), rs.getLong("pending"),
                rs.getBoolean("active")));
    }

    public BankAccountDto createBankAccount(SaveBankAccountRequest r) {
        String name = r == null ? null : Checks.clean(r.name());
        Checks.start().required("name", name, "Le nom").maxLength("name", name, 120, "Le nom")
                .maxLength("bank", r == null ? null : r.bank(), 120, "La banque")
                .maxLength("accountNumber", r == null ? null : r.accountNumber(), 64, "Le numéro de compte")
                .throwIfInvalid();
        if (Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select 1 from bank_accounts where company_id = :company and lower(name) = lower(:name))",
                with(company(), "name", name), Boolean.class))) {
            throw new ConflictException("Un compte porte déjà le nom « " + name + " ».");
        }
        UUID id = UUID.randomUUID();
        Map<String, Object> p = with(with(company(), "id", id), "name", name);
        p.put("bank", Checks.clean(r.bank()));
        p.put("number", Checks.clean(r.accountNumber()));
        p.put("opening", r.openingBalance() == null ? BigDecimal.ZERO : r.openingBalance());
        jdbc.update("""
                insert into bank_accounts (id, company_id, name, bank, account_number, opening_balance)
                values (:id, :company, :name, :bank, :number, :opening)""", p);
        audit.success("BANK_ACCOUNT_CREATED", "BankAccount", id, null, Map.of("name", name));
        return bankAccounts().stream().filter(b -> b.id().equals(id)).findFirst().orElseThrow();
    }

    @Transactional(readOnly = true)
    public List<BankTransactionDto> bankTransactions(UUID accountId) {
        requireBank(accountId);
        return jdbc.query("""
                select * from bank_transactions where account_id = :id and company_id = :company
                order by occurred_on desc, created_at desc limit 500""", with(company(), "id", accountId),
                (rs, i) -> new BankTransactionDto(Rows.uuid(rs, "id"), Rows.date(rs, "occurred_on"), rs.getString("label"),
                        Rows.money(rs, "amount"), rs.getString("reference"), rs.getBoolean("reconciled")));
    }

    /** Mouvement saisi depuis le relevé (frais bancaires, agios, virement reçu non rattaché…). */
    public BankTransactionDto addBankTransaction(UUID accountId, BankTransactionRequest r) {
        requireBank(accountId);
        Checks.start().required("label", r == null ? null : r.label(), "Le libellé")
                .rule(r != null && r.amount() != null && r.amount().signum() != 0, "amount", "Saisissez un montant (négatif pour un débit).")
                .throwIfInvalid();
        LocalDate date = r.occurredOn() == null ? LocalDate.now() : r.occurredOn();
        UUID id = recordBank(accountId, date, r.label().strip(), r.amount(), Checks.clean(r.reference()), null);
        BigDecimal a = r.amount().abs();
        ledger.post("BQ", date, r.label().strip(), Checks.clean(r.reference()), "BankTransaction", id, r.amount().signum() > 0
                ? List.of(LedgerService.Line.debit(LedgerService.BANK, a, null), LedgerService.Line.credit(LedgerService.OTHER_INCOME, a, null))
                : List.of(LedgerService.Line.debit("631", a, null), LedgerService.Line.credit(LedgerService.BANK, a, null)));
        return bankTransactions(accountId).stream().filter(t -> t.id().equals(id)).findFirst().orElseThrow();
    }

    public BankAccountDto reconcile(UUID accountId, List<UUID> ids) {
        requireBank(accountId);
        if (ids != null && !ids.isEmpty()) {
            Map<String, Object> p = with(with(company(), "account", accountId), "ids", ids);
            jdbc.update("""
                    update bank_transactions set reconciled = true, reconciled_at = now()
                    where company_id = :company and account_id = :account and id in (:ids)""", p);
            audit.success("BANK_RECONCILED", "BankAccount", accountId, null, Map.of("transactions", ids.size()));
        }
        return bankAccounts().stream().filter(b -> b.id().equals(accountId)).findFirst().orElseThrow();
    }

    public UUID recordBank(UUID accountId, LocalDate date, String label, BigDecimal amount, String reference, UUID paymentId) {
        requireBank(accountId);
        UUID id = UUID.randomUUID();
        Map<String, Object> p = with(with(company(), "id", id), "account", accountId);
        p.put("date", date);
        p.put("label", label.length() > 255 ? label.substring(0, 255) : label);
        p.put("amount", amount);
        p.put("reference", reference);
        p.put("payment", paymentId);
        jdbc.update("""
                insert into bank_transactions (id, company_id, account_id, occurred_on, label, amount, reference, payment_id)
                values (:id, :company, :account, :date, :label, :amount, :reference, :payment)""", p);
        return id;
    }

    private void requireBank(UUID id) {
        if (id == null || !Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select 1 from bank_accounts where id = :id and company_id = :company)", with(company(), "id", id),
                Boolean.class))) {
            throw new NotFoundException("Compte bancaire");
        }
    }

    static String actorEmail() {
        return CurrentActor.current().map(CurrentActor::email).orElse("système");
    }
}
