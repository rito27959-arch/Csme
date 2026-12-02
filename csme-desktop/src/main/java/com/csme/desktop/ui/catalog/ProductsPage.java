package com.csme.desktop.ui.catalog;

import com.csme.desktop.AppContext;
import com.csme.desktop.ui.common.Formats;
import com.csme.desktop.ui.common.Icons;
import com.csme.desktop.ui.common.Kit;
import com.csme.desktop.ui.common.Overlay;
import com.csme.desktop.ui.common.Page;
import com.csme.desktop.ui.common.Tables;
import com.csme.desktop.ui.common.Ui;
import com.csme.desktop.ui.common.ViewModel;
import com.csme.shared.dto.CatalogDtos.CategoryDto;
import com.csme.shared.dto.CatalogDtos.ProductDto;
import com.csme.shared.dto.CatalogDtos.SaveProductRequest;
import com.csme.shared.security.Action;
import com.csme.shared.security.ErpModule;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** Catalogue produits : références, prix, marge, seuil d'alerte, catégories. */
public final class ProductsPage extends ViewModel implements Page {

    private enum Filter { ACTIVE, LOW, OUT, SERVICES, ARCHIVED }

    private final AppContext ctx;
    private final Overlay overlay;
    private final ObservableList<ProductDto> items = FXCollections.observableArrayList();
    private final ObservableList<CategoryDto> categories = FXCollections.observableArrayList();
    private final FilteredList<ProductDto> filtered = new FilteredList<>(items);
    private final VBox root;
    private final TextField search = Ui.searchField("Nom, référence, code-barres, marque…", 300);
    private final ComboBox<CategoryDto> categoryFilter = Kit.picker(List.of(), CategoryDto::name, "Toutes les catégories");
    private final Kit.Segmented<Filter> filter = new Kit.Segmented<>(f -> switch (f) {
        case ACTIVE -> "Actifs";
        case LOW -> "Stock bas";
        case OUT -> "Rupture";
        case SERVICES -> "Services";
        case ARCHIVED -> "Archivés";
    }, Filter.values());
    private final Kit.Stat count = new Kit.Stat("Produits au catalogue", "box", "orange");
    private final Kit.Stat value = new Kit.Stat("Valeur du stock (coût)", "wallet", "green");
    private final Kit.Stat low = new Kit.Stat("Sous le seuil d'alerte", "activity", "yellow");
    private final Kit.Stat out = new Kit.Stat("En rupture", "shield", "red");
    private final boolean canCreate;
    private final boolean canUpdate;

    public ProductsPage(AppContext ctx, Overlay overlay) {
        this.ctx = ctx;
        this.overlay = overlay;
        this.canCreate = ctx.session().can(ErpModule.PRODUCTS, Action.CREATE);
        this.canUpdate = ctx.session().can(ErpModule.PRODUCTS, Action.UPDATE);

        TableView<ProductDto> table = Tables.table(Ui.emptyState("box", "Catalogue vide",
                "Créez vos produits avec leur référence, leur code-barres, leurs prix et leur seuil d'alerte : ils seront "
                        + "disponibles dans les ventes, les achats et les stocks.", canCreate ? createButton() : null));
        table.getColumns().addAll(List.of(
                Tables.titled("Produit", ProductDto::name, p -> p.sku() + (p.barcode() == null ? "" : " · " + p.barcode())),
                Tables.text("Catégorie", p -> Kit.dash(p.categoryName())),
                Tables.text("Marque", p -> Kit.dash(p.brand())),
                Tables.number("Prix d'achat", ProductDto::purchasePrice, Formats::money),
                Tables.number("Prix de vente", ProductDto::salePrice, Formats::money),
                Tables.number("Marge", ProductsPage::margin, m -> m == null ? "—" : Formats.percent(m)),
                Tables.node("Stock", this::stockCell)));
        if (canUpdate) {
            table.getColumns().add(Tables.menuColumn(this::rowActions));
            Tables.onDoubleClick(table, this::openEditor);
        }
        SortedList<ProductDto> sorted = new SortedList<>(filtered);
        sorted.comparatorProperty().bind(table.comparatorProperty());
        table.setItems(sorted);
        VBox.setVgrow(table, Priority.ALWAYS);

        categoryFilter.setPrefWidth(200);
        categoryFilter.setMaxWidth(200);
        search.textProperty().addListener((o, a, b) -> refilter());
        filter.valueProperty().addListener((o, a, b) -> refilter());
        categoryFilter.valueProperty().addListener((o, a, b) -> refilter());
        refilter();

        List<Node> actions = new ArrayList<>(List.of(Ui.spinner(busyProperty())));
        if (canUpdate) {
            Button cats = Ui.secondary("Catégories", "layers");
            cats.setOnAction(e -> openCategories());
            actions.add(cats);
        }
        if (canCreate) {
            actions.add(createButton());
        }
        root = new VBox(16, Ui.pageHeader("Produits", "Catalogue, prix et seuils d'alerte", actions.toArray(Node[]::new)),
                Ui.errorBanner(errorProperty()), Kit.stats(count, value, low, out),
                Kit.toolbar(filter.node(), categoryFilter, Ui.spacer(), search), table);
        root.getStyleClass().add("csme-page");
    }

