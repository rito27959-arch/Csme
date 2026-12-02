package com.csme.desktop.ui.dashboard;

import com.csme.desktop.AppContext;
import com.csme.desktop.ui.common.Overlay;
import com.csme.desktop.ui.common.Page;
import com.csme.desktop.ui.common.Ui;
import com.csme.desktop.ui.common.ViewModel;
import com.csme.desktop.ui.shell.Destination;
import com.csme.desktop.ui.shell.Navigator;
import com.csme.shared.dto.DashboardDtos.CompanySummary;
import com.csme.shared.security.Action;
import com.csme.shared.security.ErpModule;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * Tableau de bord de l'entreprise : salutation, liste « Prise en main » tant que l'entreprise n'est pas configurée,
 * alertes, indicateurs, actions rapides et activité. Seuls des indicateurs réellement calculés sont affichés ;
 * le chiffre d'affaires, le stock ou les dépenses arriveront avec leurs modules.
 */
public final class CompanyDashboardPage extends ViewModel implements Page {

    private final AppContext ctx;
    private final Navigator nav;
    private final VBox body = new VBox(20);
    private final ScrollPane root;

    public CompanyDashboardPage(AppContext ctx, Overlay overlay, Navigator nav) {
        this.ctx = ctx;
        this.nav = nav;
        Button refresh = Ui.iconButton("refresh", "Actualiser (Ctrl+R)");
        refresh.setOnAction(e -> onShow());
        refresh.disableProperty().bind(busyProperty());
        VBox page = new VBox(DashboardWidgets.greeting(salutation() + ", " + firstName(), Ui.spinner(busyProperty()), refresh),
                Ui.errorBanner(errorProperty()), body);
        page.getStyleClass().add("csme-page");
        page.setMinWidth(0);
        root = new ScrollPane(page);
        root.setFitToWidth(true);
        root.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
    }

    @Override
    public Node view() {
        return root;
    }

    @Override
    public void onShow() {
        execute(() -> new Object[] {ctx.api().companySummary(), businessOrNull()}, data -> {
            render((CompanySummary) data[0]);
            if (data[1] != null) {
                renderBusiness((com.csme.shared.dto.OperationsDtos.BusinessSummary) data[1]);
            }
        });
    }

    private com.csme.shared.dto.OperationsDtos.BusinessSummary businessOrNull() {
        try {
            return ctx.api().businessSummary();
        } catch (RuntimeException e) {
            return null; // serveur plus ancien : le tableau de bord reste utilisable
        }
    }

