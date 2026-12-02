package com.csme.server.application;

import com.csme.server.domain.error.BusinessRuleException;
import com.csme.server.domain.rules.Checks;
import com.csme.server.infrastructure.persistence.UserRepository;
import com.csme.shared.dto.AuthDtos.LoginRequest;
import com.csme.shared.dto.AuthDtos.TokenResponse;
import com.csme.shared.dto.CompanyDtos.CreateCompanyRequest;
import com.csme.shared.dto.SetupDtos.SetupRequest;
import com.csme.shared.dto.SetupDtos.SetupStatus;
import java.text.Normalizer;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Premier lancement d'une installation locale (application de bureau « tout-en-un ») : crée l'entreprise,
 * ses rôles et le compte de son directeur général, puis ouvre directement sa session.
 *
 * <p>Désactivé par défaut ({@code csme.setup.enabled=false}) : sur un serveur partagé, le premier compte est
 * créé par l'administrateur via les variables d'environnement. Même activé, il ne fonctionne qu'une fois :
 * dès qu'un compte existe, il est refusé. Un verrou PostgreSQL empêche deux créations simultanées.</p>
 */
@Service
public class SetupService {

    private static final long SETUP_LOCK = 0x43534D45L; // « CSME »

    private final boolean enabled;
    private final UserRepository users;
    private final CompanyService companies;
    private final AuthService auth;
    private final SystemTransactions system;
    private final JdbcTemplate jdbc;

    public SetupService(@Value("${csme.setup.enabled:false}") boolean enabled, UserRepository users,
                        CompanyService companies, AuthService auth, SystemTransactions system, JdbcTemplate jdbc) {
        this.enabled = enabled;
        this.users = users;
        this.companies = companies;
        this.auth = auth;
        this.system = system;
        this.jdbc = jdbc;
    }

    public SetupStatus status() {
        return new SetupStatus(enabled && system.call(() -> users.count() == 0));
    }

    public TokenResponse setup(SetupRequest r) {
        if (!enabled) {
            throw new BusinessRuleException("SETUP_DISABLED", "La configuration initiale n'est pas disponible sur ce serveur.");
        }
        CreateCompanyRequest request = new CreateCompanyRequest(
                companyCode(r == null ? null : r.companyName()),
                r == null ? null : r.companyName(), r == null ? null : r.legalName(),
                r == null ? null : r.currency(), r == null ? null : r.country(),
                r == null ? null : r.adminFullName(), r == null ? null : r.adminEmail(),
                r == null ? null : r.adminPassword());
        companies.validate(request);
        system.call(() -> {
            jdbc.queryForObject("select pg_advisory_xact_lock(?)", Object.class, SETUP_LOCK);
            if (users.count() > 0) {
                throw new BusinessRuleException("ALREADY_CONFIGURED", "CSME ERP est déjà configuré sur cet ordinateur.");
            }
            return companies.persist(request);
        });
        return auth.login(new LoginRequest(request.adminEmail(), request.adminPassword()));
    }

    /** Code interne déduit du nom : « Établissements Ngoa & Fils » → « ETABLISSEM ». */
    static String companyCode(String name) {
        String clean = Checks.clean(name);
        if (clean == null) {
            return "ENTREPRISE";
        }
        String ascii = Normalizer.normalize(clean, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        if (ascii.length() < 2) {
            return "ENTREPRISE";
        }
        return ascii.substring(0, Math.min(ascii.length(), 12));
    }
}