    @Override
    public Node view() {
        return root;
    }

    @Override
    public void onShow() {
        execute(() -> new Object[] {ctx.api().products(), ctx.api().categories()}, data -> {
            @SuppressWarnings("unchecked")
            List<ProductDto> products = (List<ProductDto>) data[0];
            @SuppressWarnings("unchecked")
            List<CategoryDto> cats = (List<CategoryDto>) data[1];
            items.setAll(products);
            setCategories(cats);
            refreshStats();
        });
    }

    @Override
    public Optional<PrimaryAction> primaryAction() {
        return canCreate ? Optional.of(new PrimaryAction("Nouveau produit", "plus", () -> openEditor(null))) : Optional.empty();
    }

    @Override
    public void focusSearch() {
        search.requestFocus();
    }

    private void setCategories(List<CategoryDto> cats) {
        CategoryDto selected = categoryFilter.getValue();
        categories.setAll(cats);
        List<CategoryDto> withAll = new ArrayList<>();
        withAll.add(null);
        withAll.addAll(cats);
        categoryFilter.getItems().setAll(withAll);
        if (selected != null) {
            Kit.select(categoryFilter, CategoryDto::id, selected.id());
        }
    }

    private void refilter() {
        Filter f = filter.value();
        CategoryDto cat = categoryFilter.getValue();
        filtered.setPredicate(p -> Kit.matches(search.getText(), p.name(), p.sku(), p.barcode(), p.brand(), p.categoryName())
                && (cat == null || cat.id().equals(p.categoryId()))
                && switch (f == null ? Filter.ACTIVE : f) {
                    case ACTIVE -> p.active();
                    case LOW -> p.active() && p.trackStock() && p.stock().signum() > 0 && p.lowStock();
                    case OUT -> p.active() && p.trackStock() && p.stock().signum() <= 0;
                    case SERVICES -> p.active() && !p.trackStock();
                    case ARCHIVED -> !p.active();
                });
    }

    private void refreshStats() {
        List<ProductDto> active = items.stream().filter(ProductDto::active).toList();
        BigDecimal stockValue = active.stream().filter(ProductDto::trackStock)
                .map(p -> p.stock().max(BigDecimal.ZERO).multiply(p.purchasePrice())).reduce(BigDecimal.ZERO, BigDecimal::add);
        long lowCount = active.stream().filter(p -> p.trackStock() && p.stock().signum() > 0 && p.lowStock()).count();
        long outCount = active.stream().filter(p -> p.trackStock() && p.stock().signum() <= 0).count();
        count.set(Formats.number(active.size())).note(categories.size() + " catégorie(s)", null);
        value.set(Formats.money(stockValue));
        low.set(Formats.number(lowCount)).note(lowCount == 0 ? "Aucune alerte" : "À réapprovisionner", lowCount == 0 ? "success" : "warning");
        out.set(Formats.number(outCount)).note(outCount == 0 ? "Tout est disponible" : "Ventes impossibles", outCount == 0 ? "success" : "danger");
    }

    static BigDecimal margin(ProductDto p) {
        if (p.salePrice().signum() <= 0) {
            return null;
        }
        return p.salePrice().subtract(p.purchasePrice()).multiply(BigDecimal.valueOf(100))
                .divide(p.salePrice(), 1, RoundingMode.HALF_UP);
    }

