package com.csme.server.application;

import static com.csme.server.application.PartnerService.company;
import static com.csme.server.application.PartnerService.with;

import com.csme.server.domain.rules.Checks;
import com.csme.shared.dto.TradeDtos.SalesTargetDto;
import com.csme.shared.dto.TradeDtos.SalespersonDto;
import com.csme.shared.dto.TradeDtos.SaveSalesTargetRequest;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Commerciaux : objectifs mensuels, réalisé (factures validées nettes des avoirs) et commissions. */
@Service
@Transactional
public class SalesTeamService {

    private final NamedParameterJdbcTemplate jdbc;
    private final AuditService audit;

    public SalesTeamService(NamedParameterJdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<SalespersonDto> salespeople() {
        return jdbc.query("select id, full_name from users where company_id = :company and active order by full_name", company(),
                (rs, i) -> new SalespersonDto(Rows.uuid(rs, "id"), rs.getString("full_name")));
    }

    @Transactional(readOnly = true)
    public List<SalesTargetDto> targets(LocalDate month) {
        LocalDate m = (month == null ? LocalDate.now() : month).withDayOfMonth(1);
        return jdbc.query("""
                select t.id, u.id as user_id, u.full_name, t.month, coalesce(t.target_amount, 0) as target,
                       coalesce(t.commission_rate, 0) as rate,
                       coalesce((select sum(d.total - d.tax_total - d.credited) from trade_documents d
                                 where d.salesperson_id = u.id and d.kind = 'INVOICE' and d.status in ('VALIDATED','PARTIAL','PAID')
                                   and d.issue_date >= :month and d.issue_date < cast(:month as date) + interval '1 month'), 0) as achieved
                from users u left join sales_targets t on t.user_id = u.id and t.month = :month
                where u.company_id = :company and u.active
                  and (t.id is not null or exists(select 1 from trade_documents d where d.salesperson_id = u.id
                        and d.issue_date >= :month and d.issue_date < cast(:month as date) + interval '1 month'))
                order by achieved desc, u.full_name""", with(company(), "month", m), (rs, i) -> {
            BigDecimal achieved = Rows.money(rs, "achieved");
            BigDecimal rate = Rows.money(rs, "rate");
            return new SalesTargetDto(Rows.uuid(rs, "id"), Rows.uuid(rs, "user_id"), rs.getString("full_name"), m,
                    Rows.money(rs, "target"), rate, achieved,
                    achieved.multiply(rate).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP));
        });
    }

    public List<SalesTargetDto> saveTarget(SaveSalesTargetRequest r) {
        Checks.start()
                .rule(r != null && r.userId() != null, "userId", "Choisissez le commercial.")
                .rule(r != null && r.targetAmount() != null && r.targetAmount().signum() >= 0, "targetAmount", "Objectif invalide.")
                .rule(r == null || r.commissionRate() == null || (r.commissionRate().signum() >= 0
                        && r.commissionRate().compareTo(BigDecimal.valueOf(100)) <= 0), "commissionRate", "Taux entre 0 et 100 %.")
                .throwIfInvalid();
        Boolean known = jdbc.queryForObject("select exists(select 1 from users where id = :id and company_id = :company)",
                with(company(), "id", r.userId()), Boolean.class);
        Checks.start().rule(Boolean.TRUE.equals(known), "userId", "Commercial inconnu.").throwIfInvalid();
        LocalDate m = (r.month() == null ? LocalDate.now() : r.month()).withDayOfMonth(1);
        Map<String, Object> p = with(with(company(), "user", r.userId()), "month", m);
        p.put("target", r.targetAmount());
        p.put("rate", r.commissionRate() == null ? BigDecimal.ZERO : r.commissionRate());
        jdbc.update("""
                insert into sales_targets (id, company_id, user_id, month, target_amount, commission_rate)
                values (gen_random_uuid(), :company, :user, :month, :target, :rate)
                on conflict (company_id, user_id, month) do update set target_amount = excluded.target_amount,
                    commission_rate = excluded.commission_rate""", p);
        audit.success("SALES_TARGET_SAVED", "User", r.userId(), null, Map.of("month", m.toString(), "target", r.targetAmount()));
        return targets(m);
    }

    @SuppressWarnings("unused")
    private static UUID none() {
        return null;
    }
}
