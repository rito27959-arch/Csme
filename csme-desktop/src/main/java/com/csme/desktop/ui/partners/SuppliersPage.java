package com.csme.desktop.ui.partners;

import com.csme.desktop.AppContext;
import com.csme.desktop.ui.common.Formats;
import com.csme.desktop.ui.common.Kit;
import com.csme.desktop.ui.common.Overlay;
import com.csme.desktop.ui.common.Page;
import com.csme.desktop.ui.common.Tables;
import com.csme.desktop.ui.common.Ui;
import com.csme.desktop.ui.common.ViewModel;
import com.csme.shared.dto.PartnerDtos.SaveSupplierRequest;
import com.csme.shared.dto.PartnerDtos.SupplierDto;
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
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** Fournisseurs : fiche, dettes en cours, volume d'achats. */
public final class SuppliersPage extends ViewModel implements Page {

    private enum Filter { ACTIVE, DUE, ARCHIVED }

    private final AppContext ctx;
    private final Overlay overlay;
    private final ObservableList<SupplierDto> items = FXCollections.observableArrayList();
    private final FilteredList<SupplierDto> filtered = new FilteredList<>(items);
    private final VBox root;
    private final TextField search = Ui.searchField("Nom, code, contact, ville…", 280);
    private final Kit.Segmented<Filter> filter = new Kit.Segmented<>(f -> switch (f) {
        case ACTIVE -> "Actifs";
        case DUE -> "À payer";
        case ARCHIVED -> "Archivés";
    }, Filter.values());
    private final Kit.Stat count = new Kit.Stat("Fournisseurs actifs", "truck", "brown");
    private final Kit.Stat due = new Kit.Stat("Dettes fournisseurs", "wallet", "red");
    private final Kit.Stat volume = new Kit.Stat("Achats facturés", "cart", "purple");
    private final boolean canCreate;
    private final boolean canUpdate;

    public SuppliersPage(AppContext ctx, Overlay overlay) {
        this.ctx = ctx;
        this.overlay = overlay;
        this.canCreate = ctx.session().can(ErpModule.SUPPLIERS, Action.CREATE);
        this.canUpdate = ctx.session().can(ErpModule.SUPPLIERS, Action.UPDATE);

        TableView<SupplierDto> table = Tables.table(Ui.emptyState("truck", "Aucun fournisseur",
                "Ajoutez vos fournisseurs pour passer des commandes, réceptionner la marchandise et suivre ce que vous leur devez.",
                canCreate ? createButton() : null));
        table.getColumns().addAll(List.of(
                Tables.node("", s -> Ui.avatar(s.name(), 30)),
                Tables.titled("Fournisseur", SupplierDto::name, SupplierDto::code),
                Tables.text("Contact", s -> Kit.dash(s.contact())),
                Tables.text("Téléphone", s -> Kit.dash(s.phone())),
                Tables.text("Ville", s -> Kit.dash(s.city())),
                Tables.number("Reste à payer", SupplierDto::balance, Formats::money),
                Tables.number("Achats", SupplierDto::purchases, Formats::money),
                Tables.node("Statut", s -> !s.active() ? Ui.badge("Archivé", "neutral")
                        : s.balance().signum() > 0 ? Ui.badge("À payer", "warning") : Ui.badge("À jour", "success"))));
        table.getColumns().getFirst().setMaxWidth(52);
        table.getColumns().getFirst().setMinWidth(52);
        if (canUpdate) {
            table.getColumns().add(Tables.menuColumn(this::rowActions));
            Tables.onDoubleClick(table, this::openEditor);
        }
        SortedList<SupplierDto> sorted = new SortedList<>(filtered);
        sorted.comparatorProperty().bind(table.comparatorProperty());
        table.setItems(sorted);
        VBox.setVgrow(table, Priority.ALWAYS);
        search.textProperty().addListener((o, a, b) -> refilter());
        filter.valueProperty().addListener((o, a, b) -> refilter());
        refilter();

        HBox header = canCreate
                ? Ui.pageHeader("Fournisseurs", "Partenaires d'approvisionnement", Ui.spinner(busyProperty()), createButton())
                : Ui.pageHeader("Fournisseurs", "Partenaires d'approvisionnement", Ui.spinner(busyProperty()));
        root = new VBox(16, header, Ui.errorBanner(errorProperty()), Kit.stats(count, due, volume),
                Kit.toolbar(filter.node(), Ui.spacer(), search), table);
        root.getStyleClass().add("csme-page");
    }

    @Override
    public Node view() {
        return root;
    }

