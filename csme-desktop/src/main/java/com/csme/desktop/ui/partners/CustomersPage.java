package com.csme.desktop.ui.partners;

import com.csme.desktop.AppContext;
import com.csme.desktop.ui.common.Formats;
import com.csme.desktop.ui.common.Kit;
import com.csme.desktop.ui.common.Overlay;
import com.csme.desktop.ui.common.Page;
import com.csme.desktop.ui.common.Tables;
import com.csme.desktop.ui.common.Ui;
import com.csme.desktop.ui.common.ViewModel;
import com.csme.shared.dto.PartnerDtos.CustomerDto;
import com.csme.shared.dto.PartnerDtos.SaveCustomerRequest;
import com.csme.shared.security.Action;
import com.csme.shared.security.ErpModule;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** Clients : fiche, encours, chiffre d'affaires, plafond de crédit. */
public final class CustomersPage extends ViewModel implements Page {

    private enum Filter { ALL, ACTIVE, DEBTORS, ARCHIVED }

    private final AppContext ctx;
    private final Overlay overlay;
    private final ObservableList<CustomerDto> items = FXCollections.observableArrayList();
    private final FilteredList<CustomerDto> filtered = new FilteredList<>(items);
    private final VBox root;
    private final TextField search = Ui.searchField("Nom, code, téléphone, ville…", 280);
    private final Kit.Segmented<Filter> filter = new Kit.Segmented<>(f -> switch (f) {
        case ALL -> "Tous";
        case ACTIVE -> "Actifs";
        case DEBTORS -> "Avec encours";
        case ARCHIVED -> "Archivés";
    }, Filter.values());
    private final Kit.Stat count = new Kit.Stat("Clients actifs", "users", "pink");
    private final Kit.Stat outstanding = new Kit.Stat("Encours clients", "wallet", "orange");
    private final Kit.Stat revenue = new Kit.Stat("Chiffre d'affaires facturé", "chart", "green");
    private final Kit.Stat overLimit = new Kit.Stat("Plafond de crédit dépassé", "shield", "red");
    private final boolean canCreate;
    private final boolean canUpdate;

    public CustomersPage(AppContext ctx, Overlay overlay) {
        this.ctx = ctx;
        this.overlay = overlay;
        this.canCreate = ctx.session().can(ErpModule.CUSTOMERS, Action.CREATE);
        this.canUpdate = ctx.session().can(ErpModule.CUSTOMERS, Action.UPDATE);

        TableView<CustomerDto> table = Tables.table(Ui.emptyState("users", "Aucun client",
                "Enregistrez vos clients pour leur établir devis et factures, suivre leur encours et leur historique d'achat.",
                canCreate ? createButton() : null));
        table.getColumns().addAll(List.of(
                Tables.node("", c -> Ui.avatar(c.name(), 30)),
                Tables.titled("Client", CustomerDto::name, c -> c.code() + (c.kind().equals("INDIVIDUAL") ? " · Particulier" : " · Entreprise")),
                Tables.text("Téléphone", c -> Kit.dash(c.phone())),
                Tables.text("Ville", c -> Kit.dash(c.city())),
                Tables.number("Encours", CustomerDto::balance, Formats::money),
                Tables.number("CA facturé", CustomerDto::revenue, Formats::money),
                Tables.node("Statut", this::status)));
        table.getColumns().getFirst().setMaxWidth(52);
        table.getColumns().getFirst().setMinWidth(52);
        if (canUpdate) {
            table.getColumns().add(Tables.menuColumn(this::rowActions));
            Tables.onDoubleClick(table, this::openEditor);
        }
        SortedList<CustomerDto> sorted = new SortedList<>(filtered);
        sorted.comparatorProperty().bind(table.comparatorProperty());
        table.setItems(sorted);
        VBox.setVgrow(table, Priority.ALWAYS);

        search.textProperty().addListener((o, a, b) -> refilter());
        filter.valueProperty().addListener((o, a, b) -> refilter());

        HBox header = canCreate
                ? Ui.pageHeader("Clients", "Portefeuille clients, encours et historique", Ui.spinner(busyProperty()), createButton())
                : Ui.pageHeader("Clients", "Portefeuille clients, encours et historique", Ui.spinner(busyProperty()));
        root = new VBox(16, header, Ui.errorBanner(errorProperty()),
                Kit.stats(count, outstanding, revenue, overLimit),
                Kit.toolbar(filter.node(), Ui.spacer(), search), table);
        root.getStyleClass().add("csme-page");
    }

    @Override
    public Node view() {
        return root;
    }

    @Override
    public void onShow() {
        execute(() -> ctx.api().customers(), list -> {
            items.setAll(list);
            refreshStats();
        });
    }

    @Override
    public Optional<PrimaryAction> primaryAction() {
        return canCreate ? Optional.of(new PrimaryAction("Nouveau client", "plus", () -> openEditor(null))) : Optional.empty();
    }

    @Override
    public void focusSearch() {
        search.requestFocus();
    }

    private void refilter() {
        String q = search.getText();
        Filter f = filter.value();
        filtered.setPredicate(c -> Kit.matches(q, c.name(), c.code(), c.phone(), c.city(), c.email())
                && switch (f == null ? Filter.ALL : f) {
                    case ALL -> true;
                    case ACTIVE -> c.active();
                    case DEBTORS -> c.balance().signum() > 0;
                    case ARCHIVED -> !c.active();
                });
    }

