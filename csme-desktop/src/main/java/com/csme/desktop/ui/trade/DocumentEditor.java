package com.csme.desktop.ui.trade;

import com.csme.desktop.AppContext;
import com.csme.desktop.ui.common.Formats;
import com.csme.desktop.ui.common.Icons;
import com.csme.desktop.ui.common.Kit;
import com.csme.desktop.ui.common.Overlay;
import com.csme.desktop.ui.common.Ui;
import com.csme.desktop.ui.partners.CustomersPage;
import com.csme.desktop.ui.partners.SuppliersPage;
import com.csme.shared.dto.CashDtos.CashRegisterDto;
import com.csme.shared.dto.CatalogDtos.ProductDto;
import com.csme.shared.dto.PartnerDtos.PartnerRef;
import com.csme.shared.dto.StockDtos.WarehouseDto;
import com.csme.shared.dto.TradeDtos.DocumentDto;
import com.csme.shared.dto.TradeDtos.LineDto;
import com.csme.shared.dto.TradeDtos.LineInput;
import com.csme.shared.dto.TradeDtos.PaymentMethodDto;
import com.csme.shared.dto.TradeDtos.PaymentRequest;
import com.csme.shared.dto.TradeDtos.SalespersonDto;
import com.csme.shared.dto.TradeDtos.SaveDocumentRequest;
import com.csme.shared.security.Action;
import com.csme.shared.security.ErpModule;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * Saisie d'un document commercial : tiers, entrepôt, dates, lignes (recherche de produit par nom, référence
 * ou code-barres), remises et taxes, totaux recalculés en direct comme le fera le serveur.
 * En mode « vente comptoir », la feuille ajoute l'encaissement et le rendu de monnaie.
 */
public final class DocumentEditor {

    /** Données de référence chargées avant l'ouverture. */
    public record Refs(List<PartnerRef> partners, List<ProductDto> products, List<WarehouseDto> warehouses,
                       List<SalespersonDto> salespeople, List<PaymentMethodDto> methods, List<CashRegisterDto> registers) {
    }

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final AppContext ctx;
    private final Overlay overlay;
    private final TradeSide side;
    private final String kind;
    private final DocumentDto existing;
    private final boolean checkout;
    private final Refs refs;
    private final List<LineRow> rows = new ArrayList<>();
    private final VBox lines = new VBox(0);
    private final Label subtotal = new Label();
    private final Label discountTotal = new Label();
    private final Label taxTotal = new Label();
    private final Label total = new Label();
    private final Label change = new Label();
    private final TextField globalDiscount;
    private final TextField received = Kit.decimal(null, "Montant reçu");

    private DocumentEditor(AppContext ctx, Overlay overlay, TradeSide side, String kind, DocumentDto existing, boolean checkout,
                           Refs refs) {
        this.ctx = ctx;
        this.overlay = overlay;
        this.side = side;
        this.kind = kind;
        this.existing = existing;
        this.checkout = checkout;
        this.refs = refs;
        this.globalDiscount = Kit.decimal(existing == null ? null : existing.discountRate(), "0");
    }

    /** Charge les données de référence puis ouvre la feuille. */
    public static void open(AppContext ctx, Overlay overlay, TradeSide side, String kind, DocumentDto existing, boolean checkout,
                            Consumer<DocumentDto> done) {
        Kit.SheetVm loader = new Kit.SheetVm();
        loader.errorProperty().addListener((o, a, msg) -> {
            if (msg != null) {
                overlay.error(msg);
            }
        });
        loader.run(() -> {
            List<PartnerRef> partners = side.sale()
                    ? ctx.api().customers().stream().filter(c -> c.active()).map(c -> new PartnerRef(c.id(), c.code(), c.name())).toList()
                    : ctx.api().suppliers().stream().filter(s -> s.active()).map(s -> new PartnerRef(s.id(), s.code(), s.name())).toList();
            List<ProductDto> products = ctx.session().can(ErpModule.PRODUCTS, Action.VIEW)
                    ? ctx.api().products().stream().filter(ProductDto::active).toList() : List.of();
            List<WarehouseDto> warehouses = ctx.session().can(ErpModule.STOCK, Action.VIEW)
                    ? ctx.api().warehouses().stream().filter(WarehouseDto::active).toList() : List.of();
            List<SalespersonDto> people = side.sale() ? ctx.api().salespeople() : List.of();
            List<PaymentMethodDto> methods = checkout ? ctx.api().paymentMethods().stream().filter(PaymentMethodDto::active).toList() : List.of();
            List<CashRegisterDto> registers = checkout ? ctx.api().cashRegisters().stream().filter(r -> r.openSessionId() != null).toList()
                    : List.of();
            return new Refs(partners, products, warehouses, people, methods, registers);
        }, refs -> new DocumentEditor(ctx, overlay, side, kind, existing, checkout, refs).show(done));
    }

