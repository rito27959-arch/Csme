package com.csme.desktop.ui.stock;

import com.csme.desktop.AppContext;
import com.csme.desktop.ui.common.Formats;
import com.csme.desktop.ui.common.Icons;
import com.csme.desktop.ui.common.Kit;
import com.csme.desktop.ui.common.Overlay;
import com.csme.desktop.ui.common.Page;
import com.csme.desktop.ui.common.Pager;
import com.csme.desktop.ui.common.Tables;
import com.csme.desktop.ui.common.Ui;
import com.csme.desktop.ui.common.ViewModel;
import com.csme.shared.api.PageResponse;
import com.csme.shared.dto.AgencyDtos.AgencyDto;
import com.csme.shared.dto.CatalogDtos.ProductDto;
import com.csme.shared.dto.StockDtos.InventoryLine;
import com.csme.shared.dto.StockDtos.InventoryRequest;
import com.csme.shared.dto.StockDtos.MovementDto;
import com.csme.shared.dto.StockDtos.SaveWarehouseRequest;
import com.csme.shared.dto.StockDtos.StockLevelDto;
import com.csme.shared.dto.StockDtos.StockOperationRequest;
import com.csme.shared.dto.StockDtos.StockOverview;
import com.csme.shared.dto.StockDtos.TransferRequest;
import com.csme.shared.dto.StockDtos.WarehouseDto;
import com.csme.shared.security.Action;
import com.csme.shared.security.ErpModule;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * Stocks : niveaux par entrepôt, historique des mouvements, entrepôts, et opérations
 * (entrée, sortie, abîmé, périmé, transfert, inventaire).
 */
public final class StockPage extends ViewModel implements Page {

    private enum View { LEVELS, MOVEMENTS, WAREHOUSES }

    static final Map<String, String> KINDS = new LinkedHashMap<>();

    static {
        KINDS.put("ENTRY", "Entrée");
        KINDS.put("EXIT", "Sortie");
        KINDS.put("TRANSFER_IN", "Transfert reçu");
        KINDS.put("TRANSFER_OUT", "Transfert envoyé");
        KINDS.put("ADJUSTMENT", "Ajustement d'inventaire");
        KINDS.put("DAMAGED", "Abîmé");
        KINDS.put("EXPIRED", "Périmé");
        KINDS.put("SALE", "Vente");
        KINDS.put("SALE_RETURN", "Retour client");
        KINDS.put("PURCHASE", "Réception fournisseur");
        KINDS.put("PURCHASE_RETURN", "Retour fournisseur");
    }

    private final AppContext ctx;
    private final Overlay overlay;
    private final VBox root;
    private final StackPane content = new StackPane();
    private final Kit.Segmented<View> view = new Kit.Segmented<>(v -> switch (v) {
        case LEVELS -> "Niveaux de stock";
        case MOVEMENTS -> "Mouvements";
        case WAREHOUSES -> "Entrepôts";
    }, View.values());
    private final Kit.Stat value = new Kit.Stat("Valeur du stock", "wallet", "green");
    private final Kit.Stat tracked = new Kit.Stat("Produits suivis", "box", "mint");
    private final Kit.Stat alerts = new Kit.Stat("Alertes de stock", "activity", "orange");
    private final Kit.Stat today = new Kit.Stat("Mouvements aujourd'hui", "refresh", "blue");

    private final ObservableList<StockLevelDto> levels = FXCollections.observableArrayList();
    private final FilteredList<StockLevelDto> filteredLevels = new FilteredList<>(levels);
    private final ObservableList<MovementDto> movements = FXCollections.observableArrayList();
    private final ObservableList<WarehouseDto> warehouses = FXCollections.observableArrayList();
    private final List<ProductDto> products = new ArrayList<>();
    private final ComboBox<WarehouseDto> warehouseFilter = Kit.picker(List.of(), WarehouseDto::name, "Tous les entrepôts");
    private final ComboBox<String> kindFilter;
    private final TextField search = Ui.searchField("Produit ou référence…", 260);
    private final Pager pager;
    private final Node levelsView;
    private final Node movementsView;
    private final Node warehousesView;
    private final boolean canMove;
    private final boolean canCount;
    private final boolean canManage;
    private int page;

