package com.csme.desktop.ui.common;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;

/** Mise en forme française des dates et libellés. */
public final class Formats {

    private static final Locale FR = Locale.FRANCE;
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", FR);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy", FR);

    private static final Map<String, String> ACTIONS = Map.ofEntries(
            Map.entry("LOGIN_SUCCESS", "Connexion"),
            Map.entry("LOGIN_FAILURE", "Échec de connexion"),
            Map.entry("LOGOUT", "Déconnexion"),
            Map.entry("REFRESH_TOKEN_REUSE", "Réutilisation de jeton"),
            Map.entry("REFRESH_DENIED", "Session refusée"),
            Map.entry("PASSWORD_CHANGE", "Changement de mot de passe"),
            Map.entry("ACCESS_DENIED", "Accès refusé"),
            Map.entry("COMPANY_CREATED", "Entreprise créée"),
            Map.entry("COMPANY_ACTIVATED", "Entreprise activée"),
            Map.entry("COMPANY_DEACTIVATED", "Entreprise désactivée"),
            Map.entry("AGENCY_CREATED", "Agence créée"),
            Map.entry("AGENCY_UPDATED", "Agence modifiée"),
            Map.entry("AGENCY_ACTIVATED", "Agence activée"),
            Map.entry("AGENCY_DEACTIVATED", "Agence désactivée"),
            Map.entry("USER_CREATED", "Utilisateur créé"),
            Map.entry("USER_UPDATED", "Utilisateur modifié"),
            Map.entry("USER_ACTIVATED", "Utilisateur activé"),
            Map.entry("USER_DEACTIVATED", "Utilisateur désactivé"),
            Map.entry("USER_UNLOCKED", "Utilisateur déverrouillé"),
            Map.entry("USER_PASSWORD_RESET", "Mot de passe réinitialisé"),
            Map.entry("DEPARTMENT_CREATED", "Département créé"),
            Map.entry("DEPARTMENT_UPDATED", "Département modifié"),
            Map.entry("DEPARTMENT_ACTIVATED", "Département activé"),
            Map.entry("DEPARTMENT_DEACTIVATED", "Département désactivé"),
            Map.entry("ROLE_CREATED", "Rôle créé"),
            Map.entry("ROLE_UPDATED", "Rôle modifié"),
            Map.entry("ROLE_DELETED", "Rôle supprimé"),
            Map.entry("COMPANY_PROFILE_UPDATED", "Informations de l'entreprise modifiées"),
            Map.entry("CUSTOMER_CREATED", "Client créé"),
            Map.entry("CUSTOMER_UPDATED", "Client modifié"),
            Map.entry("CUSTOMER_ACTIVATED", "Client réactivé"),
            Map.entry("CUSTOMER_DEACTIVATED", "Client archivé"),
            Map.entry("SUPPLIER_CREATED", "Fournisseur créé"),
            Map.entry("SUPPLIER_UPDATED", "Fournisseur modifié"),
            Map.entry("SUPPLIER_ACTIVATED", "Fournisseur réactivé"),
            Map.entry("SUPPLIER_DEACTIVATED", "Fournisseur archivé"),
            Map.entry("CATEGORY_CREATED", "Catégorie créée"),
            Map.entry("CATEGORY_UPDATED", "Catégorie renommée"),
            Map.entry("CATEGORY_DELETED", "Catégorie supprimée"),
            Map.entry("PRODUCT_CREATED", "Produit créé"),
            Map.entry("PRODUCT_UPDATED", "Produit modifié"),
            Map.entry("PRODUCT_ACTIVATED", "Produit réactivé"),
            Map.entry("PRODUCT_DEACTIVATED", "Produit archivé"),
            Map.entry("WAREHOUSE_CREATED", "Entrepôt créé"),
            Map.entry("WAREHOUSE_UPDATED", "Entrepôt modifié"),
            Map.entry("WAREHOUSE_ACTIVATED", "Entrepôt rouvert"),
            Map.entry("WAREHOUSE_DEACTIVATED", "Entrepôt fermé"),
            Map.entry("STOCK_ENTRY", "Entrée de stock"),
            Map.entry("STOCK_EXIT", "Sortie de stock"),
            Map.entry("STOCK_DAMAGED", "Produits abîmés"),
            Map.entry("STOCK_EXPIRED", "Produits périmés"),
            Map.entry("STOCK_TRANSFER", "Transfert de stock"),
            Map.entry("STOCK_INVENTORY", "Inventaire"),
            Map.entry("SALES_DOCUMENT_CREATED", "Document de vente créé"),
            Map.entry("SALES_DOCUMENT_UPDATED", "Document de vente modifié"),
            Map.entry("SALES_DOCUMENT_VALIDATED", "Document de vente validé"),
            Map.entry("SALES_DOCUMENT_CONVERTED", "Document de vente transformé"),
            Map.entry("SALES_DOCUMENT_CANCELLED", "Document de vente annulé"),
            Map.entry("SALES_PAYMENT", "Encaissement client"),
            Map.entry("SALES_RETURN", "Retour client"),
            Map.entry("PURCHASE_DOCUMENT_CREATED", "Document d'achat créé"),
            Map.entry("PURCHASE_DOCUMENT_UPDATED", "Document d'achat modifié"),
            Map.entry("PURCHASE_DOCUMENT_VALIDATED", "Document d'achat validé"),
            Map.entry("PURCHASE_DOCUMENT_CONVERTED", "Document d'achat transformé"),
            Map.entry("PURCHASE_DOCUMENT_CANCELLED", "Document d'achat annulé"),
            Map.entry("PURCHASE_RECEIVED", "Réception fournisseur"),
            Map.entry("PURCHASE_PAYMENT", "Paiement fournisseur"),
            Map.entry("PURCHASE_RETURN", "Retour fournisseur"),
            Map.entry("CASH_REGISTER_CREATED", "Caisse créée"),
            Map.entry("CASH_SESSION_OPENED", "Ouverture de caisse"),
            Map.entry("CASH_SESSION_CLOSED", "Clôture de caisse"),
            Map.entry("CASH_OPERATION", "Opération de caisse"),
            Map.entry("BANK_ACCOUNT_CREATED", "Compte bancaire créé"),
            Map.entry("BANK_RECONCILED", "Rapprochement bancaire"),
            Map.entry("EXPENSE_RECORDED", "Dépense enregistrée"),
            Map.entry("JOURNAL_ENTRY_POSTED", "Écriture comptable"),
            Map.entry("PERIOD_CLOSED", "Période clôturée"),
            Map.entry("ACCOUNT_CREATED", "Compte comptable créé"),
            Map.entry("EMPLOYEE_CREATED", "Employé créé"),
            Map.entry("EMPLOYEE_UPDATED", "Employé modifié"),
            Map.entry("LEAVE_REQUESTED", "Demande de congé"),
            Map.entry("LEAVE_DECIDED", "Décision de congé"),
            Map.entry("PAYROLL_GENERATED", "Paie générée"),
            Map.entry("PAYROLL_VALIDATED", "Paie validée"),
            Map.entry("ASSET_CREATED", "Bien enregistré"),
            Map.entry("ASSET_UPDATED", "Bien modifié"),
            Map.entry("CAMPAIGN_CREATED", "Campagne créée"),
            Map.entry("CAMPAIGN_UPDATED", "Campagne modifiée"),
            Map.entry("TASK_CREATED", "Tâche créée"),
            Map.entry("TASK_UPDATED", "Tâche modifiée"),
            Map.entry("COMPANY_POLICY_UPDATED", "Règles de gestion modifiées"));

    private Formats() {
    }

    public static String dateTime(Instant instant) {
        return instant == null ? "—" : DATE_TIME.format(instant.atZone(ZoneId.systemDefault()));
    }

    public static String date(Instant instant) {
        return instant == null ? "—" : DATE.format(instant.atZone(ZoneId.systemDefault()));
    }

    /** « à l'instant », « il y a 5 min », « il y a 3 h », « hier », puis la date. */
    public static String relative(Instant instant) {
        if (instant == null) {
            return "—";
        }
        long seconds = java.time.Duration.between(instant, Instant.now()).getSeconds();
        if (seconds < 60) {
            return "à l'instant";
        }
        if (seconds < 3600) {
            return "il y a " + (seconds / 60) + " min";
        }
        if (seconds < 86_400) {
            return "il y a " + (seconds / 3600) + " h";
        }
        if (seconds < 172_800) {
            return "hier";
        }
        return date(instant);
    }

    public static String action(String code) {
        return code == null ? "" : ACTIONS.getOrDefault(code, code);
    }

    public static java.util.Set<String> knownActions() {
        return new java.util.TreeSet<>(ACTIONS.keySet());
    }

    private static volatile String currency = "XAF";

    /** Devise de l'entreprise connectée (renseignée à l'ouverture de session). */
    public static void setCurrency(String code) {
        currency = code == null || code.isBlank() ? "XAF" : code;
    }

    public static String currency() {
        return currency;
    }

    /** Le franc CFA n'a pas de subdivision : pas de décimales. */
    private static boolean wholeCurrency() {
        return currency.equals("XAF") || currency.equals("XOF") || currency.equals("GNF") || currency.equals("JPY");
    }

    public static String currencySymbol() {
        return switch (currency) {
            case "XAF", "XOF" -> "FCFA";
            case "EUR" -> "€";
            case "USD" -> "$";
            default -> currency;
        };
    }

    /** Montant dans la devise de l'entreprise : « 12 500 FCFA », « 1 250,50 € ». */
    public static String money(java.math.BigDecimal value) {
        return amount(value) + " " + currencySymbol();
    }

    /** Montant sans symbole. */
    public static String amount(java.math.BigDecimal value) {
        java.math.BigDecimal v = value == null ? java.math.BigDecimal.ZERO : value;
        java.text.DecimalFormat f = new java.text.DecimalFormat(wholeCurrency() ? "#,##0" : "#,##0.00",
                java.text.DecimalFormatSymbols.getInstance(FR));
        return clean(f.format(v.setScale(wholeCurrency() ? 0 : 2, java.math.RoundingMode.HALF_UP)));
    }

    /** Quantité : « 12 », « 1,5 », « 1 250 ». */
    public static String qty(java.math.BigDecimal value) {
        java.math.BigDecimal v = value == null ? java.math.BigDecimal.ZERO : value;
        java.text.DecimalFormat f = new java.text.DecimalFormat("#,##0.###", java.text.DecimalFormatSymbols.getInstance(FR));
        return clean(f.format(v));
    }

    public static String percent(java.math.BigDecimal value) {
        return qty(value) + " %";
    }

    public static String date(java.time.LocalDate date) {
        return date == null ? "—" : DATE.format(date);
    }

    /** Lecture d'un nombre saisi à la française (« 1 250,5 ») ; {@code null} si vide, exception si invalide. */
    public static java.math.BigDecimal parse(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String t = text.strip().replace(" ", "").replace("\u00a0", "").replace("\u202f", "").replace(',', '.');
        try {
            return new java.math.BigDecimal(t);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("« " + text.strip() + " » n'est pas un nombre valide.");
        }
    }

    private static String clean(String formatted) {
        return formatted.replace('\u202f', ' ').replace('\u00a0', ' ');
    }

    public static String number(long value) {
        return String.format(FR, "%,d", value).replace(' ', ' ').replace(' ', ' ');
    }

    public static String initials(String fullName) {
        if (fullName == null || fullName.isBlank()) {
            return "?";
        }
        String[] parts = fullName.strip().split("\\s+");
        String first = parts[0].substring(0, 1);
        String last = parts.length > 1 ? parts[parts.length - 1].substring(0, 1) : "";
        return (first + last).toUpperCase(FR);
    }
}