    private void refreshStats() {
        long active = items.stream().filter(CustomerDto::active).count();
        BigDecimal due = items.stream().map(CustomerDto::balance).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal ca = items.stream().map(CustomerDto::revenue).reduce(BigDecimal.ZERO, BigDecimal::add);
        long debtors = items.stream().filter(c -> c.balance().signum() > 0).count();
        long over = items.stream().filter(this::overLimit).count();
        count.set(Formats.number(active)).note(items.size() - active > 0 ? (items.size() - active) + " archivé(s)" : null, null);
        outstanding.set(Formats.money(due)).note(debtors == 0 ? "Aucun impayé" : debtors + " client(s) débiteur(s)",
                debtors == 0 ? "success" : "warning");
        revenue.set(Formats.money(ca));
        overLimit.set(Formats.number(over)).note(over == 0 ? "Tout est en règle" : "À relancer en priorité", over == 0 ? "success" : "danger");
    }

    private boolean overLimit(CustomerDto c) {
        return c.creditLimit() != null && c.balance().compareTo(c.creditLimit()) > 0;
    }

    private Node status(CustomerDto c) {
        if (!c.active()) {
            return Ui.badge("Archivé", "neutral");
        }
        if (overLimit(c)) {
            return Ui.badge("Plafond dépassé", "danger");
        }
        return c.balance().signum() > 0 ? Ui.badge("Encours", "warning") : Ui.badge("À jour", "success");
    }

    private Button createButton() {
        Button b = Ui.primary("Nouveau client", "plus");
        b.setOnAction(e -> openEditor(null));
        return b;
    }

    private Node rowActions(CustomerDto c) {
        return Ui.rowMenu(
                Ui.menuItem("Modifier…", "edit", () -> openEditor(c)),
                new SeparatorMenuItem(),
                Ui.menuItem(c.active() ? "Archiver" : "Réactiver", c.active() ? "power" : "check",
                        () -> execute(() -> ctx.api().setCustomerActive(c.id(), !c.active()), updated -> {
                            replace(updated);
                            overlay.success(updated.active() ? "Client réactivé." : "Client archivé.");
                        }, err -> overlay.error(err.getMessage()))));
    }

    private void replace(CustomerDto updated) {
        items.replaceAll(x -> x.id().equals(updated.id()) ? updated : x);
        refreshStats();
    }

    private void openEditor(CustomerDto existing) {
        openEditor(ctx, overlay, existing, saved -> {
            if (existing == null) {
                items.add(saved);
                refreshStats();
            } else {
                replace(saved);
            }
            overlay.success("Client « " + saved.name() + " » enregistré.");
        });
    }

    /** Feuille de création / modification, réutilisée depuis les ventes (« nouveau client » à la volée). */
    public static void openEditor(AppContext ctx, Overlay overlay, CustomerDto existing, Consumer<CustomerDto> done) {
        boolean isNew = existing == null;
        ComboBox<String> kind = Kit.picker(List.of("COMPANY", "INDIVIDUAL"),
                k -> k.equals("COMPANY") ? "Entreprise" : "Particulier", null);
        kind.getSelectionModel().select(isNew ? "COMPANY" : existing.kind());
        TextField name = Kit.text(isNew ? null : existing.name(), "Raison sociale ou nom complet");
        TextField code = Kit.text(isNew ? null : existing.code(), "Automatique (CLI-0001…)");
        TextField phone = Kit.text(isNew ? null : existing.phone(), "+237 6 …");
        TextField email = Kit.text(isNew ? null : existing.email());
        TextField address = Kit.text(isNew ? null : existing.address());
        TextField city = Kit.text(isNew ? null : existing.city());
        TextField taxId = Kit.text(isNew ? null : existing.taxId(), "NIU / numéro de contribuable");
        TextField limit = Kit.decimal(isNew ? null : existing.creditLimit(), "Aucun plafond");
        var notes = Kit.area(isNew ? null : existing.notes(), 2);
        Ui.Form form = new Ui.Form()
                .pair("name", "Nom", name, "kind", "Type", kind)
                .pair("code", "Code", code, "phone", "Téléphone", phone)
                .pair("email", "Adresse électronique", email, "city", "Ville", city)
                .field("address", "Adresse", address)
                .pair("taxId", "Identifiant fiscal", taxId, "creditLimit", "Plafond de crédit (" + Formats.currencySymbol() + ")", limit)
                .field("notes", "Notes", notes);
        Kit.editor(overlay, isNew ? "Nouveau client" : "Modifier le client", form, isNew ? "Créer le client" : "Enregistrer", 620,
                () -> {
                    SaveCustomerRequest r = new SaveCustomerRequest(code.getText(), name.getText(), kind.getValue(),
                            phone.getText(), email.getText(), address.getText(), city.getText(), taxId.getText(),
                            Kit.number(limit), notes.getText());
                    return isNew ? ctx.api().createCustomer(r) : ctx.api().updateCustomer(existing.id(), r);
                }, done);
    }
}
