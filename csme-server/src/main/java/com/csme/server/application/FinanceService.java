package com.csme.server.application;

import static com.csme.server.application.PartnerService.company;
import static com.csme.server.application.PartnerService.with;

import com.csme.server.domain.error.BusinessRuleException;
import com.csme.server.domain.rules.Checks;
import com.csme.shared.dto.FinanceDtos.AgingLine;
import com.csme.shared.dto.FinanceDtos.BudgetDto;
import com.csme.shared.dto.FinanceDtos.ExpenseCategory;
import com.csme.shared.dto.FinanceDtos.ExpenseDto;
import com.csme.shared.dto.FinanceDtos.ExpenseRequest;
import com.csme.shared.dto.FinanceDtos.FinanceOverview;
import com.csme.shared.dto.FinanceDtos.MonthAmount;
import com.csme.shared.dto.FinanceDtos.SaveBudgetRequest;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Dépenses, budgets, échéanciers clients / fournisseurs et synthèse de trésorerie. */
@Service
@Transactional
public class FinanceService {

    /** Catégories de dépenses et compte de charge associé. */
    public static final List<ExpenseCategory> CATEGORIES = List.of(
            new ExpenseCategory("Loyer", "622"),
            new ExpenseCategory("Eau et électricité", "605"),
            new ExpenseCategory("Fournitures de bureau", "605"),
            new ExpenseCategory("Carburant et transport", "612"),
            new ExpenseCategory("Entretien et réparations", "624"),
            new ExpenseCategory("Publicité et marketing", "627"),
            new ExpenseCategory("Téléphone et internet", "628"),
            new ExpenseCategory("Frais bancaires", "631"),
            new ExpenseCategory("Honoraires", "632"),
            new ExpenseCategory("Impôts et taxes", "641"),
            new ExpenseCategory("Salaires et primes", "661"),
            new ExpenseCategory("Divers", "658"));

    private final NamedParameterJdbcTemplate jdbc;
    private final Sequences sequences;
    private final PaymentMethodService methods;
    private final TreasuryService treasury;
    private final LedgerService ledger;
    private final AuditService audit;