    private void show(Consumer<DocumentDto> done) {
        // ----- en-tête
        ComboBox<PartnerRef> partner = Kit.picker(refs.partners(), p -> p.name() + "  ·  " + p.code(),
                side.sale() ? "Choisir le client" : kind.equals("REQUEST") ? "Fournisseur (facultatif)" : "Choisir le fournisseur");
        if (existing != null) {
            Kit.select(partner, PartnerRef::id, existing.partnerId());
        }
        Button newPartner = Ui.iconButton("person-plus", side.sale() ? "Nouveau client" : "Nouveau fournisseur");
        newPartner.setOnAction(e -> quickPartner(partner));
        HBox.setHgrow(partner, Priority.ALWAYS);
        HBox partnerBox = new HBox(6, partner, newPartner);
        partnerBox.setAlignment(Pos.CENTER_LEFT);

        ComboBox<WarehouseDto> warehouse = Kit.picker(refs.warehouses(), WarehouseDto::name, "Entrepôt");
        if (existing != null && existing.warehouseId() != null) {
            Kit.select(warehouse, WarehouseDto::id, existing.warehouseId());
        } else if (refs.warehouses().size() == 1) {
            warehouse.getSelectionModel().selectFirst();
        }
        List<SalespersonDto> people = new ArrayList<>();
        people.add(null);
        people.addAll(refs.salespeople());
        ComboBox<SalespersonDto> salesperson = Kit.picker(people, SalespersonDto::fullName, "Aucun commercial");
        if (existing != null) {
            Kit.select(salesperson, SalespersonDto::id, existing.salespersonId());
        } else if (side.sale()) {
            Kit.select(salesperson, SalespersonDto::id, ctx.session().user().id());
        }
        DatePicker issue = new DatePicker(existing == null ? LocalDate.now() : existing.issueDate());
        DatePicker due = new DatePicker(existing == null ? (kind.equals("INVOICE") && !checkout ? LocalDate.now().plusDays(30) : null)
                : existing.dueDate());
        issue.setMaxWidth(Double.MAX_VALUE);
        due.setMaxWidth(Double.MAX_VALUE);
        var notes = Kit.area(existing == null ? null : existing.notes(), 2);

        Ui.Form head = new Ui.Form()
                .pair("partnerId", side.partnerLabel(), partnerBox, "warehouseId",
                        side.sale() ? "Entrepôt de sortie" : "Entrepôt de réception", warehouse)
                .pair("issueDate", "Date", issue, "dueDate", kind.equals("QUOTE") ? "Valable jusqu'au" : "Échéance", due);
        if (side.sale()) {
            head.pair("salespersonId", "Commercial", salesperson, "discountRate", "Remise globale (%)", globalDiscount);
        } else {
            head.field("discountRate", "Remise globale (%)", globalDiscount);
        }

        // ----- lignes
        TextField finder = Ui.searchField("Ajouter un produit : nom, référence ou code-barres puis Entrée", 420);
        HBox.setHgrow(finder, Priority.ALWAYS);
        finder.setMaxWidth(Double.MAX_VALUE);
        ContextMenu suggestions = new ContextMenu();
        finder.textProperty().addListener((o, a, text) -> suggest(finder, suggestions, text));
        finder.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) {
                ProductDto exact = refs.products().stream().filter(p -> finder.getText().strip().equalsIgnoreCase(p.barcode())
                        || finder.getText().strip().equalsIgnoreCase(p.sku())).findFirst().orElse(null);
                if (exact == null) {
                    List<ProductDto> m = matches(finder.getText());
                    exact = m.size() == 1 ? m.getFirst() : null;
                }
                if (exact != null) {
                    addProduct(exact);
                    finder.clear();
                    suggestions.hide();
                }
                e.consume();
            }
        });
        Button free = Ui.secondary("Ligne libre", "plus");
        free.setOnAction(e -> addRow(new LineRow(null, "", BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null)));
        HBox addBar = new HBox(8, finder, free);
        addBar.setAlignment(Pos.CENTER_LEFT);

        HBox columns = rowLayout(label("Désignation"), label("Qté"), label("Prix unitaire"), label("Remise %"), label("Taxe %"),
                label("Montant HT"), new Region());
        columns.getStyleClass().add("csme-line-head");
        lines.getStyleClass().add("csme-lines");
        Label emptyLines = Ui.caption("Aucune ligne : recherchez un produit ci-dessus ou ajoutez une ligne libre.");
        emptyLines.setStyle("-fx-padding: 14 6 14 6;");
        lines.getChildren().setAll(columns, emptyLines);
        if (existing != null) {
            for (LineDto l : existing.lines()) {
                addRow(new LineRow(l.productId(), l.description(), l.quantity(), l.unitPrice(), l.discountRate(), l.taxRate(),
                        l.unit()));
            }
        }
        globalDiscount.textProperty().addListener((o, a, b) -> recompute());

        // ----- totaux
        GridPane totals = new GridPane();
        totals.setHgap(24);
        totals.setVgap(4);
        totals.addRow(0, Ui.caption("Sous-total HT"), subtotal);
        totals.addRow(1, Ui.caption("Remise globale"), discountTotal);
        totals.addRow(2, Ui.caption("Taxes"), taxTotal);
        Label totalCaption = new Label("Total TTC");
        totalCaption.getStyleClass().add("csme-semibold");
        total.getStyleClass().add("csme-stat-value");
        totals.addRow(3, totalCaption, total);
        for (Node n : List.of(subtotal, discountTotal, taxTotal, total)) {
            GridPane.setHalignment(n, javafx.geometry.HPos.RIGHT);
        }
        HBox totalsRow = new HBox(Ui.spacer(), totals);

        Ui.Form form = new Ui.Form();
        form.full(head.node());
        form.field("lines", "Lignes", new VBox(8, addBar, lines));
        form.full(totalsRow);

        ComboBox<PaymentMethodDto> method = Kit.picker(refs.methods(), PaymentMethodDto::name, "Moyen de paiement");
        ComboBox<CashRegisterDto> register = Kit.picker(refs.registers(), CashRegisterDto::name, "Caisse ouverte");
        if (checkout) {
            refs.methods().stream().filter(m -> m.kind().equals("CASH")).findFirst().ifPresent(m -> method.getSelectionModel().select(m));
            if (refs.registers().size() == 1) {
                register.getSelectionModel().selectFirst();
            }
            received.textProperty().addListener((o, a, b) -> recompute());
            method.valueProperty().addListener((o, a, b) -> recompute());
            change.getStyleClass().add("csme-semibold");
            form.pair("methodId", "Paiement", method, "cashRegisterId", "Caisse", register)
                    .pair("amount", "Montant reçu (" + Formats.currencySymbol() + ")", received, "change", "Monnaie à rendre", change);
        }
        form.field("notes", "Notes (visibles sur le document)", notes);
        recompute();

        String title = checkout ? "Vente comptoir" : (existing == null ? "Nouveau · " : "Modifier · ") + side.singular(kind)
                + (existing != null && existing.number() != null ? " " + existing.number() : "");
        Kit.editor(overlay, title, form, checkout ? "Encaisser" : existing == null ? "Créer le brouillon" : "Enregistrer", 940, () -> {
            List<LineInput> inputs = new ArrayList<>();
            for (LineRow r : rows) {
                inputs.add(r.input());
            }
            PartnerRef p = partner.getValue();
            WarehouseDto w = warehouse.getValue();
            SalespersonDto sp = salesperson.getValue();
            SaveDocumentRequest request = new SaveDocumentRequest(kind, p == null ? null : p.id(), w == null ? null : w.id(),
                    sp == null ? null : sp.id(), issue.getValue(), due.getValue(), Kit.number(globalDiscount), notes.getText(), inputs);
            if (checkout) {
                BigDecimal amount = Kit.number(received);
                BigDecimal t = totalValue();
                PaymentMethodDto m = method.getValue();
                if (m == null) {
                    throw new IllegalArgumentException("Choisissez le moyen de paiement.");
                }
                BigDecimal pay = amount == null ? t : amount.min(t);
                if (amount != null && amount.compareTo(t) < 0 && p == null) {
                    throw new IllegalArgumentException("Paiement partiel : choisissez le client qui doit le reste.");
                }
                CashRegisterDto reg = register.getValue();
                return ctx.api().checkout(request, new PaymentRequest(pay, m.id(), null, null, reg == null ? null : reg.id(), null, null));
            }
            return existing == null ? ctx.api().createDocument(side.base(), request) : ctx.api().updateDocument(side.base(), existing.id(), request);
        }, done);
        Platform.runLater(finder::requestFocus);
    }

    // ------------------------------------------------------------------ recherche de produits

    private List<ProductDto> matches(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        return refs.products().stream().filter(p -> Kit.matches(text, p.name(), p.sku(), p.barcode(), p.brand())).limit(8).toList();
    }

    private void suggest(TextField finder, ContextMenu menu, String text) {
        List<ProductDto> found = matches(text);
        menu.getItems().clear();
        if (found.isEmpty()) {
            menu.hide();
            return;
        }
        for (ProductDto p : found) {
            Label name = new Label(p.name());
            name.getStyleClass().add("csme-cell-title");
            String stock = p.trackStock() ? " · stock " + Formats.qty(p.stock()) : "";
            Label meta = Ui.caption(p.sku() + stock);
            Label price = new Label(Formats.money(side.sale() ? p.salePrice() : p.purchasePrice()));
            HBox row = new HBox(10, new VBox(1, name, meta), Ui.spacer(), price);
            row.setAlignment(Pos.CENTER_LEFT);
            row.setPrefWidth(400);
            CustomMenuItem item = new CustomMenuItem(row, true);
            item.setOnAction(e -> {
                addProduct(p);
                finder.clear();
            });
            menu.getItems().add(item);
        }
        if (!menu.isShowing()) {
            menu.show(finder, Side.BOTTOM, 0, 4);
        }
    }

    private void addProduct(ProductDto p) {
        for (LineRow r : rows) {
            if (p.id().equals(r.productId)) {
                BigDecimal q = r.quantity();
                r.qty.setText(plain((q == null ? BigDecimal.ZERO : q).add(BigDecimal.ONE)));
                return;
            }
        }
        addRow(new LineRow(p.id(), p.name(), BigDecimal.ONE, side.sale() ? p.salePrice() : p.purchasePrice(), BigDecimal.ZERO,
                p.taxRate(), p.unit()));
    }

    private void addRow(LineRow row) {
        if (rows.isEmpty()) {
            lines.getChildren().remove(1);
        }
        rows.add(row);
        lines.getChildren().add(row.node);
        recompute();
    }

    private void removeRow(LineRow row) {
        rows.remove(row);
        lines.getChildren().remove(row.node);
        if (rows.isEmpty()) {
            Label empty = Ui.caption("Aucune ligne.");
            empty.setStyle("-fx-padding: 14 6 14 6;");
            lines.getChildren().add(empty);
        }
        recompute();
    }

    private void quickPartner(ComboBox<PartnerRef> partner) {
        // La feuille courante est remplacée ; le tiers créé est ensuite disponible dans un nouveau document.
        if (side.sale()) {
            CustomersPage.openEditor(ctx, overlay, null, c -> overlay.success("Client « " + c.name()
                    + " » créé : il est maintenant proposé dans les documents."));
        } else {
            SuppliersPage.openEditor(ctx, overlay, null, s -> overlay.success("Fournisseur « " + s.name()
                    + " » créé : il est maintenant proposé dans les documents."));
        }
    }

    // ------------------------------------------------------------------ calculs

    private BigDecimal totalValue() {
        BigDecimal g = safe(globalDiscount);
        BigDecimal net = BigDecimal.ZERO;
        BigDecimal tax = BigDecimal.ZERO;
        for (LineRow r : rows) {
            BigDecimal[] a = r.amounts(g);
            net = net.add(a[0]);
            tax = tax.add(a[1]);
        }
        return net.subtract(net.multiply(g).divide(HUNDRED, 2, RoundingMode.HALF_UP)).add(tax);
    }

    private void recompute() {
        BigDecimal g = safe(globalDiscount);
        BigDecimal net = BigDecimal.ZERO;
        BigDecimal tax = BigDecimal.ZERO;
        for (LineRow r : rows) {
            BigDecimal[] a = r.amounts(g);
            r.amount.setText(Formats.money(a[0]));
            net = net.add(a[0]);
            tax = tax.add(a[1]);
        }
        BigDecimal disc = net.multiply(g).divide(HUNDRED, 2, RoundingMode.HALF_UP);
        BigDecimal t = net.subtract(disc).add(tax);
        subtotal.setText(Formats.money(net));
        discountTotal.setText(disc.signum() == 0 ? "—" : "− " + Formats.money(disc));
        taxTotal.setText(Formats.money(tax));
        total.setText(Formats.money(t));
        if (checkout) {
            BigDecimal got = safeOrNull(received);
            if (got == null) {
                change.setText("—");
            } else if (got.compareTo(t) >= 0) {
                change.setText(Formats.money(got.subtract(t)));
            } else {
                change.setText("Reste dû : " + Formats.money(t.subtract(got)));
            }
        }
    }

    private static BigDecimal safe(TextField f) {
        BigDecimal v = safeOrNull(f);
        return v == null ? BigDecimal.ZERO : v;
    }

    private static BigDecimal safeOrNull(TextField f) {
        try {
            return Kit.number(f);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String plain(BigDecimal v) {
        return v == null ? "" : v.stripTrailingZeros().toPlainString().replace('.', ',');
    }

    private static Label label(String text) {
        return new Label(text);
    }

    /** Disposition commune de l'en-tête et des lignes, pour un alignement parfait des colonnes. */
    private static HBox rowLayout(Node description, Node qty, Node price, Node discount, Node tax, Node amount, Node action) {
        widths(description, 300, true);
        widths(qty, 70, false);
        widths(price, 120, false);
        widths(discount, 76, false);
        widths(tax, 76, false);
        widths(amount, 120, false);
        widths(action, 34, false);
        HBox row = new HBox(8, description, qty, price, discount, tax, amount, action);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("csme-line-row");
        return row;
    }

    private static void widths(Node n, double w, boolean grow) {
        if (n instanceof Region r) {
            r.setPrefWidth(w);
            r.setMinWidth(grow ? 120 : w);
            r.setMaxWidth(grow ? Double.MAX_VALUE : w);
            if (grow) {
                HBox.setHgrow(r, Priority.ALWAYS);
            }
        }
        if (n instanceof Label l && !grow) {
            l.setAlignment(Pos.CENTER_RIGHT);
        }
    }

    /** Ligne éditable. */
    private final class LineRow {
        final UUID productId;
        final TextField description;
        final TextField qty;
        final TextField price;
        final TextField discount;
        final TextField tax;
        final Label amount = new Label();
        final HBox node;

        LineRow(UUID productId, String description, BigDecimal qty, BigDecimal price, BigDecimal discount, BigDecimal tax, String unit) {
            this.productId = productId;
            this.description = new TextField(description);
            this.description.setPromptText(productId == null ? "Prestation, frais…" : "");
            this.qty = Kit.decimal(qty, "1");
            this.price = Kit.decimal(price, "0");
            this.discount = Kit.decimal(discount == null || discount.signum() == 0 ? null : discount, "0");
            this.tax = Kit.decimal(tax == null || tax.signum() == 0 ? null : tax, "0");
            if (unit != null) {
                this.qty.setTooltip(new javafx.scene.control.Tooltip(unit));
            }
            Button remove = Ui.iconButton("x", "Retirer la ligne");
            remove.setOnAction(e -> removeRow(this));
            Node descNode = this.description;
            if (productId != null) {
                HBox box = new HBox(6, Icons.of("tag", 13), this.description);
                HBox.setHgrow(this.description, Priority.ALWAYS);
                box.setAlignment(Pos.CENTER_LEFT);
                descNode = box;
            }
            node = rowLayout(descNode, this.qty, this.price, this.discount, this.tax, amount, remove);
            for (TextField f : List.of(this.qty, this.price, this.discount, this.tax)) {
                f.textProperty().addListener((o, a, b) -> recompute());
            }
        }

        BigDecimal quantity() {
            return safeOrNull(qty);
        }

        /** [montant HT après remise de ligne, taxe après remise globale] */
        BigDecimal[] amounts(BigDecimal global) {
            BigDecimal q = safe(qty);
            BigDecimal p = safe(price);
            BigDecimal d = safe(discount);
            BigDecimal t = safe(tax);
            BigDecimal net = q.multiply(p).multiply(BigDecimal.ONE.subtract(d.divide(HUNDRED, 6, RoundingMode.HALF_UP)))
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal taxAmount = net.multiply(BigDecimal.ONE.subtract(global.divide(HUNDRED, 6, RoundingMode.HALF_UP)))
                    .multiply(t).divide(HUNDRED, 2, RoundingMode.HALF_UP);
            return new BigDecimal[] {net, taxAmount};
        }

        LineInput input() {
            return new LineInput(productId, description.getText(), Kit.number(qty), Kit.number(price), Kit.number(discount),
                    Kit.number(tax));
        }
    }
}