    public StockPage(AppContext ctx, Overlay overlay) {
        this.ctx = ctx;
        this.overlay = overlay;
        this.canMove = ctx.session().can(ErpModule.STOCK, Action.CREATE);
        this.canCount = ctx.session().can(ErpModule.STOCK, Action.VALIDATE);
        this.canManage = ctx.session().can(ErpModule.STOCK, Action.UPDATE);

        List<String> kinds = new ArrayList<>();
        kinds.add(null);
        kinds.addAll(KINDS.keySet());
        kindFilter = Kit.picker(kinds, KINDS::get, "Tous les types");
        kindFilter.setPrefWidth(200);
        kindFilter.setMaxWidth(200);
        warehouseFilter.setPrefWidth(200);
        warehouseFilter.setMaxWidth(200);
        pager = new Pager(p -> {
            page = p;
            loadMovements();
        });

        levelsView = buildLevels();
        movementsView = buildMovements();
        warehousesView = buildWarehouses();
        content.getChildren().setAll(levelsView);
        VBox.setVgrow(content, Priority.ALWAYS);

        view.valueProperty().addListener((o, a, v) -> switchView(v));
        warehouseFilter.valueProperty().addListener((o, a, b) -> {
            refilterLevels();
            page = 0;
            loadMovements();
        });
        kindFilter.valueProperty().addListener((o, a, b) -> {
            page = 0;
            loadMovements();
        });
        search.textProperty().addListener((o, a, b) -> refilterLevels());

        List<Node> actions = new ArrayList<>(List.of(Ui.spinner(busyProperty())));
        if (canMove || canCount) {
            actions.add(operationsMenu());
        }
        root = new VBox(16, Ui.pageHeader("Stocks", "Entrepôts, mouvements, transferts et inventaires", actions.toArray(Node[]::new)),
                Ui.errorBanner(errorProperty()), Kit.stats(value, tracked, alerts, today),
                Kit.toolbar(view.node(), Ui.spacer(), warehouseFilter, kindFilter, search), content);
        root.getStyleClass().add("csme-page");
        switchView(View.LEVELS);
    }

    @Override
    public Node view() {
        return root;
    }

    @Override
    public void onShow() {
        execute(() -> new Object[] {ctx.api().stockOverview(), ctx.api().warehouses(), ctx.api().stockLevels(null),
                ctx.session().can(ErpModule.PRODUCTS, Action.VIEW) ? ctx.api().products() : List.of()}, data -> {
            showOverview((StockOverview) data[0]);
            @SuppressWarnings("unchecked")
            List<WarehouseDto> ws = (List<WarehouseDto>) data[1];
            setWarehouses(ws);
            @SuppressWarnings("unchecked")
            List<StockLevelDto> ls = (List<StockLevelDto>) data[2];
            levels.setAll(ls);
            @SuppressWarnings("unchecked")
            List<ProductDto> ps = (List<ProductDto>) data[3];
            products.clear();
            products.addAll(ps.stream().filter(p -> p.active() && p.trackStock()).toList());
            refilterLevels();
            loadMovements();
        });
    }

    @Override
    public Optional<PrimaryAction> primaryAction() {
        return canMove ? Optional.of(new PrimaryAction("Entrée de stock", "plus", () -> openOperation("ENTRY"))) : Optional.empty();
    }

    @Override
    public void focusSearch() {
        search.requestFocus();
    }

    private void switchView(View v) {
        Node target = switch (v == null ? View.LEVELS : v) {
            case LEVELS -> levelsView;
            case MOVEMENTS -> movementsView;
            case WAREHOUSES -> warehousesView;
        };
        content.getChildren().setAll(target);
        kindFilter.setVisible(v == View.MOVEMENTS);
        kindFilter.setManaged(v == View.MOVEMENTS);
        search.setVisible(v == View.LEVELS);
        search.setManaged(v == View.LEVELS);
        warehouseFilter.setVisible(v != View.WAREHOUSES);
        warehouseFilter.setManaged(v != View.WAREHOUSES);
    }