    /** Indicateurs métier : ventes, encaissements, créances, stock, alertes, évolution sur 14 jours. */
    private void renderBusiness(com.csme.shared.dto.OperationsDtos.BusinessSummary b) {
        List<String> alerts = new ArrayList<>();
        if (b.outOfStock() > 0) {
            alerts.add(b.outOfStock() + " produit(s) en rupture");
        }
        if (b.lowStock() > 0) {
            alerts.add(b.lowStock() + " sous le seuil d'alerte");
        }
        if (b.overdueReceivables().signum() > 0) {
            alerts.add(com.csme.desktop.ui.common.Formats.money(b.overdueReceivables()) + " de factures en retard");
        }
        if (b.pendingLeaves() > 0) {
            alerts.add(b.pendingLeaves() + " demande(s) de congé à traiter");
        }
        int index = 0;
        if (!alerts.isEmpty()) {
            Destination target = b.outOfStock() + b.lowStock() > 0 ? Destination.PRODUCTS : b.overdueReceivables().signum() > 0
                    ? Destination.FINANCE : Destination.HR;
            body.getChildren().add(index++, DashboardWidgets.alert("À traiter : " + String.join(" · ", alerts),
                    nav.canGo(target) ? () -> nav.go(target) : null));
        }
        com.csme.desktop.ui.common.Kit.Stat revenue = stat("Chiffre d'affaires du mois", "chart", "green", Destination.SALES);
        java.math.BigDecimal last = b.revenueLastMonth();
        revenue.set(com.csme.desktop.ui.common.Formats.money(b.revenueThisMonth()));
        if (last.signum() > 0) {
            java.math.BigDecimal delta = b.revenueThisMonth().subtract(last).multiply(java.math.BigDecimal.valueOf(100))
                    .divide(last, 0, java.math.RoundingMode.HALF_UP);
            revenue.note((delta.signum() >= 0 ? "▲ +" : "▼ ") + delta.toPlainString() + " % sur le mois dernier",
                    delta.signum() >= 0 ? "success" : "danger");
        } else {
            revenue.note("Hors taxes, net des avoirs", null);
        }
        com.csme.desktop.ui.common.Kit.Stat collected = stat("Encaissé aujourd'hui", "cash", "mint", Destination.CASH)
                .set(com.csme.desktop.ui.common.Formats.money(b.collectedToday()))
                .note(b.openCashSessions() + " caisse(s) ouverte(s)", null);
        com.csme.desktop.ui.common.Kit.Stat receivable = stat("Créances clients", "receipt", "orange", Destination.FINANCE)
                .set(com.csme.desktop.ui.common.Formats.money(b.receivables()))
                .note(b.overdueReceivables().signum() == 0 ? "Aucun retard" : com.csme.desktop.ui.common.Formats.money(b.overdueReceivables())
                        + " en retard", b.overdueReceivables().signum() == 0 ? "success" : "danger");
        com.csme.desktop.ui.common.Kit.Stat stockValue = stat("Valeur du stock", "box", "teal", Destination.STOCK)
                .set(com.csme.desktop.ui.common.Formats.money(b.stockValue()))
                .note(b.lowStock() + b.outOfStock() == 0 ? "Aucune alerte" : (b.lowStock() + b.outOfStock()) + " alerte(s)",
                        b.lowStock() + b.outOfStock() == 0 ? "success" : "warning");
        body.getChildren().add(index++, com.csme.desktop.ui.common.Kit.stats(revenue, collected, receivable, stockValue));

        javafx.scene.chart.BarChart<String, Number> chart = new javafx.scene.chart.BarChart<>(new javafx.scene.chart.CategoryAxis(),
                new javafx.scene.chart.NumberAxis());
        chart.setLegendVisible(false);
        chart.setAnimated(false);
        chart.setPrefHeight(220);
        javafx.scene.chart.XYChart.Series<String, Number> series = new javafx.scene.chart.XYChart.Series<>();
        for (var d : b.revenueByDay()) {
            series.getData().add(new javafx.scene.chart.XYChart.Data<>(d.label(), d.amount()));
        }
        chart.getData().add(series);
        javafx.scene.layout.VBox sales = Ui.card(Ui.sectionTitle("Ventes des 14 derniers jours"), chart);
        javafx.scene.layout.VBox top = Ui.card(Ui.sectionTitle("Meilleures ventes du mois"));
        if (b.topProducts().isEmpty()) {
            top.getChildren().add(Ui.caption("Aucune vente ce mois-ci."));
        }
        int rank = 1;
        for (var p : b.topProducts()) {
            javafx.scene.control.Label n = new javafx.scene.control.Label(rank++ + ".  " + p.label());
            javafx.scene.control.Label a = new javafx.scene.control.Label(com.csme.desktop.ui.common.Formats.money(p.amount()));
            a.getStyleClass().add("csme-semibold");
            a.setMinWidth(Region.USE_PREF_SIZE);
            n.setMinWidth(60);
            HBox line = new HBox(8, n, Ui.spacer(), a);
            top.getChildren().add(line);
        }
        top.setMinWidth(360);
        top.setPrefWidth(400);
        HBox row = new HBox(18, sales, top);
        HBox.setHgrow(sales, Priority.ALWAYS);
        body.getChildren().add(index, row);
    }

    private com.csme.desktop.ui.common.Kit.Stat stat(String label, String icon, String tint, Destination d) {
        com.csme.desktop.ui.common.Kit.Stat st = new com.csme.desktop.ui.common.Kit.Stat(label, icon, tint);
        if (nav.canGo(d)) {
            st.node().setOnMouseClicked(e -> nav.go(d));
            st.node().setStyle("-fx-cursor: hand;");
        }
        return st;
    }

