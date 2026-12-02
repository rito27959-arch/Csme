package com.csme.desktop.ui.shell;

import com.csme.shared.security.ErpModule;

/**
 * Entrées de navigation, dans l'ordre de la barre latérale. {@code module == null} : entrée réservée au super
 * administrateur. {@code section} regroupe les entrées comme les listes groupées de Réglages sur iOS.
 */
public enum Destination {
    // Plateforme (super administrateur)
    PLATFORM_OVERVIEW("Vue d'ensemble", "globe", null, true, "blue", "Plateforme"),
    PLATFORM_COMPANIES("Entreprises", "building", null, true, "indigo", "Plateforme"),
    PLATFORM_AUDIT("Journal plateforme", "shield", null, true, "gray", "Plateforme"),

    // Entreprise
    DASHBOARD("Tableau de bord", "dashboard", ErpModule.DASHBOARD, true, "blue", null),

    SALES("Ventes", "receipt", ErpModule.SALES, false, "green", "Commerce"),
    CUSTOMERS("Clients", "person", ErpModule.CUSTOMERS, true, "pink", "Commerce"),
    CASH("Caisse", "cash", ErpModule.CASH, false, "mint", "Commerce"),
    MARKETING("Marketing", "megaphone", ErpModule.MARKETING, false, "orange", "Commerce"),

    PURCHASES("Achats", "cart", ErpModule.PURCHASES, false, "purple", "Approvisionnement"),
    SUPPLIERS("Fournisseurs", "truck", ErpModule.SUPPLIERS, true, "brown", "Approvisionnement"),
    PRODUCTS("Produits", "tag", ErpModule.PRODUCTS, true, "orange", "Approvisionnement"),
    STOCK("Stocks", "box", ErpModule.STOCK, true, "teal", "Approvisionnement"),

    FINANCE("Finances", "bank", ErpModule.FINANCE, false, "green", "Finance"),
    ACCOUNTING("Comptabilité", "book", ErpModule.ACCOUNTING, false, "blue", "Finance"),
    REPORTS("Rapports", "chart", ErpModule.REPORTS, false, "indigo", "Finance"),

    HR("Ressources humaines", "briefcase", ErpModule.HR, false, "teal", "Ressources"),
    ASSETS("Patrimoine", "car", ErpModule.ASSETS, false, "brown", "Ressources"),
    PRODUCTIVITY("Productivité", "tasks", ErpModule.PRODUCTIVITY, false, "purple", "Ressources"),

    AGENCIES("Agences", "pin", ErpModule.AGENCIES, true, "red", "Organisation"),
    DEPARTMENTS("Départements", "layers", ErpModule.DEPARTMENTS, true, "orange", "Organisation"),
    USERS("Utilisateurs", "users", ErpModule.USERS, true, "indigo", "Accès et sécurité"),
    ROLES("Rôles et permissions", "key", ErpModule.ROLES, true, "yellow", "Accès et sécurité"),
    AUDIT("Journal d'audit", "shield", ErpModule.AUDIT, true, "gray", "Accès et sécurité"),
    SETTINGS("Paramètres", "settings", ErpModule.SETTINGS, true, "graphite", "Accès et sécurité");

    private final String label;
    private final String icon;
    private final ErpModule module;
    private final boolean available;
    private final String tint;
    private final String section;

    Destination(String label, String icon, ErpModule module, boolean available, String tint, String section) {
        this.label = label;
        this.icon = icon;
        this.module = module;
        this.available = available;
        this.tint = tint;
        this.section = section;
    }

    /** Couleur de la tuile d'icône (classe CSS {@code csme-tint-<couleur>}), à la manière de Réglages sur iOS. */
    public String tint() {
        return tint;
    }

    public String label() {
        return label;
    }

    public String icon() {
        return icon;
    }

    public ErpModule module() {
        return module;
    }

    public boolean available() {
        return available;
    }

    /** Titre du groupe dans la barre latérale ({@code null} : en tête, sans titre). */
    public String section() {
        return section;
    }

    public boolean platform() {
        return module == null;
    }
}