    private void showOverview(StockOverview o) {
        value.set(Formats.money(o.totalValue())).note("Valorisé au prix d'achat", null);
        tracked.set(Formats.number(o.trackedProducts()));
        long a = o.lowStock() + o.outOfStock();
        alerts.set(Formats.number(a)).note(a == 0 ? "Aucune alerte" : o.lowStock() + " sous le seuil · " + o.outOfStock() + " en rupture",
                a == 0 ? "success" : o.outOfStock() > 0 ? "danger" : "warning");
        today.set(Formats.number(o.movementsToday()));
    }

    private void setWarehouses(List<WarehouseDto> ws) {
        WarehouseDto selected = warehouseFilter.getValue();
        warehouses.setAll(ws);
        List<WarehouseDto> withAll = new ArrayList<>();
        withAll.add(null);
        withAll.addAll(ws);
        warehouseFilter.getItems().setAll(withAll);
        if (selected != null) {
            Kit.select(warehouseFilter, WarehouseDto::id, selected.id());
        }
    }

    // ------------------------------------------------------------------ vues

    private Node buildLevels() {
        TableView<StockLevelDto> table = Tables.table(Ui.emptyState("box", "Aucun stock",
                "Créez un entrepôt puis enregistrez une entrée de stock, ou réceptionnez une commande fournisseur.",
                canMove ? actionButton("Entrée de stock", "plus", () -> openOperation("ENTRY")) : null));
        table.getColumns().addAll(List.of(
                Tables.titled("Produit", StockLevelDto::productName, StockLevelDto::sku),
                Tables.text("Entrepôt", StockLevelDto::warehouseName),
                Tables.number("Quantité", StockLevelDto::quantity, Formats::qty),
                Tables.text("Unité", StockLevelDto::unit),
                Tables.number("Coût unitaire", StockLevelDto::unitCost, Formats::money),
                Tables.number("Valeur", StockLevelDto::value, Formats::money),
                Tables.node("État", l -> l.quantity().signum() < 0 ? Ui.badge("Négatif", "danger")
                        : l.quantity().signum() == 0 ? Ui.badge("Épuisé", "danger") : Ui.badge("Disponible", "success"))));
        if (canMove) {
            table.getColumns().add(Tables.menuColumn(l -> Ui.rowMenu(
                    Ui.menuItem("Entrée…", "plus", () -> openOperation("ENTRY", l.productId(), l.warehouseId())),
                    Ui.menuItem("Sortie…", "logout", () -> openOperation("EXIT", l.productId(), l.warehouseId())),
                    Ui.menuItem("Transférer…", "truck", () -> openTransfer(l.productId(), l.warehouseId())),
                    new SeparatorMenuItem(),
                    Ui.menuItem("Déclarer abîmé…", "trash", () -> openOperation("DAMAGED", l.productId(), l.warehouseId())),
                    Ui.menuItem("Déclarer périmé…", "clock", () -> openOperation("EXPIRED", l.productId(), l.warehouseId())),
                    new SeparatorMenuItem(),
                    Ui.menuItem("Historique", "activity", () -> showHistory(l.productId())))));
        }
        SortedList<StockLevelDto> sorted = new SortedList<>(filteredLevels);
        sorted.comparatorProperty().bind(table.comparatorProperty());
        table.setItems(sorted);
        return table;
    }

