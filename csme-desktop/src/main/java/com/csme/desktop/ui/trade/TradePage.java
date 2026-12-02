package com.csme.desktop.ui.trade;

import com.csme.desktop.AppContext;
import com.csme.desktop.ui.common.Formats;
import com.csme.desktop.ui.common.Icons;
import com.csme.desktop.ui.common.Kit;
import com.csme.desktop.ui.common.Overlay;
import com.csme.desktop.ui.common.Page;
import com.csme.desktop.ui.common.Tables;
import com.csme.desktop.ui.common.Ui;
import com.csme.desktop.ui.common.ViewModel;
import com.csme.shared.dto.TradeDtos.DocumentSummary;
import com.csme.shared.dto.TradeDtos.SaveSalesTargetRequest;
import com.csme.shared.dto.TradeDtos.SalesTargetDto;
import com.csme.shared.dto.TradeDtos.SalespersonDto;
import com.csme.shared.dto.TradeDtos.TradeOverview;
import com.csme.shared.security.Action;
import com.csme.shared.security.ErpModule;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** Liste des documents d'un côté de la chaîne commerciale (ventes ou achats), avec indicateurs et filtres. */
public final class TradePage extends ViewModel implements Page {

    private static final String TEAM = "TEAM";

    private final AppContext ctx;
    private final Overlay overlay;
    private final TradeSide side;
    private final ObservableList<DocumentSummary> items = FXCollections.observableArrayList();
    private final FilteredList<DocumentSummary> filtered = new FilteredList<>(items);
    private final ObservableList<SalesTargetDto> targets = FXCollections.observableArrayList();
    private final Kit.Segmented<String> tabs;
    private final ComboBox<String> status = Kit.picker(List.of(), s -> s, "Tous les statuts");
    private final TextField search = Ui.searchField("Numéro, client, montant…", 260);
    private final StackPane content = new StackPane();
    private final Node documentsView;
    private final Node teamView;
    private final Kit.Stat s1;
    private final Kit.Stat s2;
    private final Kit.Stat s3;
    private final Kit.Stat s4;
    private final VBox root;
    private final boolean canCreate;

    public TradePage(AppContext ctx, Overlay overlay, TradeSide side) {
        this.ctx = ctx;
        this.overlay = overlay;
        this.side = side;
        this.canCreate = ctx.session().can(side.module(), Action.CREATE);
        List<String> tabKeys = new ArrayList<>(side.kinds());
        if (side.sale()) {
            tabKeys.add(TEAM);
        }
        tabs = new Kit.Segmented<>(k -> k.equals(TEAM) ? "Commerciaux" : side.kindLabels().get(k), tabKeys.toArray(String[]::new));
        if (side.sale()) {
            s1 = new Kit.Stat("Chiffre d'affaires du mois", "chart", "green");
            s2 = new Kit.Stat("Encaissé ce mois", "wallet", "mint");
            s3 = new Kit.Stat("Encours clients", "receipt", "orange");
            s4 = new Kit.Stat("Factures en retard", "clock", "red");
        } else {
            s1 = new Kit.Stat("Achats facturés du mois", "cart", "purple");
            s2 = new Kit.Stat("Réglé ce mois", "wallet", "mint");
            s3 = new Kit.Stat("Dettes fournisseurs", "receipt", "orange");
            s4 = new Kit.Stat("Commandes en cours", "truck", "blue");
        }

        TableView<DocumentSummary> table = Tables.table(Ui.emptyState(side.sale() ? "receipt" : "cart",
                side.sale() ? "Aucun document de vente" : "Aucun document d'achat",
                side.sale() ? "Établissez un devis ou une facture : le stock, l'encours client et la comptabilité suivent automatiquement."
                        : "Passez une commande à un fournisseur, réceptionnez-la, puis enregistrez sa facture et son règlement.", null));
        table.getColumns().addAll(List.of(
                Tables.width(Tables.titled("Document", d -> d.number() == null ? "Brouillon" : d.number(),
                        d -> side.singular(d.kind()) + (d.sourceNumber() == null ? "" : " · depuis " + d.sourceNumber())), 170, 190),
                Tables.width(Tables.text(side.partnerLabel(), d -> Kit.dash(d.partnerName())), 140, 200),
                Tables.width(Tables.text("Date", d -> Formats.date(d.issueDate())), 92, 92),
                Tables.width(Tables.text("Échéance", d -> Formats.date(d.dueDate())), 92, 92),
                Tables.width(Tables.number("Total TTC", DocumentSummary::total, Formats::money), 120, 130),
                Tables.width(Tables.number("Reste dû", DocumentSummary::due, v -> v.signum() == 0 ? "—" : Formats.money(v)), 110, 120),
                Tables.width(Tables.node("Statut", d -> Ui.badge(side.statusOf(d), side.toneOf(d))), 130, 140)));
        if (side.sale()) {
            table.getColumns().add(4, Tables.width(Tables.text("Commercial", d -> Kit.dash(d.salesperson())), 110, 140));
        }
        Tables.onDoubleClick(table, d -> sheet().open(d.id()));
        table.getColumns().add(Tables.menuColumn(d -> Ui.rowMenu(Ui.menuItem("Ouvrir", "file", () -> sheet().open(d.id())))));
        SortedList<DocumentSummary> sorted = new SortedList<>(filtered);
        sorted.comparatorProperty().bind(table.comparatorProperty());
        table.setItems(sorted);
        documentsView = table;
        teamView = buildTeam();
        content.getChildren().setAll(documentsView);
        VBox.setVgrow(content, Priority.ALWAYS);

        status.setPrefWidth(190);
        status.setMaxWidth(190);
        tabs.valueProperty().addListener((o, a, k) -> {
            boolean team = TEAM.equals(k);
            content.getChildren().setAll(team ? teamView : documentsView);
            status.setVisible(!team);
            status.setManaged(!team);
            search.setVisible(!team);
            search.setManaged(!team);
            if (team) {
                loadTargets();
            } else {
                load();
            }
        });
        status.valueProperty().addListener((o, a, b) -> refilter());
        search.textProperty().addListener((o, a, b) -> refilter());

        List<Node> actions = new ArrayList<>(List.of(Ui.spinner(busyProperty())));
        if (canCreate) {
            actions.add(newMenu());
        }
        root = new VBox(16, Ui.pageHeader(side.title(), side.subtitle(), actions.toArray(Node[]::new)), Ui.errorBanner(errorProperty()),
                Kit.stats(s1, s2, s3, s4), Kit.toolbar(tabs.node(), Ui.spacer(), status, search), content);
        root.getStyleClass().add("csme-page");
    }

