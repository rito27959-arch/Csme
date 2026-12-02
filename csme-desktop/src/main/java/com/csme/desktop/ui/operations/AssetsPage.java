package com.csme.desktop.ui.operations;

import com.csme.desktop.AppContext;
import com.csme.desktop.ui.common.Formats;
import com.csme.desktop.ui.common.Kit;
import com.csme.desktop.ui.common.Overlay;
import com.csme.desktop.ui.common.Page;
import com.csme.desktop.ui.common.Tables;
import com.csme.desktop.ui.common.Ui;
import com.csme.desktop.ui.common.ViewModel;
import com.csme.shared.dto.AgencyDtos.AgencyDto;
import com.csme.shared.dto.HrDtos.EmployeeDto;
import com.csme.shared.dto.OperationsDtos.AssetDto;
import com.csme.shared.dto.OperationsDtos.AssetEventDto;
import com.csme.shared.dto.OperationsDtos.AssetEventRequest;
import com.csme.shared.dto.OperationsDtos.SaveAssetRequest;
import com.csme.shared.security.Action;
import com.csme.shared.security.ErpModule;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** Patrimoine : véhicules, matériel, bâtiments… valeur nette (amortissement linéaire), affectation, entretiens. */
public final class AssetsPage extends ViewModel implements Page {

    static final Map<String, String> CATEGORIES = Map.of("BUILDING", "Bâtiment", "VEHICLE", "Véhicule", "EQUIPMENT", "Matériel",
            "IT", "Informatique", "FURNITURE", "Mobilier", "LAND", "Terrain", "OTHER", "Autre");
    static final Map<String, String> ICONS = Map.of("BUILDING", "building", "VEHICLE", "car", "EQUIPMENT", "factory", "IT", "dashboard",
            "FURNITURE", "layers", "LAND", "pin", "OTHER", "box");
    static final Map<String, String> EVENTS = Map.of("MAINTENANCE", "Entretien", "REPAIR", "Réparation", "INCIDENT", "Incident",
            "INSPECTION", "Contrôle", "TRANSFER", "Transfert");

    private final AppContext ctx;
    private final Overlay overlay;
    private final ObservableList<AssetDto> items = FXCollections.observableArrayList();
    private final FilteredList<AssetDto> filtered = new FilteredList<>(items);
    private final TextField search = Ui.searchField("Code, désignation, numéro de série…", 280);
    private final Kit.Stat gross = new Kit.Stat("Valeur d'acquisition", "wallet", "brown");
    private final Kit.Stat net = new Kit.Stat("Valeur nette comptable", "chart", "green");
    private final Kit.Stat vehicles = new Kit.Stat("Véhicules", "car", "blue");
    private final Kit.Stat maintenance = new Kit.Stat("Coût des entretiens", "settings", "orange");
    private final VBox root;
    private final boolean canCreate;
    private final boolean canUpdate;

