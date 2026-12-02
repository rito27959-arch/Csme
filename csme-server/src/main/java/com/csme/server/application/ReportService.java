package com.csme.server.application;

import static com.csme.server.application.PartnerService.company;
import static com.csme.server.application.PartnerService.with;

import com.csme.shared.dto.OperationsDtos.BusinessSummary;
import com.csme.shared.dto.OperationsDtos.NamedAmount;
import com.csme.shared.dto.OperationsDtos.SalesReport;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Rapports d'analyse et tableau de bord métier. Les chiffres viennent des documents validés, jamais de valeurs saisies. */
@Service
@Transactional(readOnly = true)
public class ReportService {

    private static final RowMapper<NamedAmount> NAMED = (rs, i) -> new NamedAmount(rs.getString("label"),
            Rows.money(rs, "amount"), Rows.money(rs, "qty"));

    /** Factures de vente validées (hors annulées), nettes des avoirs. */
    private static final String INVOICES = " " + """
            trade_documents d where d.company_id = :company and d.side = 'SALE' and d.kind = 'INVOICE'
              and d.status in ('VALIDATED', 'PARTIAL', 'PAID') and d.issue_date between :from and :to""";

    private final NamedParameterJdbcTemplate jdbc;

    public ReportService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public SalesReport sales(LocalDate from, LocalDate to) {
        LocalDate start = from == null ? LocalDate.now().withDayOfYear(1) : from;
        LocalDate end = to == null ? LocalDate.now() : to;
        Map<String, Object> p = with(with(company(), "from", start), "to", end);
        Map<String, Object> totals = jdbc.queryForMap("""
                select coalesce(sum(d.total - d.tax_total - d.credited), 0) as revenue, count(*) as n from """ + INVOICES, p);
        BigDecimal revenue = (BigDecimal) totals.get("revenue");
        long n = ((Number) totals.get("n")).longValue();
        BigDecimal cost = jdbc.queryForObject("""
                select coalesce(sum(m.quantity * -1 * p.purchase_price), 0) from stock_movements m join products p on p.id = m.product_id
                where m.company_id = :company and m.kind in ('SALE', 'SALE_RETURN') and m.occurred_at >= :from
                  and m.occurred_at < cast(:to as date) + interval '1 day'""", p, BigDecimal.class);
        List<NamedAmount> byMonth = jdbc.query("""
                select to_char(date_trunc('month', d.issue_date), 'YYYY-MM') as label, sum(d.total - d.tax_total - d.credited) as amount,
                       count(*) as qty from """ + INVOICES + " group by 1 order by 1", p, NAMED);
        List<NamedAmount> topProducts = jdbc.query("""
                select coalesce(p.name, l.description) as label,
                       sum(l.net_amount * (1 - d.discount_rate / 100)) as amount, sum(l.quantity) as qty
                from trade_lines l join trade_documents d on d.id = l.document_id left join products p on p.id = l.product_id
                where l.company_id = :company and d.side = 'SALE' and d.kind = 'INVOICE' and d.status in ('VALIDATED', 'PARTIAL', 'PAID')
                  and d.issue_date between :from and :to
                group by 1 order by amount desc limit 10""", p, NAMED);
        List<NamedAmount> topCustomers = jdbc.query("""
                select c.name as label, sum(d.total - d.tax_total - d.credited) as amount, count(*) as qty
                from """ + INVOICES.replace("trade_documents d where", "trade_documents d join customers c on c.id = d.customer_id where")
                + " group by c.name order by amount desc limit 10", p, NAMED);
        List<NamedAmount> bySalesperson = jdbc.query("""
                select coalesce(u.full_name, 'Non attribué') as label, sum(d.total - d.tax_total - d.credited) as amount, count(*) as qty
                from """ + INVOICES.replace("trade_documents d where", "trade_documents d left join users u on u.id = d.salesperson_id where")
                + " group by 1 order by amount desc", p, NAMED);
        List<NamedAmount> byCategory = jdbc.query("""
                select coalesce(c.name, 'Sans catégorie') as label, sum(l.net_amount * (1 - d.discount_rate / 100)) as amount,
                       sum(l.quantity) as qty
                from trade_lines l join trade_documents d on d.id = l.document_id left join products p on p.id = l.product_id
                left join product_categories c on c.id = p.category_id
                where l.company_id = :company and d.side = 'SALE' and d.kind = 'INVOICE' and d.status in ('VALIDATED', 'PARTIAL', 'PAID')
                  and d.issue_date between :from and :to
                group by 1 order by amount desc""", p, NAMED);
        List<NamedAmount> byMethod = jdbc.query("""
                select m.name as label, sum(y.amount) as amount, count(*) as qty from payments y
                join payment_methods m on m.id = y.method_id join trade_documents d on d.id = y.document_id
                where y.company_id = :company and d.side = 'SALE' and y.paid_on between :from and :to
                group by m.name order by amount desc""", p, NAMED);
        BigDecimal margin = revenue.subtract(cost == null ? BigDecimal.ZERO : cost);
        return new SalesReport(start, end, revenue, margin, n,
                n == 0 ? BigDecimal.ZERO : revenue.divide(BigDecimal.valueOf(n), 2, RoundingMode.HALF_UP),
                byMonth, topProducts, topCustomers, bySalesperson, byCategory, byMethod);
    }