    @Override
    public Node view() {
        return root;
    }

    @Override
    public void onShow() {
        if (TEAM.equals(tabs.value())) {
            loadTargets();
        } else {
            load();
        }
    }

    @Override
    public Optional<PrimaryAction> primaryAction() {
        if (!canCreate) {
            return Optional.empty();
        }
        String kind = side.sale() ? "INVOICE" : "ORDER";
        return Optional.of(new PrimaryAction("Nouvelle " + side.singular(kind).toLowerCase(), "plus", () -> create(kind)));
    }

    @Override
    public void focusSearch() {
        search.requestFocus();
    }

    private DocumentSheet sheet() {
        return new DocumentSheet(ctx, overlay, side, d -> load());
    }

    private MenuButton newMenu() {
        MenuButton menu = new MenuButton("Nouveau", Icons.of("plus", 15));
        menu.getStyleClass().add(atlantafx.base.theme.Styles.ACCENT);
        if (side.sale()) {
            menu.getItems().addAll(
                    Ui.menuItem("Facture", "receipt", () -> create("INVOICE")),
                    Ui.menuItem("Devis", "file", () -> create("QUOTE")),
                    Ui.menuItem("Commande client", "cart", () -> create("ORDER")));
            if (ctx.session().can(ErpModule.CASH, Action.CREATE)) {
                menu.getItems().addAll(new javafx.scene.control.SeparatorMenuItem(),
                        Ui.menuItem("Vente comptoir (encaissement immédiat)…", "cash", this::checkout));
            }
        } else {
            menu.getItems().addAll(
                    Ui.menuItem("Bon de commande", "cart", () -> create("ORDER")),
                    Ui.menuItem("Demande d'achat", "file", () -> create("REQUEST")),
                    Ui.menuItem("Facture fournisseur directe", "receipt", () -> create("INVOICE")));
        }
        return menu;
    }

    private void create(String kind) {
        DocumentEditor.open(ctx, overlay, side, kind, null, false, created -> {
            overlay.success(side.singular(kind) + " créé(e) en brouillon.");
            tabs.select(kind);
            load();
            sheet().open(created.id());
        });
    }

    private void checkout() {
        DocumentEditor.open(ctx, overlay, side, "INVOICE", null, true, invoice -> {
            overlay.success("Vente " + invoice.number() + " encaissée.");
            tabs.select("INVOICE");
            load();
            sheet().open(invoice.id());
        });
    }

    private void load() {
        String kind = tabs.value() == null || TEAM.equals(tabs.value()) ? side.kinds().getFirst() : tabs.value();
        execute(() -> new Object[] {ctx.api().documents(side.base(), kind), ctx.api().tradeOverview(side.overviewRoute())}, data -> {
            @SuppressWarnings("unchecked")
            List<DocumentSummary> docs = (List<DocumentSummary>) data[0];
            items.setAll(docs);
            List<String> statuses = new ArrayList<>();
            statuses.add(null);
            docs.stream().map(side::statusOf).distinct().sorted().forEach(statuses::add);
            String current = status.getValue();
            status.getItems().setAll(statuses);
            if (current != null && statuses.contains(current)) {
                status.setValue(current);
            }
            refilter();
            showOverview((TradeOverview) data[1]);
        });
    }

    private void refilter() {
        String st = status.getValue();
        filtered.setPredicate(d -> (st == null || st.equals(side.statusOf(d)))
                && Kit.matches(search.getText(), d.number(), d.partnerName(), d.salesperson(), Formats.amount(d.total())));
    }

