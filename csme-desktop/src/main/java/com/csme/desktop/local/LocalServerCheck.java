package com.csme.desktop.local;

import com.csme.desktop.api.ApiClient;
import com.csme.desktop.api.ApiException;
import com.csme.desktop.api.CsmeApi;
import com.csme.desktop.session.Session;
import com.csme.shared.dto.AgencyDtos.SaveAgencyRequest;
import com.csme.shared.dto.AuthDtos.TokenResponse;
import com.csme.shared.dto.SetupDtos.SetupRequest;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Vérification de bout en bout du mode local, exécutée par la CI sur Windows et Linux :
 * démarrage de la base et du serveur, premier lancement, connexion, opérations, redémarrage,
 * puis contrôle que la base n'accepte plus de connexion sans mot de passe.
 *
 * <p>Utilisation : {@code java -cp … com.csme.desktop.local.LocalServerCheck [dossier]} — code de sortie 0 si tout va bien.</p>
 */
public final class LocalServerCheck {

    private LocalServerCheck() {
    }

    public static void main(String[] args) throws Exception {
        Path home = args.length > 0 ? Path.of(args[0]) : Files.createTempDirectory("csme-local-check");
        String email = "dg@exemple.cm";
        String password = "Verification-2026";
        int failures = 0;

        System.out.println("== 1. Premier démarrage dans " + home);
        try (LocalServer server = LocalServer.start(home, msg -> System.out.println("   " + msg))) {
            CsmeApi api = api(server);
            failures += check("configuration initiale demandée", api.setupStatus().needsSetup());
            TokenResponse tokens = api.setup(new SetupRequest("Établissements Vérification", null, "XAF", "CM",
                    "Directeur Vérification", email, password));
            failures += check("session ouverte après configuration", tokens.accessToken() != null);
            failures += check("configuration initiale terminée", !api.setupStatus().needsSetup());
            try {
                api.setup(new SetupRequest("Intrus", null, "XAF", "CM", "Intrus", "intrus@exemple.cm", password));
                failures += check("seconde configuration refusée", false);
            } catch (ApiException expected) {
                failures += check("seconde configuration refusée", expected.status() == 422);
            }
        }

        System.out.println("== 2. Redémarrage : les données sont conservées");
        try (LocalServer server = LocalServer.start(home, msg -> System.out.println("   " + msg))) {
            Session session = new Session();
            CsmeApi api = new CsmeApi(new ApiClient(server.url(), session, "check"));
            session.open(api.login(email, password));
            failures += check("connexion du directeur général", session.user() != null);
            api.createAgency(new SaveAgencyRequest("DLA", "Douala", "Douala", null));
            failures += check("création d'une agence", api.agencies().size() == 1);
            failures += check("tableau de bord", api.companySummary().agencies() == 1);
            failures += check("base refusée sans mot de passe", refusesWithoutPassword(server.databasePort()));
            failures += businessFlow(api);
        }

        System.out.println(failures == 0 ? "MODE LOCAL : OK" : "MODE LOCAL : " + failures + " ÉCHEC(S)");
        System.exit(failures == 0 ? 0 : 1);
    }

    /** Parcours métier complet sur la base locale : produit, stock, caisse, vente comptoir, comptabilité équilibrée. */
    private static int businessFlow(CsmeApi api) {
        int failures = 0;
        java.math.BigDecimal ten = java.math.BigDecimal.TEN;
        var agency = api.agencies().getFirst();
        var warehouse = api.createWarehouse(new com.csme.shared.dto.StockDtos.SaveWarehouseRequest("MAG", "Magasin", agency.id()));
        var product = api.createProduct(new com.csme.shared.dto.CatalogDtos.SaveProductRequest(null, "6151100000017", "Eau 1,5 L", null,
                null, null, "bouteille", new java.math.BigDecimal("250"), new java.math.BigDecimal("400"), java.math.BigDecimal.ZERO,
                new java.math.BigDecimal("5"), true));
        api.stockOperation(new com.csme.shared.dto.StockDtos.StockOperationRequest("ENTRY", product.id(), warehouse.id(),
                new java.math.BigDecimal("48"), null, "BL-1", null));
        var register = api.createCashRegister(new com.csme.shared.dto.CashDtos.SaveCashRegisterRequest("Caisse 1", agency.id()));
        api.openCash(register.id(), new java.math.BigDecimal("10000"));
        var cash = api.paymentMethods().stream().filter(m -> m.kind().equals("CASH")).findFirst().orElseThrow();
        var customer = api.createCustomer(new com.csme.shared.dto.PartnerDtos.SaveCustomerRequest(null, "Client comptoir", "INDIVIDUAL",
                null, null, null, null, null, null, null));
        var invoice = api.checkout(new com.csme.shared.dto.TradeDtos.SaveDocumentRequest("INVOICE", customer.id(), warehouse.id(), null,
                null, null, null, null, java.util.List.of(new com.csme.shared.dto.TradeDtos.LineInput(product.id(), null, ten, null, null, null))),
                new com.csme.shared.dto.TradeDtos.PaymentRequest(new java.math.BigDecimal("4000"), cash.id(), null, null, register.id(), null, null));
        failures += check("vente comptoir encaissée", "PAID".equals(invoice.status()) && invoice.number() != null);
        failures += check("stock décrémenté", api.products().getFirst().stock().compareTo(new java.math.BigDecimal("38")) == 0);
        var balance = api.trialBalance(null, null);
        java.math.BigDecimal d = balance.stream().map(com.csme.shared.dto.FinanceDtos.TrialBalanceLine::debit)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        java.math.BigDecimal c = balance.stream().map(com.csme.shared.dto.FinanceDtos.TrialBalanceLine::credit)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        failures += check("comptabilité équilibrée", d.compareTo(c) == 0 && d.signum() > 0);
        failures += check("tableau de bord métier", api.businessSummary().collectedToday().compareTo(new java.math.BigDecimal("4000")) == 0);
        return failures;
    }

    private static CsmeApi api(LocalServer server) {
        return new CsmeApi(new ApiClient(server.url(), new Session(), "check"));
    }

    /** La base locale doit refuser une connexion de l'administrateur sans mot de passe. */
    private static boolean refusesWithoutPassword(int port) {
        try (var c = java.sql.DriverManager.getConnection("jdbc:postgresql://localhost:" + port + "/csme", "postgres", "")) {
            return false;
        } catch (java.sql.SQLException e) {
            return true;
        }
    }

    private static int check(String what, boolean ok) {
        System.out.println((ok ? "   ✓ " : "   ✗ ") + what);
        return ok ? 0 : 1;
    }
}