    private void render(CompanySummary s) {
        body.getChildren().clear();

        List<DashboardWidgets.Step> steps = setupSteps(s);
        if (steps.stream().anyMatch(st -> !st.done())) {
            body.getChildren().add(DashboardWidgets.checklist(steps));
        }

        List<String> alerts = new ArrayList<>();
        if (s.lockedUsers() > 0) {
            alerts.add(s.lockedUsers() + (s.lockedUsers() > 1 ? " comptes verrouillés" : " compte verrouillé"));
        }
        if (s.failedLoginsToday() > 0) {
            alerts.add(s.failedLoginsToday() + (s.failedLoginsToday() > 1 ? " échecs de connexion" : " échec de connexion")
                    + " aujourd'hui");
        }
        if (!alerts.isEmpty()) {
            Destination target = s.lockedUsers() > 0 ? Destination.USERS : Destination.AUDIT;
            body.getChildren().add(DashboardWidgets.alert("À surveiller : " + String.join(" · ", alerts),
                    nav.canGo(target) ? () -> nav.go(target) : null));
        }

        body.getChildren().add(DashboardWidgets.equalRow(14, List.of(
                DashboardWidgets.kpi("Utilisateurs actifs", s.activeUsers(), "users", "indigo", link(Destination.USERS)),
                DashboardWidgets.kpi("Agences", s.agencies(), "pin", "red", link(Destination.AGENCIES)),
                DashboardWidgets.kpi("Départements", s.departments(), "layers", "orange", link(Destination.DEPARTMENTS)),
                DashboardWidgets.kpi("Connexions aujourd'hui", s.successfulLoginsToday(), "activity", "green",
                        link(Destination.AUDIT)))));

        List<Region> quick = new ArrayList<>();
        addQuick(quick, "Nouvelle facture", "receipt", "green", Destination.SALES, ErpModule.SALES);
        addQuick(quick, "Vente comptoir", "cash", "mint", Destination.CASH, ErpModule.CASH);
        addQuick(quick, "Nouveau produit", "tag", "orange", Destination.PRODUCTS, ErpModule.PRODUCTS);
        addQuick(quick, "Nouveau client", "person-plus", "pink", Destination.CUSTOMERS, ErpModule.CUSTOMERS);
        addQuick(quick, "Nouvelle dépense", "wallet", "teal", Destination.FINANCE, ErpModule.FINANCE);
        addQuick(quick, "Bon de commande", "cart", "purple", Destination.PURCHASES, ErpModule.PURCHASES);
        addQuick(quick, "Nouvel utilisateur", "plus", "indigo", Destination.USERS, ErpModule.USERS);
        while (quick.size() > 6) {
            quick.removeLast();
        }
        if (!quick.isEmpty()) {
            body.getChildren().addAll(Ui.sectionTitle("Actions rapides"), DashboardWidgets.equalRow(12, quick));
        }

        HBox lower = new HBox(18, DashboardWidgets.loginChart("Activité des comptes", s.loginsLast14Days()),
                DashboardWidgets.recentActivity(s.recentActivity(),
                        nav.canGo(Destination.AUDIT) ? () -> nav.go(Destination.AUDIT) : null));
        HBox.setHgrow(lower.getChildren().getFirst(), Priority.ALWAYS);
        body.getChildren().add(lower);
    }

    private List<DashboardWidgets.Step> setupSteps(CompanySummary s) {
        List<DashboardWidgets.Step> steps = new ArrayList<>();
        if (ctx.session().can(ErpModule.SETTINGS, Action.UPDATE)) {
            steps.add(new DashboardWidgets.Step("Compléter les informations de l'entreprise",
                    "Raison sociale, adresse, téléphone et identifiant fiscal figureront sur vos documents.",
                    s.profileComplete(), "Compléter", () -> nav.go(Destination.SETTINGS)));
        }
        if (ctx.session().can(ErpModule.AGENCIES, Action.CREATE)) {
            steps.add(new DashboardWidgets.Step("Créer votre première agence",
                    "Chaque point de vente ou bureau est une agence.", s.agencies() > 0, "Créer",
                    () -> nav.goAndCreate(Destination.AGENCIES)));
        }
        if (ctx.session().can(ErpModule.DEPARTMENTS, Action.CREATE)) {
            steps.add(new DashboardWidgets.Step("Organiser les départements",
                    "Ventes, comptabilité, logistique… rattachés à une agence.", s.departments() > 0, "Créer",
                    () -> nav.goAndCreate(Destination.DEPARTMENTS)));
        }
        if (ctx.session().can(ErpModule.USERS, Action.CREATE)) {
            steps.add(new DashboardWidgets.Step("Ajouter vos collaborateurs",
                    "Créez leurs comptes et attribuez-leur un rôle.", s.activeUsers() > 1, "Ajouter",
                    () -> nav.goAndCreate(Destination.USERS)));
        }
        return steps;
    }

    private void addQuick(List<Region> quick, String label, String icon, String tint, Destination d, ErpModule module) {
        if (nav.canGo(d) && ctx.session().can(module, Action.CREATE)) {
            quick.add(DashboardWidgets.quickAction(label, icon, tint, () -> nav.goAndCreate(d)));
        }
    }

    private Runnable link(Destination d) {
        return nav.canGo(d) ? () -> nav.go(d) : null;
    }

    private static String salutation() {
        return LocalTime.now().getHour() >= 18 ? "Bonsoir" : "Bonjour";
    }

    private String firstName() {
        String full = ctx.session().user().fullName();
        return full == null ? "" : full.strip().split("\\s+")[0];
    }
}