    private Node buildMovements() {
        TableView<MovementDto> table = Tables.table(Ui.emptyState("activity", "Aucun mouvement",
                "Chaque entrée, sortie, transfert, vente ou réception apparaîtra ici, avec son auteur et son document d'origine.", null));
        table.getColumns().addAll(List.of(
                Tables.text("Date", m -> Formats.dateTime(m.occurredAt())),
                Tables.node("Type", m -> Ui.badge(KINDS.getOrDefault(m.kind(), m.kind()), m.quantity().signum() > 0 ? "success"
                        : m.kind().equals("DAMAGED") || m.kind().equals("EXPIRED") ? "danger" : "neutral")),
                Tables.titled("Produit", MovementDto::productName, MovementDto::sku),
                Tables.text("Entrepôt", MovementDto::warehouseName),
                Tables.number("Quantité", MovementDto::quantity, q -> (q.signum() > 0 ? "+" : "") + Formats.qty(q)),
                Tables.number("Solde", MovementDto::balance, Formats::qty),
                Tables.text("Document", m -> Kit.dash(m.reference())),
                Tables.text("Motif", m -> Kit.dash(m.reason())),
                Tables.text("Par", m -> Kit.dash(m.userEmail()))));
        table.setItems(movements);
        VBox.setVgrow(table, Priority.ALWAYS);
        VBox box = new VBox(10, table, pager);
        return box;
    }

    private Node buildWarehouses() {
        TableView<WarehouseDto> table = Tables.table(Ui.emptyState("factory", "Aucun entrepôt",
                "Un entrepôt (magasin, dépôt, boutique) est rattaché à une agence. Créez-en au moins un pour stocker vos produits.",
                canManage ? actionButton("Nouvel entrepôt", "plus", () -> openWarehouse(null)) : null));
        table.getColumns().addAll(List.of(
                Tables.node("", w -> Ui.tile("factory", w.active() ? "mint" : "gray", 28)),
                Tables.titled("Entrepôt", WarehouseDto::name, WarehouseDto::code),
                Tables.text("Agence", WarehouseDto::agencyName),
                Tables.number("Produits en stock", w -> BigDecimal.valueOf(w.products()), Formats::qty),
                Tables.number("Valeur", WarehouseDto::value, Formats::money),
                Tables.node("Statut", w -> w.active() ? Ui.badge("Ouvert", "success") : Ui.badge("Fermé", "neutral"))));
        table.getColumns().getFirst().setMaxWidth(52);
        table.getColumns().getFirst().setMinWidth(52);
        if (canManage) {
            table.getColumns().add(Tables.menuColumn(w -> Ui.rowMenu(
                    Ui.menuItem("Modifier…", "edit", () -> openWarehouse(w)),
                    Ui.menuItem(w.active() ? "Fermer l'entrepôt" : "Rouvrir l'entrepôt", w.active() ? "power" : "check",
                            () -> execute(() -> ctx.api().setWarehouseActive(w.id(), !w.active()), updated -> {
                                onShow();
                                overlay.success(updated.active() ? "Entrepôt rouvert." : "Entrepôt fermé.");
                            }, err -> overlay.error(err.getMessage()))))));
            Tables.onDoubleClick(table, this::openWarehouse);
        }
        table.setItems(warehouses);
        VBox.setVgrow(table, Priority.ALWAYS);
        VBox box = new VBox(10, table);
        if (canManage) {
            HBox bar = new HBox(actionButton("Nouvel entrepôt", "plus", () -> openWarehouse(null)));
            bar.setAlignment(Pos.CENTER_RIGHT);
            box.getChildren().addFirst(bar);
        }
        return box;
    }

    private void refilterLevels() {
        WarehouseDto w = warehouseFilter.getValue();
        filteredLevels.setPredicate(l -> (w == null || w.id().equals(l.warehouseId()))
                && Kit.matches(search.getText(), l.productName(), l.sku()));
    }

    private void loadMovements() {
        WarehouseDto w = warehouseFilter.getValue();
        String kind = kindFilter.getValue();
        Kit.SheetVm vm = new Kit.SheetVm();
        vm.run(() -> ctx.api().stockMovements(null, w == null ? null : w.id(), kind, page, 50), (PageResponse<MovementDto> r) -> {
            movements.setAll(r.items());
            pager.update(r);
        });
    }

