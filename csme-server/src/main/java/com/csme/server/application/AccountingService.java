package com.csme.server.application;

import static com.csme.server.application.PartnerService.company;
import static com.csme.server.application.PartnerService.with;

import com.csme.server.domain.error.BusinessRuleException;
import com.csme.server.domain.error.ConflictException;
import com.csme.server.domain.error.ValidationException;
import com.csme.server.domain.rules.Checks;
import com.csme.shared.api.PageResponse;
import com.csme.shared.dto.FinanceDtos.AccountDto;
import com.csme.shared.dto.FinanceDtos.EntryDto;
import com.csme.shared.dto.FinanceDtos.EntryLineDto;
import com.csme.shared.dto.FinanceDtos.EntryLineInput;
import com.csme.shared.dto.FinanceDtos.LedgerLine;
import com.csme.shared.dto.FinanceDtos.ManualEntryRequest;
import com.csme.shared.dto.FinanceDtos.PeriodDto;
import com.csme.shared.dto.FinanceDtos.SaveAccountRequest;
import com.csme.shared.dto.FinanceDtos.StatementLine;
import com.csme.shared.dto.FinanceDtos.Statements;
import com.csme.shared.dto.FinanceDtos.TrialBalanceLine;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Plan comptable, journal, grand livre, balance, compte de résultat, bilan et clôture des périodes. */
@Service
@Transactional
public class AccountingService {

    private static final Pattern CODE = Pattern.compile("^[0-9]{2,10}[A-Z0-9]{0,6}$");
    private static final Set<String> TYPES = Set.of("ASSET", "LIABILITY", "EQUITY", "INCOME", "EXPENSE");
    private static final Set<String> JOURNALS = Set.of("VT", "AC", "CA", "BQ", "OD", "PA");

    private final NamedParameterJdbcTemplate jdbc;
    private final LedgerService ledger;
    private final AuditService audit;

    public AccountingService(NamedParameterJdbcTemplate jdbc, LedgerService ledger, AuditService audit) {
        this.jdbc = jdbc;
        this.ledger = ledger;
        this.audit = audit;
    }

    public List<AccountDto> accounts() {
        ledger.ensureChart();
        return jdbc.query("""
                select a.*, coalesce(t.d, 0) as debit, coalesce(t.c, 0) as credit
                from accounts a left join (select account_code, sum(debit) as d, sum(credit) as c from journal_lines
                                           where company_id = :company group by account_code) t on t.account_code = a.code
                where a.company_id = :company order by a.code""", company(), (rs, i) -> {
            BigDecimal d = Rows.money(rs, "debit");
            BigDecimal c = Rows.money(rs, "credit");
            return new AccountDto(Rows.uuid(rs, "id"), rs.getString("code"), rs.getString("name"), rs.getString("type"),
                    rs.getBoolean("active"), d, c, d.subtract(c));
        });
    }