    /** Quantité et petite jauge colorée (vert, orange sous le seuil, rouge en rupture). */
    private Node stockCell(ProductDto p) {
        if (!p.trackStock()) {
            return Ui.badge("Service", "accent");
        }
        Label qty = new Label(Formats.qty(p.stock()) + " " + p.unit());
        qty.getStyleClass().add("csme-cell-title");
        double ref = Math.max(p.minStock().doubleValue() * 3, 1);
        double ratio = Math.max(0, Math.min(1, p.stock().doubleValue() / ref));
        Region track = new Region();
        track.getStyleClass().add("csme-meter");
        track.setPrefWidth(90);
        track.setMaxWidth(90);
        Region fill = new Region();
        String tone = p.stock().signum() <= 0 ? "empty" : p.lowStock() ? "low" : "ok";
        fill.getStyleClass().addAll("csme-meter-fill", "csme-meter-" + tone);
        fill.setPrefWidth(Math.max(p.stock().signum() <= 0 ? 90 : 6, 90 * ratio));
        fill.setMaxWidth(Region.USE_PREF_SIZE);
        StackPane meter = new StackPane(track, fill);
        meter.setAlignment(Pos.CENTER_LEFT);
        meter.setMaxWidth(90);
        VBox box = new VBox(4, qty, meter);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    private Button createButton() {
        Button b = Ui.primary("Nouveau produit", "plus");
        b.setOnAction(e -> openEditor(null));
        return b;
    }

    private Node rowActions(ProductDto p) {
        return Ui.rowMenu(
                Ui.menuItem("Modifier…", "edit", () -> openEditor(p)),
                Ui.menuItem("Dupliquer…", "layers", () -> openEditor(p, true)),
                new SeparatorMenuItem(),
                Ui.menuItem(p.active() ? "Archiver" : "Réactiver", p.active() ? "power" : "check",
                        () -> execute(() -> ctx.api().setProductActive(p.id(), !p.active()), updated -> {
                            items.replaceAll(x -> x.id().equals(updated.id()) ? updated : x);
                            refreshStats();
                            overlay.success(updated.active() ? "Produit réactivé." : "Produit archivé : il n'est plus proposé à la vente.");
                        }, err -> overlay.error(err.getMessage()))));
    }

    private void openEditor(ProductDto existing) {
        openEditor(existing, false);
    }

    private void openEditor(ProductDto source, boolean duplicate) {
        boolean isNew = source == null || duplicate;
        ProductDto existing = duplicate ? null : source;
        TextField name = Kit.text(source == null ? null : source.name() + (duplicate ? " (copie)" : ""), "Désignation");
        TextField sku = Kit.text(existing == null ? null : existing.sku(), "Automatique (ART-0001…)");
        TextField barcode = Kit.text(existing == null ? null : existing.barcode(), "EAN-13, scanner…");
        ComboBox<CategoryDto> category = Kit.picker(withNone(), CategoryDto::name, "Sans catégorie");
        if (source != null) {
            Kit.select(category, CategoryDto::id, source.categoryId());
        }
        TextField brand = Kit.text(source == null ? null : source.brand());
        TextField unit = Kit.text(source == null ? "unité" : source.unit(), "unité, kg, carton…");
        TextField purchase = Kit.decimal(source == null ? null : source.purchasePrice(), "0");
        TextField sale = Kit.decimal(source == null ? null : source.salePrice(), "0");
        TextField tax = Kit.decimal(source == null ? null : source.taxRate(), "0");
        TextField min = Kit.decimal(source == null ? null : source.minStock(), "0");
        CheckBox tracked = new CheckBox("Géré en stock");
        tracked.setSelected(source == null || source.trackStock());
        var description = Kit.area(source == null ? null : source.description(), 2);
        Label marginHint = Ui.caption("");
        marginHint.managedProperty().bind(marginHint.textProperty().isNotEmpty());
        marginHint.visibleProperty().bind(marginHint.textProperty().isNotEmpty());
        Runnable updateMargin = () -> {
            try {
                BigDecimal pa = Kit.number(purchase);
                BigDecimal pv = Kit.number(sale);
                if (pa != null && pv != null && pv.signum() > 0) {
                    BigDecimal m = pv.subtract(pa);
                    marginHint.setText("Marge unitaire : " + Formats.money(m) + " · " + Formats.percent(
                            m.multiply(BigDecimal.valueOf(100)).divide(pv, 1, RoundingMode.HALF_UP)) + " du prix de vente");
                } else {
                    marginHint.setText("");
                }
            } catch (IllegalArgumentException e) {
                marginHint.setText("");
            }
        };
        purchase.textProperty().addListener((o, a, b) -> updateMargin.run());
        sale.textProperty().addListener((o, a, b) -> updateMargin.run());
        updateMargin.run();
        String cur = " (" + Formats.currencySymbol() + ")";
        Ui.Form form = new Ui.Form()
                .field("name", "Désignation", name)
                .pair("sku", "Référence", sku, "barcode", "Code-barres", barcode)
                .pair("categoryId", "Catégorie", category, "brand", "Marque", brand)
                .pair("purchasePrice", "Prix d'achat" + cur, purchase, "salePrice", "Prix de vente HT" + cur, sale)
                .full(marginHint)
                .pair("taxRate", "Taxe (TVA %)", tax, "unit", "Unité", unit)
                .pair("minStock", "Seuil d'alerte", min, "trackStock", " ", tracked)
                .field("description", "Description", description);
        Kit.editor(overlay, isNew ? "Nouveau produit" : "Modifier le produit", form, isNew ? "Créer le produit" : "Enregistrer",
                640, () -> {
                    CategoryDto cat = category.getValue();
                    SaveProductRequest r = new SaveProductRequest(sku.getText(), barcode.getText(), name.getText(),
                            description.getText(), cat == null ? null : cat.id(), brand.getText(), unit.getText(),
                            Kit.number(purchase), Kit.number(sale), Kit.number(tax), Kit.number(min), tracked.isSelected());
                    return isNew ? ctx.api().createProduct(r) : ctx.api().updateProduct(existing.id(), r);
                }, saved -> {
                    if (isNew) {
                        items.add(saved);
                    } else {
                        items.replaceAll(x -> x.id().equals(saved.id()) ? saved : x);
                    }
                    refreshStats();
                    overlay.success("Produit « " + saved.name() + " » enregistré (" + saved.sku() + ").");
                });
    }

    private List<CategoryDto> withNone() {
        List<CategoryDto> list = new ArrayList<>();
        list.add(null);
        list.addAll(categories);
        return list;
    }

    // ------------------------------------------------------------------ catégories

    private void openCategories() {
        ListView<CategoryDto> list = new ListView<>(categories);
        list.setPrefHeight(260);
        list.setCellFactory(l -> new javafx.scene.control.ListCell<>() {
            @Override
            protected void updateItem(CategoryDto c, boolean empty) {
                super.updateItem(c, empty);
                if (empty || c == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                Label name = new Label(c.name());
                name.getStyleClass().add("csme-cell-title");
                Label n = Ui.caption(c.productCount() + " produit(s)");
                Button rename = Ui.iconButton("edit", "Renommer");
                rename.setOnAction(e -> renameCategory(c));
                Button delete = Ui.iconButton("trash", "Supprimer");
                delete.setDisable(c.productCount() > 0);
                delete.setOnAction(e -> execute(() -> {
                    ctx.api().deleteCategory(c.id());
                    return c.id();
                }, id -> {
                    categories.removeIf(x -> x.id().equals(id));
                    setCategories(new ArrayList<>(categories));
                }, err -> overlay.error(err.getMessage())));
                HBox row = new HBox(10, Icons.of("layers", 14), new VBox(1, name, n), Ui.spacer(), rename, delete);
                row.setAlignment(Pos.CENTER_LEFT);
                setText(null);
                setGraphic(row);
            }
        });
        TextField newName = Kit.text(null, "Nouvelle catégorie (ex. Boissons)");
        HBox.setHgrow(newName, Priority.ALWAYS);
        Button add = Ui.primary("Ajouter", "plus");
        Kit.SheetVm vm = new Kit.SheetVm();
        Runnable create = () -> vm.run(() -> ctx.api().createCategory(newName.getText()), c -> {
            List<CategoryDto> all = new ArrayList<>(categories);
            all.add(c);
            all.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
            setCategories(all);
            newName.clear();
            newName.requestFocus();
        });
        add.setOnAction(e -> create.run());
        newName.setOnAction(e -> create.run());
        add.disableProperty().bind(vm.busyProperty());
        Button done = new Button("Terminé");
        done.setDefaultButton(false);
        done.setCancelButton(true);
        done.setOnAction(e -> {
            overlay.close();
            refreshStats();
        });
        VBox content = new VBox(12, Ui.caption("Les catégories organisent le catalogue et les rapports de ventes."),
                new HBox(8, newName, add), Ui.errorBanner(vm.errorProperty()), list);
        overlay.sheet("Catégories de produits", content, done);
    }

    private void renameCategory(CategoryDto c) {
        TextField name = Kit.text(c.name());
        Ui.Form form = new Ui.Form().field("name", "Nom", name);
        Kit.editor(overlay, "Renommer la catégorie", form, "Renommer", 440, () -> ctx.api().renameCategory(c.id(), name.getText()),
                renamed -> {
                    categories.replaceAll(x -> x.id().equals(renamed.id()) ? renamed : x);
                    setCategories(new ArrayList<>(categories));
                    onShow();
                    overlay.success("Catégorie renommée.");
                });
    }

    @SuppressWarnings("unused")
    private static UUID id(CategoryDto c) {
        return c == null ? null : c.id();
    }
}