    public FinanceService(NamedParameterJdbcTemplate jdbc, Sequences sequences, PaymentMethodService methods,
                          TreasuryService treasury, LedgerService ledger, AuditService audit) {
        this.jdbc = jdbc;
        this.sequences = sequences;
        this.methods = methods;
        this.treasury = treasury;
        this.ledger = ledger;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<ExpenseDto> expenses(LocalDate from, LocalDate to) {
        Map<String, Object> p = with(with(company(), "from", from), "to", to);
        return jdbc.query("""
                select e.*, m.name as method, s.name as supplier_name from expenses e
                join payment_methods m on m.id = e.method_id left join suppliers s on s.id = e.supplier_id
                where e.company_id = :company and (cast(:from as date) is null or e.spent_on >= :from)
                  and (cast(:to as date) is null or e.spent_on <= :to)
                order by e.spent_on desc, e.created_at desc limit 2000""", p, (rs, i) -> new ExpenseDto(Rows.uuid(rs, "id"),
                rs.getString("number"), Rows.date(rs, "spent_on"), rs.getString("category"), rs.getString("account_code"),
                rs.getString("label"), Rows.money(rs, "amount"), rs.getString("method"), rs.getString("supplier_name"),
                rs.getString("reference"), rs.getString("user_email")));
    }

    public ExpenseDto recordExpense(ExpenseRequest r) {
        ExpenseCategory category = r == null || r.category() == null ? null
                : CATEGORIES.stream().filter(c -> c.name().equals(r.category())).findFirst().orElse(null);
        Checks.start()
                .rule(category != null, "category", "Choisissez la catégorie.")
                .required("label", r == null ? null : r.label(), "Le libellé")
                .maxLength("label", r == null ? null : r.label(), 255, "Le libellé")
                .rule(r != null && r.amount() != null && r.amount().signum() > 0, "amount", "Le montant doit être positif.")
                .throwIfInvalid();
        PaymentMethodService.Method method = methods.require(r.methodId());
        LocalDate date = r.spentOn() == null ? LocalDate.now() : r.spentOn();
        UUID id = UUID.randomUUID();
        String number = sequences.format("DEP-" + date.getYear(), 4);
        UUID sessionId = null;
        if (method.cash()) {
            sessionId = treasury.requireOpenSession(r.cashRegisterId());
            BigDecimal available = treasury.session(sessionId).expectedCash();
            if (available.compareTo(r.amount()) < 0) {
                throw new BusinessRuleException("INSUFFICIENT_CASH", "Espèces insuffisantes dans la caisse : "
                        + available.toPlainString() + " disponibles.");
            }
        }
        Map<String, Object> p = with(with(company(), "id", id), "number", number);
        p.put("date", date);
        p.put("category", category.name());
        p.put("account", category.accountCode());
        p.put("label", r.label().strip());
        p.put("amount", r.amount());
        p.put("method", method.id());
        p.put("supplier", r.supplierId());
        p.put("reference", Checks.clean(r.reference()));
        p.put("session", sessionId);
        p.put("bank", method.cash() ? null : r.bankAccountId());
        p.put("user", TreasuryService.actorEmail());
        jdbc.update("""
                insert into expenses (id, company_id, number, spent_on, category, account_code, label, amount, method_id, supplier_id,
                                      reference, cash_session_id, bank_account_id, user_email)
                values (:id, :company, :number, :date, :category, :account, :label, :amount, :method, :supplier, :reference,
                        :session, :bank, :user)""", p);
        String label = number + " — " + r.label().strip();
        if (sessionId != null) {
            treasury.record(sessionId, "EXPENSE", r.amount().negate(), method.id(), label, number, null);
        } else if (r.bankAccountId() != null) {
            treasury.recordBank(r.bankAccountId(), date, label, r.amount().negate(), number, null);
        }
        ledger.post(method.cash() ? "CA" : "BQ", date, label, number, "Expense", id, List.of(
                LedgerService.Line.debit(category.accountCode(), r.amount(), null),
                LedgerService.Line.credit(LedgerService.treasuryAccount(method.kind()), r.amount(), null)));
        audit.success("EXPENSE_RECORDED", "Expense", id, null, Map.of("number", number, "amount", r.amount()));
        return expenses(date, date).stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow();
    }

    @Transactional(readOnly = true)
    public List<BudgetDto> budgets(int year) {
        Map<String, Object> p = with(company(), "year", year);
        return jdbc.query("""
                select b.*, coalesce((select sum(e.amount) from expenses e where e.company_id = :company and e.category = b.category
                                      and extract(year from e.spent_on) = :year), 0) as spent
                from budgets b where b.company_id = :company and b.year = :year order by b.category""", p, (rs, i) -> {
            BigDecimal amount = Rows.money(rs, "amount");
            BigDecimal spent = Rows.money(rs, "spent");
            return new BudgetDto(Rows.uuid(rs, "id"), rs.getInt("year"), rs.getString("category"), amount, spent, amount.subtract(spent));
        });
    }

    public List<BudgetDto> saveBudget(SaveBudgetRequest r) {
        Checks.start()
                .rule(r != null && r.year() >= 2000 && r.year() <= 2100, "year", "Année invalide.")
                .rule(r != null && CATEGORIES.stream().anyMatch(c -> c.name().equals(r.category())), "category", "Choisissez la catégorie.")
                .rule(r != null && r.amount() != null && r.amount().signum() >= 0, "amount", "Montant invalide.")
                .throwIfInvalid();
        Map<String, Object> p = with(with(company(), "year", r.year()), "category", r.category());
        p.put("amount", r.amount());
        jdbc.update("""
                insert into budgets (id, company_id, year, category, amount) values (gen_random_uuid(), :company, :year, :category, :amount)
                on conflict (company_id, year, category) do update set amount = excluded.amount""", p);
        audit.success("BUDGET_SAVED", "Budget", null, null, Map.of("year", r.year(), "category", r.category(), "amount", r.amount()));
        return budgets(r.year());
    }

    /** Balance âgée des créances (SALE) ou des dettes (PURCHASE). */
    @Transactional(readOnly = true)
    public List<AgingLine> aging(String side) {
        String partner = TradeService.SALE.equals(side) ? "customer" : "supplier";
        String table = TradeService.SALE.equals(side) ? "customers" : "suppliers";
        return jdbc.query("""
                with pending as (select d.%1$s_id as pid, d.total - d.paid - d.credited as due,
                                     current_date - coalesce(d.due_date, d.issue_date) as late
                              from trade_documents d where d.company_id = :company and d.side = :side and d.kind = 'INVOICE'
                                and d.status in ('VALIDATED', 'PARTIAL'))
                select o.pid, p.name,
                       sum(o.due) filter (where o.late <= 0) as not_due,
                       sum(o.due) filter (where o.late between 1 and 30) as d30,
                       sum(o.due) filter (where o.late between 31 and 60) as d60,
                       sum(o.due) filter (where o.late between 61 and 90) as d90,
                       sum(o.due) filter (where o.late > 90) as over90,
                       sum(o.due) as total
                from pending o join %2$s p on p.id = o.pid group by o.pid, p.name having sum(o.due) > 0 order by total desc""".formatted(partner, table),
                with(company(), "side", side), (rs, i) -> new AgingLine(Rows.uuid(rs, "pid"), rs.getString("name"),
                        Rows.money(rs, "not_due"), Rows.money(rs, "d30"), Rows.money(rs, "d60"), Rows.money(rs, "d90"),
                        Rows.money(rs, "over90"), Rows.money(rs, "total")));
    }

    @Transactional(readOnly = true)
    public FinanceOverview overview() {
        Map<String, Object> p = company();
        Map<String, Object> balances = jdbc.queryForMap("""
                select coalesce(sum(debit - credit) filter (where account_code = '571'), 0) as cash,
                       coalesce(sum(debit - credit) filter (where account_code = '521'), 0) as bank,
                       coalesce(sum(debit - credit) filter (where account_code = '551'), 0) as momo,
                       coalesce(sum(debit - credit) filter (where account_code = '411'), 0) as receivables,
                       coalesce(sum(credit - debit) filter (where account_code = '401'), 0) as payables
                from journal_lines where company_id = :company""", p);
        BigDecimal opening = jdbc.queryForObject("select coalesce(sum(opening_balance), 0) from bank_accounts where company_id = :company",
                p, BigDecimal.class);
        Map<String, Object> month = jdbc.queryForMap("""
                select coalesce(sum(l.credit - l.debit) filter (where l.account_code like '7%'), 0) as income,
                       coalesce(sum(l.debit - l.credit) filter (where l.account_code like '6%'), 0) as expenses
                from journal_lines l join journal_entries e on e.id = l.entry_id
                where l.company_id = :company and e.entry_date >= date_trunc('month', current_date)""", p);
        List<MonthAmount> flow = new ArrayList<>();
        LocalDate start = LocalDate.now().withDayOfMonth(1).minusMonths(5);
        for (int i = 0; i < 6; i++) {
            LocalDate m = start.plusMonths(i);
            Map<String, Object> q = with(company(), "month", m);
            Map<String, Object> row = jdbc.queryForMap("""
                    select coalesce(sum(l.debit), 0) as inflow, coalesce(sum(l.credit), 0) as outflow
                    from journal_lines l join journal_entries e on e.id = l.entry_id
                    where l.company_id = :company and l.account_code in ('571', '521', '551')
                      and e.entry_date >= :month and e.entry_date < cast(:month as date) + interval '1 month'
                      and coalesce(e.source_type, '') <> 'CashTransfer'""", q);
            flow.add(new MonthAmount(m.getMonth().getDisplayName(TextStyle.SHORT, Locale.FRANCE), (BigDecimal) row.get("inflow"),
                    (BigDecimal) row.get("outflow")));
        }
        return new FinanceOverview((BigDecimal) balances.get("cash"),
                ((BigDecimal) balances.get("bank")).add(opening == null ? BigDecimal.ZERO : opening),
                (BigDecimal) balances.get("momo"), (BigDecimal) balances.get("receivables"), (BigDecimal) balances.get("payables"),
                (BigDecimal) month.get("income"), (BigDecimal) month.get("expenses"), flow);
    }
}