    public AccountDto createAccount(SaveAccountRequest r) {
        ledger.ensureChart();
        String code = r == null ? null : PartnerService.upper(r.code());
        Checks.start().required("code", code, "Le numéro de compte")
                .matches("code", code, CODE, "Numéro de compte : chiffres (classe en tête), 2 à 16 caractères.")
                .required("name", r == null ? null : r.name(), "L'intitulé")
                .maxLength("name", r == null ? null : r.name(), 160, "L'intitulé")
                .rule(r != null && r.type() != null && TYPES.contains(r.type()), "type", "Nature de compte inconnue.")
                .throwIfInvalid();
        if (Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from accounts where company_id = :company and code = :code)",
                with(company(), "code", code), Boolean.class))) {
            throw new ConflictException("Le compte " + code + " existe déjà.");
        }
        UUID id = UUID.randomUUID();
        Map<String, Object> p = with(with(company(), "id", id), "code", code);
        p.put("name", r.name().strip());
        p.put("type", r.type());
        jdbc.update("insert into accounts (id, company_id, code, name, type) values (:id, :company, :code, :name, :type)", p);
        audit.success("ACCOUNT_CREATED", "Account", id, null, Map.of("code", code, "name", r.name().strip()));
        return accounts().stream().filter(a -> a.id().equals(id)).findFirst().orElseThrow();
    }

    @Transactional(readOnly = true)
    public PageResponse<EntryDto> entries(String journal, LocalDate from, LocalDate to, String query, int page, int size) {
        int safeSize = Math.max(1, Math.min(size, 200));
        int safePage = Math.max(0, page);
        Map<String, Object> p = with(company(), "journal", Checks.clean(journal));
        p.put("from", from);
        p.put("to", to);
        p.put("q", Checks.clean(query) == null ? null : "%" + query.strip().toLowerCase() + "%");
        p.put("limit", safeSize);
        p.put("offset", safePage * safeSize);
        String where = """
                from journal_entries e where e.company_id = :company
                  and (cast(:journal as varchar) is null or e.journal = :journal)
                  and (cast(:from as date) is null or e.entry_date >= :from)
                  and (cast(:to as date) is null or e.entry_date <= :to)
                  and (cast(:q as varchar) is null or lower(e.label) like :q or lower(e.number) like :q
                       or lower(coalesce(e.reference, '')) like :q)""";
        Long total = jdbc.queryForObject("select count(*) " + where, p, Long.class);
        List<Map<String, Object>> rows = jdbc.queryForList("select e.* " + where
                + " order by e.entry_date desc, e.created_at desc limit :limit offset :offset", p);
        Map<String, String> names = accountNames();
        List<EntryDto> items = new ArrayList<>();
        for (Map<String, Object> e : rows) {
            UUID id = (UUID) e.get("id");
            List<EntryLineDto> lines = jdbc.query("""
                    select account_code, label, debit, credit, partner from journal_lines where entry_id = :id order by id""",
                    with(company(), "id", id), (rs, i) -> new EntryLineDto(rs.getString(1), names.get(rs.getString(1)),
                            rs.getString(2), Rows.money(rs, "debit"), Rows.money(rs, "credit"), rs.getString("partner")));
            BigDecimal amount = lines.stream().map(EntryLineDto::debit).reduce(BigDecimal.ZERO, BigDecimal::add);
            items.add(new EntryDto(id, (String) e.get("journal"), (String) e.get("number"),
                    ((java.sql.Date) e.get("entry_date")).toLocalDate(), (String) e.get("label"), (String) e.get("reference"),
                    (String) e.get("source_type"), e.get("reversal_of") != null, (String) e.get("user_email"), amount, lines,
                    ((java.sql.Timestamp) e.get("created_at")).toInstant()));
        }
        long n = total == null ? 0 : total;
        return new PageResponse<>(items, safePage, safeSize, n, (int) ((n + safeSize - 1) / safeSize));
    }

    public EntryDto manualEntry(ManualEntryRequest r) {
        Checks.start()
                .rule(r != null && r.journal() != null && JOURNALS.contains(r.journal()), "journal", "Journal inconnu.")
                .required("label", r == null ? null : r.label(), "Le libellé")
                .maxLength("label", r == null ? null : r.label(), 255, "Le libellé")
                .rule(r != null && r.lines() != null && r.lines().size() >= 2, "lines", "Une écriture comporte au moins deux lignes.")
                .throwIfInvalid();
        Map<String, String> names = accountNames();
        BigDecimal d = BigDecimal.ZERO;
        BigDecimal c = BigDecimal.ZERO;
        List<LedgerService.Line> lines = new ArrayList<>();
        for (EntryLineInput l : r.lines()) {
            String code = PartnerService.upper(l.accountCode());
            if (code == null || !names.containsKey(code)) {
                throw new ValidationException(Map.of("lines", "Compte inconnu : " + (code == null ? "(vide)" : code) + "."));
            }
            BigDecimal debit = l.debit() == null ? BigDecimal.ZERO : l.debit();
            BigDecimal credit = l.credit() == null ? BigDecimal.ZERO : l.credit();
            if (debit.signum() < 0 || credit.signum() < 0 || (debit.signum() > 0) == (credit.signum() > 0)) {
                throw new ValidationException(Map.of("lines", "Chaque ligne porte soit un débit, soit un crédit, positif."));
            }
            d = d.add(debit);
            c = c.add(credit);
            lines.add(new LedgerService.Line(code, debit, credit, Checks.clean(l.label()), null));
        }
        if (d.compareTo(c) != 0) {
            throw new ValidationException(Map.of("lines", "L'écriture n'est pas équilibrée : débit " + d.toPlainString()
                    + ", crédit " + c.toPlainString() + "."));
        }
        LocalDate date = r.date() == null ? LocalDate.now() : r.date();
        UUID id = ledger.post(r.journal(), date, r.label().strip(), Checks.clean(r.reference()), "Manual", null, lines);
        audit.success("JOURNAL_ENTRY_POSTED", "JournalEntry", id, null, Map.of("label", r.label().strip(), "amount", d));
        return entries(null, null, null, null, 0, 200).items().stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow();
    }

    @Transactional(readOnly = true)
    public List<LedgerLine> ledger(String accountCode, LocalDate from, LocalDate to) {
        Map<String, Object> p = with(company(), "code", PartnerService.upper(accountCode));
        p.put("from", from);
        p.put("to", to);
        BigDecimal opening = from == null ? BigDecimal.ZERO : jdbc.queryForObject("""
                select coalesce(sum(l.debit - l.credit), 0) from journal_lines l join journal_entries e on e.id = l.entry_id
                where l.company_id = :company and l.account_code = :code and e.entry_date < :from""", p, BigDecimal.class);
        List<LedgerLine> result = new ArrayList<>();
        BigDecimal running = opening == null ? BigDecimal.ZERO : opening;
        if (from != null) {
            result.add(new LedgerLine(from, "", "Solde au " + from, running.max(BigDecimal.ZERO), running.negate().max(BigDecimal.ZERO), running));
        }
        for (Map<String, Object> row : jdbc.queryForList("""
                select e.entry_date, e.number, coalesce(l.label, e.label) as label, l.debit, l.credit
                from journal_lines l join journal_entries e on e.id = l.entry_id
                where l.company_id = :company and l.account_code = :code
                  and (cast(:from as date) is null or e.entry_date >= :from) and (cast(:to as date) is null or e.entry_date <= :to)
                order by e.entry_date, e.created_at, l.id""", p)) {
            BigDecimal debit = (BigDecimal) row.get("debit");
            BigDecimal credit = (BigDecimal) row.get("credit");
            running = running.add(debit).subtract(credit);
            result.add(new LedgerLine(((java.sql.Date) row.get("entry_date")).toLocalDate(), (String) row.get("number"),
                    (String) row.get("label"), debit, credit, running));
        }
        return result;
    }

    @Transactional(readOnly = true)
    public List<TrialBalanceLine> trialBalance(LocalDate from, LocalDate to) {
        Map<String, Object> p = with(with(company(), "from", from), "to", to);
        Map<String, String[]> chart = new HashMap<>();
        jdbc.query("select code, name, type from accounts where company_id = :company", company(),
                rs -> {
                    chart.put(rs.getString(1), new String[] {rs.getString(2), rs.getString(3)});
                });
        return jdbc.query("""
                select l.account_code, sum(l.debit) as d, sum(l.credit) as c
                from journal_lines l join journal_entries e on e.id = l.entry_id
                where l.company_id = :company and (cast(:from as date) is null or e.entry_date >= :from)
                  and (cast(:to as date) is null or e.entry_date <= :to)
                group by l.account_code order by l.account_code""", p, (rs, i) -> {
            String code = rs.getString(1);
            BigDecimal d = Rows.money(rs, "d");
            BigDecimal c = Rows.money(rs, "c");
            BigDecimal b = d.subtract(c);
            String[] info = chart.getOrDefault(code, new String[] {"Compte " + code, typeOf(code)});
            return new TrialBalanceLine(code, info[0], info[1], d, c, b.max(BigDecimal.ZERO), b.negate().max(BigDecimal.ZERO));
        });
    }

    @Transactional(readOnly = true)
    public Statements statements(LocalDate from, LocalDate to) {
        LocalDate start = from == null ? LocalDate.now().withDayOfYear(1) : from;
        LocalDate end = to == null ? LocalDate.now() : to;
        List<TrialBalanceLine> period = trialBalance(start, end);
        List<TrialBalanceLine> cumulative = trialBalance(null, end);
        List<StatementLine> income = new ArrayList<>();
        List<StatementLine> expenses = new ArrayList<>();
        for (TrialBalanceLine l : period) {
            if (l.type().equals("INCOME")) {
                income.add(new StatementLine(l.code(), l.name(), l.credit().subtract(l.debit())));
            } else if (l.type().equals("EXPENSE")) {
                expenses.add(new StatementLine(l.code(), l.name(), l.debit().subtract(l.credit())));
            }
        }
        BigDecimal totalIncome = income.stream().map(StatementLine::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalExpenses = expenses.stream().map(StatementLine::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        List<StatementLine> assets = new ArrayList<>();
        List<StatementLine> liabilities = new ArrayList<>();
        BigDecimal cumulativeResult = BigDecimal.ZERO;
        for (TrialBalanceLine l : cumulative) {
            BigDecimal b = l.debit().subtract(l.credit());
            switch (l.type()) {
                case "INCOME", "EXPENSE" -> cumulativeResult = cumulativeResult.subtract(b);
                default -> {
                    // Présentation par solde : un compte débiteur va à l'actif, créditeur au passif (ex. banque à découvert).
                    if (b.signum() > 0) {
                        assets.add(new StatementLine(l.code(), l.name(), b));
                    } else if (b.signum() < 0) {
                        liabilities.add(new StatementLine(l.code(), l.name(), b.negate()));
                    }
                }
            }
        }
        if (cumulativeResult.signum() != 0) {
            liabilities.add(new StatementLine("13", cumulativeResult.signum() > 0 ? "Résultat (bénéfice)" : "Résultat (perte)",
                    cumulativeResult));
        }
        BigDecimal totalAssets = assets.stream().map(StatementLine::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalLiabilities = liabilities.stream().map(StatementLine::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new Statements(start, end, income, expenses, totalIncome, totalExpenses, totalIncome.subtract(totalExpenses),
                assets, liabilities, totalAssets, totalLiabilities);
    }

    @Transactional(readOnly = true)
    public List<PeriodDto> periods(int year) {
        List<PeriodDto> result = new ArrayList<>();
        for (int m = 1; m <= 12; m++) {
            LocalDate period = LocalDate.of(year, m, 1);
            Map<String, Object> p = with(company(), "period", period);
            Map<String, Object> closed = jdbc.queryForList("select closed_at, closed_by from accounting_periods where company_id = :company and period = :period", p)
                    .stream().findFirst().orElse(null);
            Long n = jdbc.queryForObject("""
                    select count(*) from journal_entries where company_id = :company and entry_date >= :period
                      and entry_date < cast(:period as date) + interval '1 month'""", p, Long.class);
            result.add(new PeriodDto(period, closed != null, closed == null ? null : ((java.sql.Timestamp) closed.get("closed_at")).toInstant(),
                    closed == null ? null : (String) closed.get("closed_by"), n == null ? 0 : n));
        }
        return result;
    }

    public List<PeriodDto> closePeriod(LocalDate period) {
        if (period == null) {
            throw new ValidationException(Map.of("period", "Choisissez le mois à clôturer."));
        }
        LocalDate p0 = period.withDayOfMonth(1);
        if (!p0.isBefore(LocalDate.now().withDayOfMonth(1))) {
            throw new BusinessRuleException("PERIOD_NOT_OVER", "Seul un mois terminé peut être clôturé.");
        }
        Boolean previousOpen = jdbc.queryForObject("""
                select exists(select 1 from journal_entries e where e.company_id = :company and e.entry_date < :period
                  and not exists(select 1 from accounting_periods a where a.company_id = :company
                                 and a.period = date_trunc('month', e.entry_date)::date))""", with(company(), "period", p0), Boolean.class);
        if (Boolean.TRUE.equals(previousOpen)) {
            throw new BusinessRuleException("PREVIOUS_PERIOD_OPEN", "Clôturez d'abord les mois précédents qui contiennent des écritures.");
        }
        Map<String, Object> p = with(with(company(), "period", p0), "user", TreasuryService.actorEmail());
        jdbc.update("""
                insert into accounting_periods (company_id, period, closed_by) values (:company, :period, :user)
                on conflict do nothing""", p);
        audit.success("PERIOD_CLOSED", "AccountingPeriod", null, null, Map.of("period", p0.toString()));
        return periods(p0.getYear());
    }

    private Map<String, String> accountNames() {
        ledger.ensureChart();
        Map<String, String> names = new HashMap<>();
        jdbc.query("select code, name from accounts where company_id = :company", company(), rs -> {
            names.put(rs.getString(1), rs.getString(2));
        });
        return names;
    }

    private static String typeOf(String code) {
        return switch (code.charAt(0)) {
            case '1' -> "EQUITY";
            case '6' -> "EXPENSE";
            case '7' -> "INCOME";
            case '4' -> "LIABILITY";
            default -> "ASSET";
        };
    }
}
