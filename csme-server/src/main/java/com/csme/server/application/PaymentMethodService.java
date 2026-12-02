package com.csme.server.application;

import static com.csme.server.application.PartnerService.company;
import static com.csme.server.application.PartnerService.with;

import com.csme.server.domain.error.ConflictException;
import com.csme.server.domain.error.NotFoundException;
import com.csme.server.domain.rules.Checks;
import com.csme.shared.dto.TradeDtos.PaymentMethodDto;
import com.csme.shared.dto.TradeDtos.SavePaymentMethodRequest;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Moyens de paiement configurables. Les moyens usuels sont créés au premier usage. */
@Service
@Transactional
public class PaymentMethodService {

    public static final Set<String> KINDS = Set.of("CASH", "MOBILE_MONEY", "BANK_TRANSFER", "CARD", "CHEQUE", "OTHER");

    private static final List<String[]> DEFAULTS = List.of(
            new String[] {"Espèces", "CASH"},
            new String[] {"Mobile Money", "MOBILE_MONEY"},
            new String[] {"Orange Money", "MOBILE_MONEY"},
            new String[] {"Virement bancaire", "BANK_TRANSFER"},
            new String[] {"Carte bancaire", "CARD"},
            new String[] {"Chèque", "CHEQUE"});

    private final NamedParameterJdbcTemplate jdbc;
    private final AuditService audit;

    public PaymentMethodService(NamedParameterJdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    public List<PaymentMethodDto> list() {
        ensureDefaults();
        return jdbc.query("""
                select id, name, kind, active from payment_methods where company_id = :company
                order by case kind when 'CASH' then 0 when 'MOBILE_MONEY' then 1 when 'CARD' then 2 else 3 end, name""",
                company(), (rs, i) -> new PaymentMethodDto(Rows.uuid(rs, "id"), rs.getString("name"), rs.getString("kind"),
                        rs.getBoolean("active")));
    }

    public PaymentMethodDto create(SavePaymentMethodRequest r) {
        String name = r == null ? null : Checks.clean(r.name());
        Checks.start().required("name", name, "Le nom").maxLength("name", name, 80, "Le nom")
                .rule(r != null && r.kind() != null && KINDS.contains(r.kind()), "kind", "Type de moyen de paiement inconnu.")
                .throwIfInvalid();
        ensureDefaults();
        if (Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select 1 from payment_methods where company_id = :company and lower(name) = lower(:name))",
                with(company(), "name", name), Boolean.class))) {
            throw new ConflictException("Le moyen de paiement « " + name + " » existe déjà.");
        }
        UUID id = UUID.randomUUID();
        Map<String, Object> p = with(with(company(), "id", id), "name", name);
        p.put("kind", r.kind());
        jdbc.update("insert into payment_methods (id, company_id, name, kind) values (:id, :company, :name, :kind)", p);
        audit.success("PAYMENT_METHOD_CREATED", "PaymentMethod", id, null, Map.of("name", name, "kind", r.kind()));
        return new PaymentMethodDto(id, name, r.kind(), true);
    }

    public PaymentMethodDto setActive(UUID id, boolean active) {
        if (jdbc.update("update payment_methods set active = :active where id = :id and company_id = :company",
                with(with(company(), "id", id), "active", active)) == 0) {
            throw new NotFoundException("Moyen de paiement");
        }
        return list().stream().filter(m -> m.id().equals(id)).findFirst().orElseThrow();
    }

    /** Moyen de paiement actif de l'entreprise ; renvoie son type (CASH, MOBILE_MONEY…). */
    public Method require(UUID id) {
        if (id == null) {
            throw new com.csme.server.domain.error.ValidationException(Map.of("methodId", "Choisissez le moyen de paiement."));
        }
        return jdbc.query("select id, name, kind, active from payment_methods where id = :id and company_id = :company",
                        with(company(), "id", id), (rs, i) -> new Method(Rows.uuid(rs, "id"), rs.getString("name"),
                                rs.getString("kind"), rs.getBoolean("active")))
                .stream().findFirst().filter(Method::active)
                .orElseThrow(() -> new NotFoundException("Moyen de paiement"));
    }

    public record Method(UUID id, String name, String kind, boolean active) {
        public boolean cash() {
            return "CASH".equals(kind);
        }
    }

    private void ensureDefaults() {
        Long n = jdbc.queryForObject("select count(*) from payment_methods where company_id = :company", company(), Long.class);
        if (n != null && n > 0) {
            return;
        }
        for (String[] d : DEFAULTS) {
            Map<String, Object> p = with(with(company(), "id", UUID.randomUUID()), "name", d[0]);
            p.put("kind", d[1]);
            jdbc.update("""
                    insert into payment_methods (id, company_id, name, kind) values (:id, :company, :name, :kind)
                    on conflict (company_id, name) do nothing""", p);
        }
    }
}
