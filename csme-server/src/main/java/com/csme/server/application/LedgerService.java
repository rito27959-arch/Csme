package com.csme.server.application;

import static com.csme.server.application.PartnerService.company;
import static com.csme.server.application.PartnerService.with;

import com.csme.server.domain.error.BusinessRuleException;
import com.csme.server.infrastructure.security.CurrentActor;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Écritures comptables. Toutes les opérations (factures, paiements, caisse, dépenses, paie) passent par
 * {@link #post} : écriture numérotée, équilibrée (contrôlé aussi par la base), refusée en période clôturée.
 * Une écriture n'est jamais modifiée ni supprimée : on la contre-passe ({@link #reverse}).
 *
 * <p>Plan de comptes par défaut inspiré du SYSCOHADA révisé ; il reste modifiable par l'entreprise.</p>
 */
@Service
@Transactional
public class LedgerService {

    public static final String CUSTOMERS = "411";
    public static final String SUPPLIERS = "401";
    public static final String SALES = "701";
    public static final String PURCHASES = "601";
    public static final String VAT_COLLECTED = "4431";
    public static final String VAT_DEDUCTIBLE = "4452";
    public static final String CASH = "571";
    public static final String BANK = "521";
    public static final String MOBILE_MONEY = "551";
    public static final String TRANSFERS = "585";
    public static final String OTHER_INCOME = "758";
    public static final String OTHER_EXPENSES = "658";
    public static final String SALARIES = "661";
    public static final String SOCIAL_CHARGES = "664";
    public static final String STAFF_PAYABLE = "422";
    public static final String SOCIAL_SECURITY = "431";
    public static final String TAX_WITHHELD = "447";
    public static final String STOCK_VARIATION = "6031";

    /** Plan comptable initial : code, intitulé, nature. */
    static final List<String[]> DEFAULT_CHART = List.of(
            new String[] {"101", "Capital social", "EQUITY"},
            new String[] {"110", "Report à nouveau", "EQUITY"},
            new String[] {"131", "Résultat de l'exercice", "EQUITY"},
            new String[] {"162", "Emprunts auprès des établissements de crédit", "LIABILITY"},
            new String[] {"211", "Terrains", "ASSET"},
            new String[] {"231", "Bâtiments", "ASSET"},
            new String[] {"241", "Matériel et outillage", "ASSET"},
            new String[] {"244", "Matériel et mobilier de bureau", "ASSET"},
            new String[] {"245", "Matériel de transport", "ASSET"},
            new String[] {"2444", "Matériel informatique", "ASSET"},
            new String[] {"284", "Amortissements du matériel", "ASSET"},
            new String[] {"311", "Marchandises", "ASSET"},
            new String[] {"401", "Fournisseurs", "LIABILITY"},
            new String[] {"411", "Clients", "ASSET"},
            new String[] {"422", "Personnel, rémunérations dues", "LIABILITY"},
            new String[] {"425", "Personnel, avances et acomptes", "ASSET"},
            new String[] {"431", "Sécurité sociale", "LIABILITY"},
            new String[] {"4431", "État, TVA facturée", "LIABILITY"},
            new String[] {"4452", "État, TVA récupérable sur achats", "ASSET"},
            new String[] {"447", "État, impôts retenus à la source", "LIABILITY"},
            new String[] {"521", "Banques", "ASSET"},
            new String[] {"551", "Monnaie électronique (Mobile Money)", "ASSET"},
            new String[] {"571", "Caisse", "ASSET"},
            new String[] {"585", "Virements de fonds", "ASSET"},
            new String[] {"601", "Achats de marchandises", "EXPENSE"},
            new String[] {"6031", "Variation des stocks de marchandises", "EXPENSE"},
            new String[] {"605", "Autres achats (eau, électricité, fournitures)", "EXPENSE"},
            new String[] {"612", "Transports sur ventes", "EXPENSE"},
            new String[] {"622", "Locations et charges locatives", "EXPENSE"},
            new String[] {"624", "Entretien, réparations et maintenance", "EXPENSE"},
            new String[] {"627", "Publicité et relations publiques", "EXPENSE"},
            new String[] {"628", "Frais de télécommunications", "EXPENSE"},
            new String[] {"631", "Frais bancaires", "EXPENSE"},
            new String[] {"632", "Honoraires", "EXPENSE"},
            new String[] {"638", "Autres charges externes", "EXPENSE"},
            new String[] {"641", "Impôts et taxes", "EXPENSE"},
            new String[] {"658", "Charges diverses", "EXPENSE"},
            new String[] {"661", "Rémunérations du personnel", "EXPENSE"},
            new String[] {"664", "Charges sociales", "EXPENSE"},
            new String[] {"681", "Dotations aux amortissements", "EXPENSE"},
            new String[] {"701", "Ventes de marchandises", "INCOME"},
            new String[] {"706", "Services vendus", "INCOME"},
            new String[] {"758", "Produits divers", "INCOME"});

    public record Line(String account, BigDecimal debit, BigDecimal credit, String label, String partner) {

        public static Line debit(String account, BigDecimal amount, String partner) {
            return new Line(account, amount, BigDecimal.ZERO, null, partner);
        }

        public static Line credit(String account, BigDecimal amount, String partner) {
            return new Line(account, BigDecimal.ZERO, amount, null, partner);
        }
    }

    private final NamedParameterJdbcTemplate jdbc;
    private final Sequences sequences;

    public LedgerService(NamedParameterJdbcTemplate jdbc, Sequences sequences) {
        this.jdbc = jdbc;
        this.sequences = sequences;
    }

    /** Compte de trésorerie correspondant au type de moyen de paiement. */
    public static String treasuryAccount(String methodKind) {
        return switch (methodKind) {
            case "CASH" -> CASH;
            case "MOBILE_MONEY" -> MOBILE_MONEY;
            default -> BANK;
        };
    }

    /** Écrit une écriture équilibrée ; les lignes à zéro sont ignorées. Renvoie l'identifiant de l'écriture. */
    public UUID post(String journal, LocalDate date, String label, String reference, String sourceType, UUID sourceId,
                     List<Line> lines) {
        return post(journal, date, label, reference, sourceType, sourceId, null, lines);
    }

    private UUID post(String journal, LocalDate date, String label, String reference, String sourceType, UUID sourceId,
                      UUID reversalOf, List<Line> lines) {
        ensureChart();
        List<Line> useful = new ArrayList<>();
        BigDecimal debit = BigDecimal.ZERO;
        BigDecimal credit = BigDecimal.ZERO;
        for (Line l : lines) {
            BigDecimal d = l.debit() == null ? BigDecimal.ZERO : l.debit();
            BigDecimal c = l.credit() == null ? BigDecimal.ZERO : l.credit();
            // Un montant négatif change de colonne (ex. remise négative).
            if (d.signum() < 0) {
                c = c.add(d.negate());
                d = BigDecimal.ZERO;
            }
            if (c.signum() < 0) {
                d = d.add(c.negate());
                c = BigDecimal.ZERO;
            }
            BigDecimal net = d.subtract(c);
            if (net.signum() == 0) {
                continue;
            }
            useful.add(net.signum() > 0 ? new Line(l.account(), net, BigDecimal.ZERO, l.label(), l.partner())
                    : new Line(l.account(), BigDecimal.ZERO, net.negate(), l.label(), l.partner()));
            debit = debit.add(net.max(BigDecimal.ZERO));
            credit = credit.add(net.negate().max(BigDecimal.ZERO));
        }
        if (useful.isEmpty()) {
            return null;
        }
        if (debit.compareTo(credit) != 0) {
            throw new BusinessRuleException("UNBALANCED_ENTRY", "Écriture déséquilibrée : débit " + debit.toPlainString()
                    + ", crédit " + credit.toPlainString() + ".");
        }
        if (isClosed(date)) {
            throw new BusinessRuleException("PERIOD_CLOSED", "La période comptable de " + date.getMonthValue() + "/"
                    + date.getYear() + " est clôturée : aucune écriture ne peut y être ajoutée.");
        }
        UUID id = UUID.randomUUID();
        CurrentActor actor = CurrentActor.current().orElse(null);
        Map<String, Object> p = with(company(), "id", id);
        p.put("journal", journal);
        p.put("number", sequences.format(journal + "-" + date.getYear(), 5));
        p.put("date", date);
        p.put("label", label.length() > 255 ? label.substring(0, 255) : label);
        p.put("reference", reference);
        p.put("sourceType", sourceType);
        p.put("sourceId", sourceId);
        p.put("reversalOf", reversalOf);
        p.put("user", actor == null ? null : actor.email());
        jdbc.update("""
                insert into journal_entries (id, company_id, journal, number, entry_date, label, reference, source_type,
                                             source_id, reversal_of, user_email)
                values (:id, :company, :journal, :number, :date, :label, :reference, :sourceType, :sourceId, :reversalOf, :user)""", p);
        for (Line l : useful) {
            Map<String, Object> q = with(company(), "entry", id);
            q.put("account", l.account());
            q.put("label", l.label() == null ? p.get("label") : l.label());
            q.put("debit", l.debit());
            q.put("credit", l.credit());
            q.put("partner", l.partner());
            jdbc.update("""
                    insert into journal_lines (company_id, entry_id, account_code, label, debit, credit, partner)
                    values (:company, :entry, :account, :label, :debit, :credit, :partner)""", q);
        }
        return id;
    }

    /** Contre-passe toutes les écritures d'une source (ex. facture annulée), à la date indiquée. */
    public void reverse(String sourceType, UUID sourceId, LocalDate date, String label) {
        Map<String, Object> p = with(with(company(), "type", sourceType), "source", sourceId);
        List<Map<String, Object>> entries = jdbc.queryForList("""
                select e.id, e.journal, e.reference from journal_entries e
                where e.company_id = :company and e.source_type = :type and e.source_id = :source and e.reversal_of is null
                  and not exists (select 1 from journal_entries r where r.reversal_of = e.id)""", p);
        for (Map<String, Object> e : entries) {
            UUID entryId = (UUID) e.get("id");
            List<Line> lines = jdbc.query("select account_code, debit, credit, label, partner from journal_lines where entry_id = :id",
                    with(company(), "id", entryId), (rs, i) -> new Line(rs.getString(1), rs.getBigDecimal(3), rs.getBigDecimal(2),
                            rs.getString(4), rs.getString(5)));
            post((String) e.get("journal"), date, label, (String) e.get("reference"), sourceType, sourceId, entryId, lines);
        }
    }

    public boolean isClosed(LocalDate date) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from accounting_periods where company_id = :company
                              and period = date_trunc('month', cast(:date as date))::date)""",
                with(company(), "date", date), Boolean.class));
    }

    /** Crée le plan comptable par défaut la première fois. */
    public void ensureChart() {
        Long n = jdbc.queryForObject("select count(*) from accounts where company_id = :company", company(), Long.class);
        if (n != null && n > 0) {
            return;
        }
        for (String[] a : DEFAULT_CHART) {
            Map<String, Object> p = with(with(company(), "id", UUID.randomUUID()), "code", a[0]);
            p.put("name", a[1]);
            p.put("type", a[2]);
            jdbc.update("""
                    insert into accounts (id, company_id, code, name, type) values (:id, :company, :code, :name, :type)
                    on conflict (company_id, code) do nothing""", p);
        }
    }
}
