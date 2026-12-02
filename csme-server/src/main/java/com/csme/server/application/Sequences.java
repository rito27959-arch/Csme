package com.csme.server.application;

import com.csme.server.tenancy.TenantContext;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Numérotation continue des documents, par entreprise et par type (« CLI », « FAC-2026 »…).
 * La ligne du compteur est verrouillée jusqu'à la fin de la transaction : deux factures simultanées
 * ne reçoivent jamais le même numéro, et un numéro n'est consommé que si la transaction aboutit.
 */
@Component
public class Sequences {

    private final NamedParameterJdbcTemplate jdbc;

    public Sequences(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long next(String key) {
        Long value = jdbc.queryForObject("""
                insert into document_sequences (company_id, key, next_value) values (:company, :key, 2)
                on conflict (company_id, key) do update set next_value = document_sequences.next_value + 1
                returning next_value - 1""", Map.of("company", TenantContext.requireCompanyId(), "key", key), Long.class);
        return value == null ? 1 : value;
    }

    /** Ex. : {@code format("CLI", 4)} → « CLI-0007 ». */
    public String format(String prefix, int digits) {
        return prefix + "-" + String.format("%0" + digits + "d", next(prefix));
    }
}