    @Override
    public void onShow() {
        execute(() -> ctx.api().suppliers(), list -> {
            items.setAll(list);
            refreshStats();
        });
    }

    @Override
    public Optional<PrimaryAction> primaryAction() {
        return canCreate ? Optional.of(new PrimaryAction("Nouveau fournisseur", "plus", () -> openEditor(null))) : Optional.empty();
    }

    @Override
    public void focusSearch() {
        search.requestFocus();
    }

    private void refilter() {
        Filter f = filter.value();
        filtered.setPredicate(s -> Kit.matches(search.getText(), s.name(), s.code(), s.contact(), s.city(), s.phone())
                && switch (f == null ? Filter.ACTIVE : f) {
                    case ACTIVE -> s.active();
                    case DUE -> s.balance().signum() > 0;
                    case ARCHIVED -> !s.active();
                });
    }

    private void refreshStats() {
        long active = items.stream().filter(SupplierDto::active).count();
        BigDecimal owed = items.stream().map(SupplierDto::balance).reduce(BigDecimal.ZERO, BigDecimal::add);
        long creditors = items.stream().filter(s -> s.balance().signum() > 0).count();
        count.set(Formats.number(active));
        due.set(Formats.money(owed)).note(creditors == 0 ? "Aucune facture en attente" : creditors + " fournisseur(s) à régler",
                creditors == 0 ? "success" : "warning");
        volume.set(Formats.money(items.stream().map(SupplierDto::purchases).reduce(BigDecimal.ZERO, BigDecimal::add)));
    }

    private Button createButton() {
        Button b = Ui.primary("Nouveau fournisseur", "plus");
        b.setOnAction(e -> openEditor(null));
        return b;
    }

    private Node rowActions(SupplierDto s) {
        return Ui.rowMenu(
                Ui.menuItem("Modifier…", "edit", () -> openEditor(s)),
                new SeparatorMenuItem(),
                Ui.menuItem(s.active() ? "Archiver" : "Réactiver", s.active() ? "power" : "check",
                        () -> execute(() -> ctx.api().setSupplierActive(s.id(), !s.active()), updated -> {
                            items.replaceAll(x -> x.id().equals(updated.id()) ? updated : x);
                            refreshStats();
                            overlay.success(updated.active() ? "Fournisseur réactivé." : "Fournisseur archivé.");
                        }, err -> overlay.error(err.getMessage()))));
    }

    private void openEditor(SupplierDto existing) {
        openEditor(ctx, overlay, existing, saved -> {
            if (existing == null) {
                items.add(saved);
            } else {
                items.replaceAll(x -> x.id().equals(saved.id()) ? saved : x);
            }
            refreshStats();
            overlay.success("Fournisseur « " + saved.name() + " » enregistré.");
        });
    }

    public static void openEditor(AppContext ctx, Overlay overlay, SupplierDto existing, Consumer<SupplierDto> done) {
        boolean isNew = existing == null;
        TextField name = Kit.text(isNew ? null : existing.name(), "Raison sociale");
        TextField code = Kit.text(isNew ? null : existing.code(), "Automatique (FRN-0001…)");
        TextField contact = Kit.text(isNew ? null : existing.contact(), "Interlocuteur");
        TextField phone = Kit.text(isNew ? null : existing.phone());
        TextField email = Kit.text(isNew ? null : existing.email());
        TextField address = Kit.text(isNew ? null : existing.address());
        TextField city = Kit.text(isNew ? null : existing.city());
        TextField taxId = Kit.text(isNew ? null : existing.taxId());
        var notes = Kit.area(isNew ? null : existing.notes(), 2);
        Ui.Form form = new Ui.Form()
                .pair("name", "Nom", name, "code", "Code", code)
                .pair("contact", "Contact", contact, "phone", "Téléphone", phone)
                .pair("email", "Adresse électronique", email, "city", "Ville", city)
                .pair("address", "Adresse", address, "taxId", "Identifiant fiscal", taxId)
                .field("notes", "Notes (délais, conditions de paiement…)", notes);
        Kit.editor(overlay, isNew ? "Nouveau fournisseur" : "Modifier le fournisseur", form,
                isNew ? "Créer le fournisseur" : "Enregistrer", 620, () -> {
                    SaveSupplierRequest r = new SaveSupplierRequest(code.getText(), name.getText(), contact.getText(),
                            phone.getText(), email.getText(), address.getText(), city.getText(), taxId.getText(), notes.getText());
                    return isNew ? ctx.api().createSupplier(r) : ctx.api().updateSupplier(existing.id(), r);
                }, done);
    }
}