    private void showOverview(TradeOverview o) {
        s1.set(Formats.money(o.invoicedThisMonth()));
        BigDecimal last = o.invoicedLastMonth();
        if (last.signum() > 0) {
            BigDecimal delta = o.invoicedThisMonth().subtract(last).multiply(BigDecimal.valueOf(100)).divide(last, 0, RoundingMode.HALF_UP);
            s1.note((delta.signum() >= 0 ? "▲ +" : "▼ ") + delta.toPlainString() + " % sur le mois précédent", delta.signum() >= 0 ? "success" : "danger");
        } else {
            s1.note("Mois précédent : " + Formats.money(last), null);
        }
        s2.set(Formats.money(o.collectedThisMonth()));
        s3.set(Formats.money(o.outstanding()));
        if (side.sale()) {
            s2.note(o.openQuotes() + " devis en cours · " + Formats.money(o.openQuotesAmount()), null);
            s4.set(Formats.number(o.overdueCount())).note(o.overdueCount() == 0 ? "Aucun retard" : Formats.money(o.overdue()) + " à relancer",
                    o.overdueCount() == 0 ? "success" : "danger");
        } else {
            s3.note(o.overdueCount() == 0 ? "Aucune échéance dépassée" : Formats.money(o.overdue()) + " échus", o.overdueCount() == 0 ? "success" : "warning");
            s4.set(Formats.number(o.openOrders())).note(o.openQuotes() + " demande(s) d'achat ouvertes", null);
        }
    }

    // ------------------------------------------------------------------ commerciaux

    private Node buildTeam() {
        TableView<SalesTargetDto> table = Tables.table(Ui.emptyState("target", "Aucun objectif ce mois-ci",
                "Fixez un objectif mensuel et un taux de commission à chaque commercial : le réalisé se calcule à partir des "
                        + "factures validées qui lui sont attribuées.", null));
        table.getColumns().addAll(List.of(
                Tables.node("", t -> Ui.avatar(t.userName(), 28)),
                Tables.titled("Commercial", SalesTargetDto::userName, t -> Formats.percent(t.commissionRate()) + " de commission"),
                Tables.number("Objectif", SalesTargetDto::targetAmount, Formats::money),
                Tables.number("Réalisé (HT)", SalesTargetDto::achieved, Formats::money),
                Tables.node("Progression", this::progress),
                Tables.number("Commission", SalesTargetDto::commission, Formats::money)));
        table.getColumns().getFirst().setMaxWidth(50);
        table.getColumns().getFirst().setMinWidth(50);
        table.setItems(targets);
        VBox.setVgrow(table, Priority.ALWAYS);
        VBox box = new VBox(10, table);
        if (ctx.session().can(ErpModule.SALES, Action.UPDATE)) {
            var button = Ui.secondary("Fixer un objectif", "target");
            button.setOnAction(e -> openTarget());
            HBox bar = new HBox(Ui.caption("Mois en cours : " + LocalDate.now().getMonth().getDisplayName(java.time.format.TextStyle.FULL,
                    java.util.Locale.FRANCE) + " " + LocalDate.now().getYear()), Ui.spacer(), button);
            bar.setAlignment(Pos.CENTER_LEFT);
            box.getChildren().addFirst(bar);
        }
        return box;
    }

    private Node progress(SalesTargetDto t) {
        double ratio = t.targetAmount().signum() == 0 ? 0 : t.achieved().divide(t.targetAmount(), 4, RoundingMode.HALF_UP).doubleValue();
        ProgressBar bar = new ProgressBar(Math.min(1, ratio));
        bar.setPrefWidth(120);
        Label pct = new Label(t.targetAmount().signum() == 0 ? "—" : Math.round(ratio * 100) + " %");
        pct.getStyleClass().add(ratio >= 1 ? "csme-tone-success" : ratio >= 0.6 ? "csme-tone-accent" : "csme-tone-warning");
        HBox box = new HBox(8, bar, pct);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    private void loadTargets() {
        execute(() -> ctx.api().salesTargets(LocalDate.now().withDayOfMonth(1)), targets::setAll);
    }

    private void openTarget() {
        execute(() -> ctx.api().salespeople(), people -> {
            ComboBox<SalespersonDto> who = Kit.picker(people, SalespersonDto::fullName, "Commercial");
            TextField amount = Kit.decimal(null, "Objectif HT du mois");
            TextField rate = Kit.decimal(null, "0");
            Ui.Form form = new Ui.Form().field("userId", "Commercial", who)
                    .pair("targetAmount", "Objectif (" + Formats.currencySymbol() + ")", amount, "commissionRate", "Commission (%)", rate);
            Kit.editor(overlay, "Objectif du mois", form, "Enregistrer", 540, () -> ctx.api().saveSalesTarget(new SaveSalesTargetRequest(
                    who.getValue() == null ? null : who.getValue().id(), LocalDate.now().withDayOfMonth(1), Kit.number(amount),
                    Kit.number(rate))), list -> {
                targets.setAll(list);
                overlay.success("Objectif enregistré.");
            });
        });
    }
}