    private void showHistory(UUID productId) {
        view.select(View.MOVEMENTS);
        Kit.SheetVm vm = new Kit.SheetVm();
        vm.run(() -> ctx.api().stockMovements(productId, null, null, 0, 200), r -> {
            movements.setAll(r.items());
            pager.update(r);
        });
    }

    private Button actionButton(String text, String icon, Runnable action) {
        Button b = Ui.primary(text, icon);
        b.setOnAction(e -> action.run());
        return b;
    }

    private MenuButton operationsMenu() {
        MenuButton menu = new MenuButton("Opération", Icons.of("plus", 15));
        menu.getStyleClass().add(atlantafx.base.theme.Styles.ACCENT);
        if (canMove) {
            menu.getItems().addAll(
                    Ui.menuItem("Entrée de stock…", "plus", () -> openOperation("ENTRY")),
                    Ui.menuItem("Sortie de stock…", "logout", () -> openOperation("EXIT")),
                    Ui.menuItem("Transfert entre entrepôts…", "truck", () -> openTransfer(null, null)),
                    new SeparatorMenuItem(),
                    Ui.menuItem("Déclarer des produits abîmés…", "trash", () -> openOperation("DAMAGED")),
                    Ui.menuItem("Déclarer des produits périmés…", "clock", () -> openOperation("EXPIRED")));
        }
        if (canCount) {
            if (!menu.getItems().isEmpty()) {
                menu.getItems().add(new SeparatorMenuItem());
            }
            menu.getItems().add(Ui.menuItem("Inventaire…", "tasks", this::openInventory));
        }
        return menu;
    }

    // ------------------------------------------------------------------ opérations

    private boolean ready() {
        if (activeWarehouses().isEmpty()) {
            overlay.error("Créez d'abord un entrepôt (onglet « Entrepôts »).");
            view.select(View.WAREHOUSES);
            return false;
        }
        if (products.isEmpty()) {
            overlay.error("Aucun produit géré en stock : créez d'abord vos produits.");
            return false;
        }
        return true;
    }

    private List<WarehouseDto> activeWarehouses() {
        return warehouses.stream().filter(WarehouseDto::active).toList();
    }

    private void openOperation(String kind) {
        openOperation(kind, null, warehouseFilter.getValue() == null ? null : warehouseFilter.getValue().id());
    }

    private void openOperation(String kind, UUID productId, UUID warehouseId) {
        if (!ready()) {
            return;
        }
        ComboBox<ProductDto> product = productPicker(productId);
        ComboBox<WarehouseDto> warehouse = Kit.picker(activeWarehouses(), WarehouseDto::name, "Choisir l'entrepôt");
        if (warehouseId != null) {
            Kit.select(warehouse, WarehouseDto::id, warehouseId);
        } else if (activeWarehouses().size() == 1) {
            warehouse.getSelectionModel().selectFirst();
        }
        TextField qty = Kit.decimal(null, "0");
        TextField cost = Kit.decimal(null, "Prix d'achat du produit");
        TextField reference = Kit.text(null, "Bon de livraison, n° de pièce… (facultatif)");
        TextField reason = Kit.text(null, kind.equals("ENTRY") || kind.equals("EXIT") ? "Facultatif" : "Obligatoire");
        Label available = Ui.caption("");
        Runnable refreshAvailable = () -> {
            ProductDto p = product.getValue();
            WarehouseDto w = warehouse.getValue();
            if (p == null || w == null) {
                available.setText("");
                return;
            }
            BigDecimal q = levels.stream().filter(l -> l.productId().equals(p.id()) && l.warehouseId().equals(w.id()))
                    .map(StockLevelDto::quantity).findFirst().orElse(BigDecimal.ZERO);
            available.setText("Disponible dans cet entrepôt : " + Formats.qty(q) + " " + p.unit());
        };
        product.valueProperty().addListener((o, a, b) -> refreshAvailable.run());
        warehouse.valueProperty().addListener((o, a, b) -> refreshAvailable.run());
        refreshAvailable.run();
        Ui.Form form = new Ui.Form()
                .field("productId", "Produit", product)
                .pair("warehouseId", "Entrepôt", warehouse, "quantity", "Quantité", qty)
                .full(available);
        if (kind.equals("ENTRY")) {
            form.pair("unitCost", "Coût unitaire (" + Formats.currencySymbol() + ")", cost, "reference", "Document", reference);
        } else {
            form.field("reference", "Document", reference);
        }
        form.field("reason", "Motif", reason);
        String title = switch (kind) {
            case "ENTRY" -> "Entrée de stock";
            case "EXIT" -> "Sortie de stock";
            case "DAMAGED" -> "Produits abîmés";
            default -> "Produits périmés";
        };
        Kit.editor(overlay, title, form, "Enregistrer", 600, () -> {
            ProductDto p = product.getValue();
            WarehouseDto w = warehouse.getValue();
            return ctx.api().stockOperation(new StockOperationRequest(kind, p == null ? null : p.id(), w == null ? null : w.id(),
                    Kit.number(qty), Kit.number(cost), reference.getText(), reason.getText()));
        }, m -> {
            overlay.success(title + " enregistrée : " + m.productName() + ", nouveau solde " + Formats.qty(m.balance()) + ".");
            onShow();
        });
    }