    public BusinessSummary summary() {
        Map<String, Object> p = company();
        Map<String, Object> s = jdbc.queryForMap("""
                select
                  coalesce((select sum(total - tax_total - credited) from trade_documents where company_id = :company and side = 'SALE'
                            and kind = 'INVOICE' and status in ('VALIDATED','PARTIAL','PAID')
                            and issue_date >= date_trunc('month', current_date)), 0) as this_month,
                  coalesce((select sum(total - tax_total - credited) from trade_documents where company_id = :company and side = 'SALE'
                            and kind = 'INVOICE' and status in ('VALIDATED','PARTIAL','PAID')
                            and issue_date >= date_trunc('month', current_date) - interval '1 month'
                            and issue_date < date_trunc('month', current_date)), 0) as last_month,
                  coalesce((select sum(y.amount) from payments y join trade_documents d on d.id = y.document_id
                            where y.company_id = :company and d.side = 'SALE' and y.paid_on = current_date), 0) as collected_today,
                  coalesce((select sum(total - paid - credited) from trade_documents where company_id = :company and side = 'SALE'
                            and kind = 'INVOICE' and status in ('VALIDATED','PARTIAL')), 0) as receivables,
                  coalesce((select sum(total - paid - credited) from trade_documents where company_id = :company and side = 'SALE'
                            and kind = 'INVOICE' and status in ('VALIDATED','PARTIAL') and due_date < current_date), 0) as overdue,
                  coalesce((select sum(total - paid - credited) from trade_documents where company_id = :company and side = 'PURCHASE'
                            and kind = 'INVOICE' and status in ('VALIDATED','PARTIAL')), 0) as payables,
                  coalesce((select sum(l.quantity * p.purchase_price) from stock_levels l join products p on p.id = l.product_id
                            where l.company_id = :company and l.quantity > 0), 0) as stock_value,
                  (select count(*) from (select p.id from products p left join stock_levels l on l.product_id = p.id
                                         where p.company_id = :company and p.active and p.track_stock group by p.id, p.min_stock
                                         having coalesce(sum(l.quantity), 0) > 0 and coalesce(sum(l.quantity), 0) <= p.min_stock) x) as low,
                  (select count(*) from (select p.id from products p left join stock_levels l on l.product_id = p.id
                                         where p.company_id = :company and p.active and p.track_stock group by p.id
                                         having coalesce(sum(l.quantity), 0) <= 0) x) as out_of_stock,
                  coalesce((select sum(l.debit - l.credit) from journal_lines l join journal_entries e on e.id = l.entry_id
                            where l.company_id = :company and l.account_code like '6%'
                              and e.entry_date >= date_trunc('month', current_date)), 0) as expenses,
                  (select count(*) from cash_sessions where company_id = :company and status = 'OPEN') as open_sessions,
                  (select count(*) from leave_requests where company_id = :company and status = 'PENDING') as pending_leaves,
                  (select count(*) from tasks where company_id = :company and status <> 'DONE') as open_tasks
                """, p);
        List<NamedAmount> byDay = jdbc.query("""
                select to_char(g.day, 'DD/MM') as label,
                       coalesce((select sum(total - tax_total - credited) from trade_documents d where d.company_id = :company
                                 and d.side = 'SALE' and d.kind = 'INVOICE' and d.status in ('VALIDATED','PARTIAL','PAID')
                                 and d.issue_date = g.day), 0) as amount, 0 as qty
                from generate_series(current_date - 13, current_date, interval '1 day') as g(day) order by g.day""", p, NAMED);
        List<NamedAmount> top = jdbc.query("""
                select coalesce(p.name, l.description) as label, sum(l.net_amount * (1 - d.discount_rate / 100)) as amount,
                       sum(l.quantity) as qty
                from trade_lines l join trade_documents d on d.id = l.document_id left join products p on p.id = l.product_id
                where l.company_id = :company and d.side = 'SALE' and d.kind = 'INVOICE' and d.status in ('VALIDATED','PARTIAL','PAID')
                  and d.issue_date >= date_trunc('month', current_date)
                group by 1 order by amount desc limit 5""", p, NAMED);
        return new BusinessSummary(m(s, "this_month"), m(s, "last_month"), m(s, "collected_today"), m(s, "receivables"),
                m(s, "overdue"), m(s, "payables"), m(s, "stock_value"), l(s, "low"), l(s, "out_of_stock"), m(s, "expenses"),
                l(s, "open_sessions"), l(s, "pending_leaves"), l(s, "open_tasks"), byDay, top);
    }

    private static BigDecimal m(Map<String, Object> row, String key) {
        Object v = row.get(key);
        return v == null ? BigDecimal.ZERO : (BigDecimal) v;
    }

    private static long l(Map<String, Object> row, String key) {
        Object v = row.get(key);
        return v == null ? 0 : ((Number) v).longValue();
    }
}