    public AssetsPage(AppContext ctx, Overlay overlay) {
        this.ctx = ctx;
        this.overlay = overlay;
        this.canCreate = ctx.session().can(ErpModule.ASSETS, Action.CREATE);
        this.canUpdate = ctx.session().can(ErpModule.ASSETS, Action.UPDATE);
        TableView<AssetDto> table = Tables.table(Ui.emptyState("car", "Aucun bien", "Enregistrez véhicules, ordinateurs, machines "
                + "et locaux : leur valeur nette se calcule automatiquement et leurs entretiens sont tracés.", null));
        table.getColumns().addAll(List.of(
                Tables.node("", a -> Ui.tile(ICONS.getOrDefault(a.category(), "box"), "DISPOSED".equals(a.status()) ? "gray" : "brown", 28)),
                Tables.titled("Bien", AssetDto::name, a -> a.code() + " · " + CATEGORIES.get(a.category())
                        + (a.serialNumber() == null ? "" : " · " + a.serialNumber())),
                Tables.text("Affectation", a -> a.employeeName() != null ? a.employeeName() : Kit.dash(a.agencyName())),
                Tables.text("Acquis le", a -> Formats.date(a.acquiredOn())),
                Tables.number("Valeur d'achat", AssetDto::cost, Formats::money),
                Tables.number("Valeur nette", AssetDto::netBookValue, Formats::money),
                Tables.node("Amorti", a -> {
                    double ratio = a.cost().signum() == 0 ? 0 : a.accumulatedDepreciation().doubleValue() / a.cost().doubleValue();
                    ProgressBar bar = new ProgressBar(ratio);
                    bar.setPrefWidth(90);
                    return new HBox(6, bar, Ui.caption(Math.round(ratio * 100) + " %"));
                }),
                Tables.node("État", a -> switch (a.status()) {
                    case "IN_SERVICE" -> Ui.badge("En service", "success");
                    case "MAINTENANCE" -> Ui.badge("En entretien", "warning");
                    default -> Ui.badge("Sorti", "neutral");
                })));
        table.getColumns().getFirst().setMaxWidth(52);
        table.getColumns().getFirst().setMinWidth(52);
        if (canUpdate) {
            table.getColumns().add(Tables.menuColumn(a -> Ui.rowMenu(
                    Ui.menuItem("Modifier…", "edit", () -> openAsset(a)),
                    Ui.menuItem("Entretiens et incidents…", "settings", () -> openEvents(a)),
                    new SeparatorMenuItem(),
                    Ui.menuItem(a.status().equals("MAINTENANCE") ? "Remettre en service" : "Mettre en entretien", "refresh",
                            () -> status(a, a.status().equals("MAINTENANCE") ? "IN_SERVICE" : "MAINTENANCE")),
                    Ui.menuItem("Sortir du patrimoine…", "trash", () -> overlay.confirm("Sortir « " + a.name() + " » ?",
                            "Vente, mise au rebut ou perte : le bien reste dans l'historique mais n'est plus amorti.", "Sortir", true,
                            () -> status(a, "DISPOSED"))))));
            Tables.onDoubleClick(table, this::openEvents);
        }
        SortedList<AssetDto> sorted = new SortedList<>(filtered);
        sorted.comparatorProperty().bind(table.comparatorProperty());
        table.setItems(sorted);
        VBox.setVgrow(table, Priority.ALWAYS);
        search.textProperty().addListener((o, a, b) -> filtered.setPredicate(x -> Kit.matches(b, x.code(), x.name(), x.serialNumber(),
                x.employeeName(), x.agencyName())));
        List<Node> actions = new ArrayList<>(List.of(Ui.spinner(busyProperty())));
        if (canCreate) {
            Button add = Ui.primary("Nouveau bien", "plus");
            add.setOnAction(e -> openAsset(null));
            actions.add(add);
        }
        root = new VBox(16, Ui.pageHeader("Patrimoine", "Immobilisations, véhicules, matériel et entretiens", actions.toArray(Node[]::new)),
                Ui.errorBanner(errorProperty()), Kit.stats(gross, net, vehicles, maintenance), Kit.toolbar(Ui.spacer(), search), table);
        root.getStyleClass().add("csme-page");
    }

    @Override
    public Node view() {
        return root;
    }

    @Override
    public void onShow() {
        execute(ctx.api()::assets, list -> {
            items.setAll(list);
            List<AssetDto> live = list.stream().filter(a -> !a.status().equals("DISPOSED")).toList();
            gross.set(Formats.money(live.stream().map(AssetDto::cost).reduce(BigDecimal.ZERO, BigDecimal::add)));
            net.set(Formats.money(live.stream().map(AssetDto::netBookValue).reduce(BigDecimal.ZERO, BigDecimal::add)));
            vehicles.set(Formats.number(live.stream().filter(a -> a.category().equals("VEHICLE")).count()))
                    .note(live.stream().filter(a -> a.status().equals("MAINTENANCE")).count() + " bien(s) en entretien", null);
            maintenance.set(Formats.money(list.stream().map(AssetDto::maintenanceCost).reduce(BigDecimal.ZERO, BigDecimal::add)));
        });
    }

    @Override
    public Optional<PrimaryAction> primaryAction() {
        return canCreate ? Optional.of(new PrimaryAction("Nouveau bien", "plus", () -> openAsset(null))) : Optional.empty();
    }

    @Override
    public void focusSearch() {
        search.requestFocus();
    }

    private void status(AssetDto a, String status) {
        execute(() -> ctx.api().setAssetStatus(a.id(), status), updated -> {
            overlay.success("État mis à jour.");
            onShow();
        }, err -> overlay.error(err.getMessage()));
    }