    private void openTransfer(UUID productId, UUID fromId) {
        if (!ready()) {
            return;
        }
        if (activeWarehouses().size() < 2) {
            overlay.error("Un transfert nécessite au moins deux entrepôts ouverts.");
            return;
        }
        ComboBox<ProductDto> product = productPicker(productId);
        ComboBox<WarehouseDto> from = Kit.picker(activeWarehouses(), WarehouseDto::name, "Départ");
        ComboBox<WarehouseDto> to = Kit.picker(activeWarehouses(), WarehouseDto::name, "Arrivée");
        Kit.select(from, WarehouseDto::id, fromId);
        TextField qty = Kit.decimal(null, "0");
        TextField reason = Kit.text(null, "Réassort boutique… (facultatif)");
        Ui.Form form = new Ui.Form()
                .field("productId", "Produit", product)
                .pair("fromWarehouseId", "Depuis", from, "toWarehouseId", "Vers", to)
                .field("quantity", "Quantité", qty)
                .full(Ui.caption("Le transfert est atomique : la sortie et l'entrée sont enregistrées ensemble, ou pas du tout."))
                .field("reason", "Motif", reason);
        Kit.editor(overlay, "Transfert entre entrepôts", form, "Transférer", 600, () -> {
            ProductDto p = product.getValue();
            return ctx.api().stockTransfer(new TransferRequest(p == null ? null : p.id(),
                    from.getValue() == null ? null : from.getValue().id(), to.getValue() == null ? null : to.getValue().id(),
                    Kit.number(qty), reason.getText()));
        }, ms -> {
            overlay.success("Transfert " + ms.getFirst().reference() + " effectué.");
            onShow();
        });
    }

