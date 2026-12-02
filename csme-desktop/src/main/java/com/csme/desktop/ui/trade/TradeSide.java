package com.csme.desktop.ui.trade;

import com.csme.shared.api.ApiRoutes;
import com.csme.shared.dto.TradeDtos.DocumentSummary;
import com.csme.shared.security.ErpModule;
import java.util.List;
import java.util.Map;

/**
 * Paramètres d'un côté de la chaîne commerciale (ventes ou achats) : routes, libellés, types de documents, transformations.
 * Les écrans de documents sont communs aux deux côtés.
 */
public record TradeSide(String code, String base, String overviewRoute, ErpModule module, String title, String subtitle,
                        String partnerLabel, String partnerParam, List<String> kinds, Map<String, String> kindLabels,
                        Map<String, String> kindSingular, Map<String, List<String>> conversions) {

    public static final TradeSide SALES = new TradeSide("SALE", ApiRoutes.SALES_DOCUMENTS, ApiRoutes.SALES_OVERVIEW, ErpModule.SALES,
            "Ventes", "Devis, commandes, factures, encaissements et retours", "Client", "customerId",
            List.of("INVOICE", "QUOTE", "ORDER", "CREDIT_NOTE"),
            Map.of("INVOICE", "Factures", "QUOTE", "Devis", "ORDER", "Commandes", "CREDIT_NOTE", "Avoirs"),
            Map.of("INVOICE", "Facture", "QUOTE", "Devis", "ORDER", "Commande client", "CREDIT_NOTE", "Avoir"),
            Map.of("QUOTE", List.of("ORDER", "INVOICE"), "ORDER", List.of("INVOICE")));

    public static final TradeSide PURCHASES = new TradeSide("PURCHASE", ApiRoutes.PURCHASE_DOCUMENTS, ApiRoutes.PURCHASES_OVERVIEW,
            ErpModule.PURCHASES, "Achats", "Demandes, commandes fournisseurs, réceptions, factures et retours", "Fournisseur",
            "supplierId", List.of("ORDER", "REQUEST", "RECEIPT", "INVOICE", "RETURN"),
            Map.of("ORDER", "Commandes", "REQUEST", "Demandes", "RECEIPT", "Réceptions", "INVOICE", "Factures", "RETURN", "Retours"),
            Map.of("ORDER", "Bon de commande", "REQUEST", "Demande d'achat", "RECEIPT", "Bon de réception", "INVOICE",
                    "Facture fournisseur", "RETURN", "Retour fournisseur"),
            Map.of("REQUEST", List.of("ORDER"), "ORDER", List.of("INVOICE")));

    public boolean sale() {
        return code.equals("SALE");
    }

    public String singular(String kind) {
        return kindSingular.getOrDefault(kind, kind);
    }

    /** Libellé de statut adapté au type de document. */
    public String status(String kind, String status) {
        return switch (status) {
            case "DRAFT" -> "Brouillon";
            case "CANCELLED" -> "Annulé";
            case "CONVERTED" -> "Transformé";
            case "PAID" -> "Payée";
            case "RECEIVED" -> "Reçue";
            case "PARTIAL" -> kind.equals("ORDER") ? "Reçue en partie" : "Paiement partiel";
            case "VALIDATED" -> switch (kind) {
                case "QUOTE" -> "Envoyé";
                case "ORDER" -> sale() ? "Confirmée" : "Envoyée";
                case "INVOICE" -> "À payer";
                case "REQUEST" -> "Approuvée";
                case "CREDIT_NOTE" -> "Émis";
                default -> "Validé";
            };
            default -> status;
        };
    }

    public static String tone(String status) {
        return switch (status) {
            case "DRAFT" -> "neutral";
            case "CANCELLED" -> "danger";
            case "PAID", "RECEIVED", "CONVERTED" -> "success";
            case "PARTIAL" -> "warning";
            default -> "accent";
        };
    }

    public String toneOf(DocumentSummary d) {
        return d.overdue() ? "danger" : tone(d.status());
    }

    public String statusOf(DocumentSummary d) {
        return d.overdue() ? "En retard" : status(d.kind(), d.status());
    }

    /** Verbe du bouton de validation selon le type. */
    public String validateLabel(String kind) {
        return switch (kind) {
            case "QUOTE" -> "Marquer comme envoyé";
            case "ORDER" -> sale() ? "Confirmer la commande" : "Envoyer au fournisseur";
            case "REQUEST" -> "Approuver la demande";
            case "INVOICE" -> "Valider la facture";
            default -> "Valider";
        };
    }
}