    private void openAsset(AssetDto existing) {
        execute(() -> new Object[] {ctx.session().can(ErpModule.AGENCIES, Action.VIEW) ? ctx.api().agencies() : List.of(),
                ctx.session().can(ErpModule.HR, Action.VIEW) ? ctx.api().employees() : List.of()}, data -> {
            @SuppressWarnings("unchecked")
            List<AgencyDto> agencies = new ArrayList<>((List<AgencyDto>) data[0]);
            agencies.addFirst(null);
            @SuppressWarnings("unchecked")
            List<EmployeeDto> staff = new ArrayList<>(((List<EmployeeDto>) data[1]).stream().filter(e -> e.status().equals("ACTIVE")).toList());
            staff.addFirst(null);
            boolean isNew = existing == null;
            TextField name = Kit.text(isNew ? null : existing.name(), "Toyota Hilux, ordinateur portable…");
            TextField code = Kit.text(isNew ? null : existing.code(), "Automatique (IMMO-0001…)");
            ComboBox<String> category = Kit.picker(List.of("VEHICLE", "EQUIPMENT", "IT", "FURNITURE", "BUILDING", "LAND", "OTHER"),
                    CATEGORIES::get, null);
            category.getSelectionModel().select(isNew ? "EQUIPMENT" : existing.category());
            var acquired = Kit.date(isNew ? LocalDate.now() : existing.acquiredOn());
            TextField cost = Kit.decimal(isNew ? null : existing.cost(), "0");
            TextField life = Kit.decimal(isNew ? BigDecimal.valueOf(5) : BigDecimal.valueOf(existing.usefulLifeYears()), "5");
            ComboBox<AgencyDto> agency = Kit.picker(agencies, AgencyDto::name, "Aucune");
            ComboBox<EmployeeDto> employee = Kit.picker(staff, EmployeeDto::fullName, "Aucun");
            TextField serial = Kit.text(isNew ? null : existing.serialNumber(), "Immatriculation, n° de série…");
            var notes = Kit.area(isNew ? null : existing.notes(), 2);
            if (!isNew) {
                Kit.select(agency, AgencyDto::id, existing.agencyId());
                Kit.select(employee, EmployeeDto::id, existing.employeeId());
            }
            Ui.Form form = new Ui.Form().pair("name", "Désignation", name, "code", "Code", code)
                    .pair("category", "Catégorie", category, "acquiredOn", "Date d'acquisition", acquired)
                    .pair("cost", "Valeur d'achat (" + Formats.currencySymbol() + ")", cost, "usefulLifeYears", "Durée d'amortissement (ans)", life)
                    .pair("agencyId", "Agence", agency, "employeeId", "Confié à", employee)
                    .field("serialNumber", "Identification", serial)
                    .field("notes", "Notes", notes);
            Kit.editor(overlay, isNew ? "Nouveau bien" : existing.name(), form, isNew ? "Enregistrer le bien" : "Enregistrer", 660, () -> {
                BigDecimal years = Kit.number(life);
                return ctx.api().saveAsset(isNew ? null : existing.id(), new SaveAssetRequest(code.getText(), name.getText(),
                        category.getValue(), acquired.getValue(), Kit.number(cost), years == null ? null : years.intValue(),
                        agency.getValue() == null ? null : agency.getValue().id(), employee.getValue() == null ? null : employee.getValue().id(),
                        serial.getText(), notes.getText()));
            }, a -> {
                overlay.success("« " + a.name() + " » enregistré (" + a.code() + ").");
                onShow();
            });
        });
    }

    private void openEvents(AssetDto a) {
        execute(() -> ctx.api().assetEvents(a.id()), events -> {
            TableView<AssetEventDto> table = Tables.table("Aucune intervention enregistrée.");
            table.getColumns().addAll(List.of(
                    Tables.text("Date", e -> Formats.date(e.occurredOn())),
                    Tables.node("Type", e -> Ui.badge(EVENTS.get(e.kind()), e.kind().equals("INCIDENT") ? "danger" : "accent")),
                    Tables.text("Description", AssetEventDto::note),
                    Tables.number("Coût", AssetEventDto::cost, Formats::money),
                    Tables.text("Par", e -> Kit.dash(e.userEmail()))));
            table.getItems().setAll(events);
            table.setPrefHeight(240);
            ComboBox<String> kind = Kit.picker(List.of("MAINTENANCE", "REPAIR", "INCIDENT", "INSPECTION", "TRANSFER"), EVENTS::get, null);
            kind.getSelectionModel().select("MAINTENANCE");
            var date = Kit.date(LocalDate.now());
            TextField cost = Kit.decimal(null, "0");
            TextField note = Kit.text(null, "Vidange et pneus, remplacement de l'écran…");
            Ui.Form form = new Ui.Form().pair("kind", "Type", kind, "occurredOn", "Date", date)
                    .pair("cost", "Coût (" + Formats.currencySymbol() + ")", cost, "note", "Description", note);
            VBox content = new VBox(12, Ui.caption("Valeur nette : " + Formats.money(a.netBookValue()) + " · amorti "
                    + Formats.money(a.accumulatedDepreciation()) + " sur " + a.usefulLifeYears() + " an(s)"), table,
                    Ui.sectionTitle("Nouvelle intervention"), form.node());
            Kit.SheetVm vm = new Kit.SheetVm();
            form.bindErrors(vm.fieldErrorsProperty());
            content.getChildren().add(1, Ui.errorBanner(vm.errorProperty()));
            Button close = new Button("Fermer");
            close.setCancelButton(true);
            close.setOnAction(e -> overlay.close());
            Button add = Ui.primary("Ajouter", "plus");
            add.setVisible(canUpdate);
            add.setOnAction(e -> vm.run(() -> ctx.api().addAssetEvent(a.id(), new AssetEventRequest(kind.getValue(), date.getValue(),
                    Kit.number(cost), note.getText())), list -> {
                table.getItems().setAll(list);
                note.clear();
                cost.clear();
                onShow();
            }));
            overlay.sheet(a.name() + " · " + a.code(), content, 820, (Node) new HBox(8, Ui.spacer(), add, close));
        });
    }
}