    private void openInventory() {
        if (!ready()) {
            return;
        }
        ComboBox<WarehouseDto> warehouse = Kit.picker(activeWarehouses(), WarehouseDto::name, "Entrepôt à inventorier");
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(6);
        Map<UUID, TextField> counts = new LinkedHashMap<>();
        Runnable fill = () -> {
            grid.getChildren().clear();
            counts.clear();
            WarehouseDto w = warehouse.getValue();
            if (w == null) {
                return;
            }
            Label h1 = new Label("Produit");
            Label h2 = new Label("Théorique");
            Label h3 = new Label("Compté");
            for (Label h : List.of(h1, h2, h3)) {
                h.getStyleClass().add("csme-field-label");
            }
            grid.addRow(0, h1, h2, h3);
            int row = 1;
            for (ProductDto p : products) {
                BigDecimal theoretical = levels.stream().filter(l -> l.productId().equals(p.id()) && l.warehouseId().equals(w.id()))
                        .map(StockLevelDto::quantity).findFirst().orElse(BigDecimal.ZERO);
                Label name = new Label(p.name());
                name.setMaxWidth(260);
                Label th = new Label(Formats.qty(theoretical) + " " + p.unit());
                th.getStyleClass().add("csme-subtitle");
                TextField counted = Kit.decimal(null, Formats.qty(theoretical));
                counted.setPrefWidth(110);
                counts.put(p.id(), counted);
                grid.addRow(row++, name, th, counted);
            }
        };
        warehouse.valueProperty().addListener((o, a, b) -> fill.run());
        if (warehouseFilter.getValue() != null) {
            Kit.select(warehouse, WarehouseDto::id, warehouseFilter.getValue().id());
        } else if (activeWarehouses().size() == 1) {
            warehouse.getSelectionModel().selectFirst();
        }
        fill.run();
        ScrollPane scroll = new ScrollPane(grid);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(280);
        scroll.getStyleClass().add("csme-sheet-scroll");
        TextField reason = Kit.text("Inventaire", null);
        Ui.Form form = new Ui.Form()
                .field("warehouseId", "Entrepôt", warehouse)
                .full(Ui.caption("Saisissez les quantités réellement comptées. Les cases laissées vides ne sont pas modifiées ; "
                        + "chaque écart devient un ajustement tracé."))
                .field("lines", "Comptage", scroll)
                .field("reason", "Motif", reason);
        Kit.editor(overlay, "Inventaire", form, "Valider l'inventaire", 640, () -> {
            List<InventoryLine> lines = new ArrayList<>();
            for (Map.Entry<UUID, TextField> e : counts.entrySet()) {
                BigDecimal q = Kit.number(e.getValue());
                if (q != null) {
                    lines.add(new InventoryLine(e.getKey(), q));
                }
            }
            WarehouseDto w = warehouse.getValue();
            return ctx.api().stockInventory(new InventoryRequest(w == null ? null : w.id(), lines, reason.getText()));
        }, r -> {
            overlay.success("Inventaire " + r.reference() + " validé : " + r.adjustedLines() + " écart(s), "
                    + Formats.money(r.valueDifference()) + ".");
            onShow();
        });
    }

    private ComboBox<ProductDto> productPicker(UUID selected) {
        ComboBox<ProductDto> product = Kit.picker(products, p -> p.name() + "  ·  " + p.sku(), "Choisir le produit");
        product.setEditable(false);
        Kit.select(product, ProductDto::id, selected);
        return product;
    }

    private void openWarehouse(WarehouseDto existing) {
        execute(() -> ctx.api().agencies(), agencies -> {
            List<AgencyDto> active = agencies.stream().filter(AgencyDto::active).toList();
            if (active.isEmpty()) {
                overlay.error("Créez d'abord une agence : chaque entrepôt y est rattaché.");
                return;
            }
            TextField code = Kit.text(existing == null ? null : existing.code(), "MAG, DEP-01…");
            TextField name = Kit.text(existing == null ? null : existing.name(), "Magasin central");
            ComboBox<AgencyDto> agency = Kit.picker(active, AgencyDto::name, "Agence");
            if (existing != null) {
                Kit.select(agency, AgencyDto::id, existing.agencyId());
            } else if (active.size() == 1) {
                agency.getSelectionModel().selectFirst();
            }
            Ui.Form form = new Ui.Form().pair("code", "Code", code, "name", "Nom", name).field("agencyId", "Agence", agency);
            Kit.editor(overlay, existing == null ? "Nouvel entrepôt" : "Modifier l'entrepôt", form,
                    existing == null ? "Créer l'entrepôt" : "Enregistrer", 540, () -> {
                        SaveWarehouseRequest r = new SaveWarehouseRequest(code.getText(), name.getText(),
                                agency.getValue() == null ? null : agency.getValue().id());
                        return existing == null ? ctx.api().createWarehouse(r) : ctx.api().updateWarehouse(existing.id(), r);
                    }, w -> {
                        overlay.success("Entrepôt « " + w.name() + " » enregistré.");
                        onShow();
                    });
        }, err -> overlay.error(err.getMessage()));
    }
}
