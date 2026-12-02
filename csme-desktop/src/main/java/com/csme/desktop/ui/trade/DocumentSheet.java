package com.csme.desktop.ui.trade;

import com.csme.desktop.AppContext;
import com.csme.desktop.ui.common.Formats;
import com.csme.desktop.ui.common.Kit;
import com.csme.desktop.ui.common.Overlay;
import com.csme.desktop.ui.common.Ui;
import com.csme.shared.dto.CashDtos.BankAccountDto;
import com.csme.shared.dto.CashDtos.CashRegisterDto;
import com.csme.shared.dto.StockDtos.WarehouseDto;
import com.csme.shared.dto.TradeDtos.DocumentDto;
import com.csme.shared.dto.TradeDtos.LineDto;
import com.csme.shared.dto.TradeDtos.LinkedDocument;
import com.csme.shared.dto.TradeDtos.PaymentDto;
import com.csme.shared.dto.TradeDtos.PaymentMethodDto;
import com.csme.shared.dto.TradeDtos.PaymentRequest;
import com.csme.shared.dto.TradeDtos.ReceiveRequest;
import com.csme.shared.dto.TradeDtos.ReturnLine;
import com.csme.shared.dto.TradeDtos.ReturnRequest;
import com.csme.shared.security.Action;
import com.csme.shared.security.ErpModule;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.print.PageLayout;
import javafx.print.PrinterJob;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.transform.Scale;

/**
 * Fiche d'un document : aperçu « papier » imprimable, paiements, documents liés et actions possibles selon
 * le statut et les droits (valider, transformer, encaisser, réceptionner, retour, annuler, imprimer).
 */
public final class DocumentSheet {

    private final AppContext ctx;
    private final Overlay overlay;
    private final TradeSide side;
    private final Consumer<DocumentDto> changed;

    public DocumentSheet(AppContext ctx, Overlay overlay, TradeSide side, Consumer<DocumentDto> changed) {
        this.ctx = ctx;
        this.overlay = overlay;
        this.side = side;
        this.changed = changed;
    }

    public void open(UUID id) {
        Kit.SheetVm vm = new Kit.SheetVm();
        vm.errorProperty().addListener((o, a, msg) -> {
            if (msg != null) {
                overlay.error(msg);
            }
        });
        vm.run(() -> ctx.api().document(side.base(), id), this::show);
    }

    private void show(DocumentDto d) {
        Kit.SheetVm vm = new Kit.SheetVm();
        VBox paper = paper(d);
        List<Node> actions = new ArrayList<>();
        Button close = new Button("Fermer");
        close.setCancelButton(true);
        close.setOnAction(e -> overlay.close());

        boolean draft = "DRAFT".equals(d.status());
        boolean can = ctx.session().can(side.module(), Action.UPDATE);
        if (draft && can) {
            Button edit = Ui.secondary("Modifier", "edit");
            edit.setOnAction(e -> DocumentEditor.open(ctx, overlay, side, d.kind(), d, false, this::reopen));
            actions.add(edit);
        }
        if (draft && ctx.session().can(side.module(), Action.VALIDATE)) {
            Button validate = Ui.primary(side.validateLabel(d.kind()), "check");
            validate.setOnAction(e -> {
                if (d.kind().equals("INVOICE")) {
                    overlay.confirm(side.validateLabel(d.kind()) + " ?", "La facture reçoit son numéro définitif, le stock et la "
                                    + "comptabilité sont mis à jour. Elle ne pourra plus être modifiée.", "Valider", false,
                            () -> act(vm, () -> ctx.api().validateDocument(side.base(), d.id()), "Facture validée."));
                } else {
                    act(vm, () -> ctx.api().validateDocument(side.base(), d.id()), side.singular(d.kind()) + " validé(e).");
                }
            });
            actions.add(validate);
        }
        List<String> targets = side.conversions().getOrDefault(d.kind(), List.of());
        boolean convertible = switch (d.status()) {
            case "DRAFT" -> side.sale();
            case "VALIDATED" -> true;
            case "PARTIAL", "RECEIVED" -> !side.sale() && d.kind().equals("ORDER");
            default -> false;
        };
        if (convertible && !targets.isEmpty() && ctx.session().can(side.module(), Action.CREATE)) {
            for (String target : targets) {
                Button convert = Ui.secondary((target.equals("INVOICE") ? "Facturer" : "Transformer en " + side.singular(target).toLowerCase()),
                        "arrow-right");
                convert.setOnAction(e -> act(vm, () -> ctx.api().convertDocument(side.base(), d.id(), target),
                        side.singular(target) + " créé(e) en brouillon."));
                actions.add(convert);
            }
        }
        if (!side.sale() && d.kind().equals("ORDER") && (d.status().equals("VALIDATED") || d.status().equals("PARTIAL"))
                && ctx.session().can(ErpModule.STOCK, Action.CREATE)) {
            Button receive = Ui.primary("Réceptionner", "truck");
            receive.setOnAction(e -> openReceive(d));
            actions.add(receive);
        }
        boolean open = d.kind().equals("INVOICE") && (d.status().equals("VALIDATED") || d.status().equals("PARTIAL"));
        boolean canPay = side.sale() ? ctx.session().can(ErpModule.CASH, Action.CREATE) : ctx.session().can(ErpModule.FINANCE, Action.CREATE);
        if (open && canPay) {
            Button pay = Ui.primary(side.sale() ? "Encaisser" : "Régler", "wallet");
            pay.setOnAction(e -> openPayment(d));
            actions.add(pay);
        }
        MenuButton more = new MenuButton("Plus");
        if (ctx.session().can(side.module(), Action.PRINT)) {
            more.getItems().add(Ui.menuItem("Imprimer…", "print", () -> print(d)));
        }
        if (d.kind().equals("INVOICE") && List.of("VALIDATED", "PARTIAL", "PAID").contains(d.status())
                && ctx.session().can(side.module(), Action.CANCEL)) {
            more.getItems().add(Ui.menuItem(side.sale() ? "Retour client (avoir)…" : "Retour fournisseur…", "undo", () -> openReturn(d)));
        }
        boolean cancellable = !List.of("CANCELLED", "CONVERTED", "PAID", "RECEIVED").contains(d.status())
                && !List.of("CREDIT_NOTE", "RECEIPT", "RETURN").contains(d.kind())
                && !(d.kind().equals("INVOICE") && (d.paid().signum() != 0 || d.credited().signum() != 0));
        if (cancellable && ctx.session().can(side.module(), Action.CANCEL)) {
            more.getItems().add(Ui.menuItem("Annuler le document…", "x", () -> openCancel(d)));
        }
        List<Node> buttons = new ArrayList<>();
        if (!more.getItems().isEmpty()) {
            buttons.add(more);
        }
        buttons.add(Ui.spacer());
        buttons.addAll(actions);
        buttons.add(close);
        HBox bar = new HBox(8, buttons.toArray(Node[]::new));
        bar.setAlignment(Pos.CENTER_LEFT);

        VBox content = new VBox(14, Ui.errorBanner(vm.errorProperty()), paper);
        overlay.sheet(side.singular(d.kind()) + (d.number() == null ? " (brouillon)" : " " + d.number()), content, 940, (Node) bar);
    }

    private void reopen(DocumentDto d) {
        changed.accept(d);
        show(d);
    }

    private void act(Kit.SheetVm vm, java.util.concurrent.Callable<DocumentDto> work, String message) {
        vm.run(work, d -> {
            overlay.success(message);
            reopen(d);
        });
    }

    // ------------------------------------------------------------------ aperçu papier

    private VBox paper(DocumentDto d) {
        Label company = new Label(ctx.session().user().companyName());
        company.getStyleClass().add("csme-section-title");
        Label title = new Label(side.singular(d.kind()).toUpperCase());
        title.getStyleClass().add("csme-paper-title");
        Label number = new Label(d.number() == null ? "Brouillon" : d.number());
        number.getStyleClass().add("csme-doc-number");
        Label status = Ui.badge(side.status(d.kind(), d.status()), TradeSide.tone(d.status()));
        VBox right = new VBox(4, title, new HBox(8, number, status));
        right.setAlignment(Pos.TOP_RIGHT);
        ((HBox) right.getChildren().get(1)).setAlignment(Pos.CENTER_RIGHT);
        HBox top = new HBox(company, Ui.spacer(), right);

        VBox partner = new VBox(2, Ui.caption(side.partnerLabel()), strong(d.partnerName() == null ? "—" : d.partnerName()));
        if (d.partnerAddress() != null) {
            partner.getChildren().add(Ui.caption(d.partnerAddress()));
        }
        if (d.partnerPhone() != null) {
            partner.getChildren().add(Ui.caption(d.partnerPhone()));
        }
        GridPane meta = new GridPane();
        meta.setHgap(14);
        meta.setVgap(3);
        int r = 0;
        meta.addRow(r++, Ui.caption("Date"), new Label(Formats.date(d.issueDate())));
        if (d.dueDate() != null) {
            meta.addRow(r++, Ui.caption(d.kind().equals("QUOTE") ? "Validité" : "Échéance"), new Label(Formats.date(d.dueDate())));
        }
        if (d.warehouseName() != null) {
            meta.addRow(r++, Ui.caption("Entrepôt"), new Label(d.warehouseName()));
        }
        if (d.salesperson() != null) {
            meta.addRow(r++, Ui.caption("Commercial"), new Label(d.salesperson()));
        }
        HBox parties = new HBox(partner, Ui.spacer(), meta);

        GridPane table = new GridPane();
        table.getStyleClass().add("csme-paper-table");
        table.setHgap(0);
        table.setVgap(0);
        String[] heads = {"Désignation", "Qté", "Prix unitaire", "Remise", "Taxe", "Montant HT"};
        double[] widths = {300, 110, 120, 70, 80, 130};
        for (int i = 0; i < heads.length; i++) {
            ColumnConstraints c = new ColumnConstraints(widths[i]);
            c.setHgrow(i == 0 ? Priority.ALWAYS : Priority.NEVER);
            c.setHalignment(i == 0 ? HPos.LEFT : HPos.RIGHT);
            table.getColumnConstraints().add(c);
            Label h = new Label(heads[i]);
            h.getStyleClass().add("csme-paper-head");
            h.setMaxWidth(Double.MAX_VALUE);
            h.setAlignment(i == 0 ? Pos.CENTER_LEFT : Pos.CENTER_RIGHT);
            table.add(h, i, 0);
        }
        int row = 1;
        for (LineDto l : d.lines()) {
            VBox desc = new VBox(1, new Label(l.description()));
            if (l.sku() != null) {
                desc.getChildren().add(Ui.caption(l.sku()));
            }
            Node[] cells = {desc, new Label(Formats.qty(l.quantity()) + (l.unit() == null ? "" : " " + l.unit())),
                    new Label(Formats.money(l.unitPrice())), new Label(l.discountRate().signum() == 0 ? "—" : Formats.percent(l.discountRate())),
                    new Label(l.taxRate().signum() == 0 ? "—" : Formats.percent(l.taxRate())), new Label(Formats.money(l.netAmount()))};
            for (int i = 0; i < cells.length; i++) {
                if (cells[i] instanceof javafx.scene.layout.Region reg) {
                    reg.getStyleClass().add("csme-paper-cell");
                    reg.setMaxWidth(Double.MAX_VALUE);
                    reg.setMaxHeight(Double.MAX_VALUE);
                }
                if (cells[i] instanceof VBox box) {
                    box.setAlignment(Pos.CENTER_LEFT);
                }
                if (cells[i] instanceof Label lab) {
                    lab.setAlignment(i == 0 ? Pos.CENTER_LEFT : Pos.CENTER_RIGHT);
                }
                table.add(cells[i], i, row);
            }
            row++;
        }

        GridPane totals = new GridPane();
        totals.setHgap(30);
        totals.setVgap(4);
        int t = 0;
        totals.addRow(t++, Ui.caption("Sous-total HT"), right(Formats.money(d.subtotal())));
        if (d.discountTotal().signum() != 0) {
            totals.addRow(t++, Ui.caption("Remise " + Formats.percent(d.discountRate())), right("− " + Formats.money(d.discountTotal())));
        }
        totals.addRow(t++, Ui.caption("Taxes"), right(Formats.money(d.taxTotal())));
        Label grand = right(Formats.money(d.total()));
        grand.getStyleClass().add("csme-paper-total");
        totals.addRow(t++, strong("Total TTC"), grand);
        if (d.kind().equals("INVOICE") && !"DRAFT".equals(d.status())) {
            if (d.credited().signum() != 0) {
                totals.addRow(t++, Ui.caption("Avoirs"), right("− " + Formats.money(d.credited())));
            }
            totals.addRow(t++, Ui.caption(side.sale() ? "Encaissé" : "Réglé"), right(Formats.money(d.paid())));
            Label due = right(Formats.money(d.due()));
            due.getStyleClass().add(d.due().signum() > 0 ? "csme-tone-danger" : "csme-tone-success");
            totals.addRow(t, strong("Reste à payer"), due);
        }
        HBox totalsRow = new HBox(Ui.spacer(), totals);

        VBox paper = new VBox(16, top, parties, table, totalsRow);
        if (d.notes() != null) {
            paper.getChildren().add(new VBox(3, Ui.caption("Notes"), wrap(d.notes())));
        }
        if (d.cancelReason() != null) {
            Label reason = wrap("Annulé : " + d.cancelReason());
            reason.getStyleClass().add("csme-tone-danger");
            paper.getChildren().add(reason);
        }
        if (!d.payments().isEmpty()) {
            VBox pays = new VBox(4, Ui.caption(side.sale() ? "Encaissements" : "Règlements"));
            for (PaymentDto p : d.payments()) {
                HBox line = new HBox(10, new Label(Formats.date(p.paidOn())), new Label(p.method()),
                        Ui.caption(p.reference() == null ? "" : p.reference()), Ui.spacer(),
                        right((p.amount().signum() < 0 ? "Remboursé " : "") + Formats.money(p.amount().abs())));
                line.setAlignment(Pos.CENTER_LEFT);
                pays.getChildren().add(line);
            }
            paper.getChildren().add(pays);
        }
        if (!d.linked().isEmpty()) {
            HBox chips = new HBox(8, Ui.caption("Documents liés :"));
            chips.setAlignment(Pos.CENTER_LEFT);
            for (LinkedDocument l : d.linked()) {
                Button chip = new Button(side.singular(l.kind()) + " " + (l.number() == null ? "(brouillon)" : l.number()));
                chip.getStyleClass().addAll("csme-chip");
                chip.setOnAction(e -> open(l.id()));
                chips.getChildren().add(chip);
            }
            paper.getChildren().add(chips);
        }
        paper.getStyleClass().add("csme-paper");
        paper.setPadding(new Insets(26, 30, 26, 30));
        return paper;
    }

    private static Label strong(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("csme-semibold");
        return l;
    }

    private static Label right(String text) {
        Label l = new Label(text);
        l.setMaxWidth(Double.MAX_VALUE);
        l.setAlignment(Pos.CENTER_RIGHT);
        GridPane.setHalignment(l, HPos.RIGHT);
        return l;
    }

    private static Label wrap(String text) {
        Label l = new Label(text);
        l.setWrapText(true);
        return l;
    }

    private void print(DocumentDto d) {
        PrinterJob job = PrinterJob.createPrinterJob();
        if (job == null) {
            overlay.error("Aucune imprimante n'est configurée sur cet ordinateur.");
            return;
        }
        if (!job.showPrintDialog(overlay.window())) {
            return;
        }
        VBox paper = paper(d);
        paper.getStyleClass().add("csme-print");
        paper.setStyle("-fx-background-color: white;");
        new javafx.scene.Scene(paper);
        paper.getStylesheets().add(getClass().getResource("/com/csme/desktop/csme.css").toExternalForm());
        paper.applyCss();
        paper.layout();
        PageLayout layout = job.getJobSettings().getPageLayout();
        double scale = Math.min(1, layout.getPrintableWidth() / Math.max(1, paper.prefWidth(-1)));
        paper.getTransforms().add(new Scale(scale, scale));
        boolean ok = job.printPage(paper);
        if (ok) {
            job.endJob();
            overlay.success("Document envoyé à l'imprimante.");
        } else {
            overlay.error("L'impression a échoué.");
        }
    }

    // ------------------------------------------------------------------ paiement

    private void openPayment(DocumentDto d) {
        Kit.SheetVm loader = new Kit.SheetVm();
        loader.run(() -> new Object[] {ctx.api().paymentMethods(), safeRegisters(), safeBanks()}, data -> {
            @SuppressWarnings("unchecked")
            List<PaymentMethodDto> methods = ((List<PaymentMethodDto>) data[0]).stream().filter(PaymentMethodDto::active).toList();
            @SuppressWarnings("unchecked")
            List<CashRegisterDto> registers = ((List<CashRegisterDto>) data[1]).stream().filter(x -> x.openSessionId() != null).toList();
            @SuppressWarnings("unchecked")
            List<BankAccountDto> banks = (List<BankAccountDto>) data[2];
            TextField amount = Kit.decimal(d.due(), "0");
            ComboBox<PaymentMethodDto> method = Kit.picker(methods, PaymentMethodDto::name, "Moyen de paiement");
            methods.stream().filter(m -> m.kind().equals("CASH")).findFirst().ifPresent(m -> method.getSelectionModel().select(m));
            ComboBox<CashRegisterDto> register = Kit.picker(registers, CashRegisterDto::name,
                    registers.isEmpty() ? "Aucune caisse ouverte" : "Caisse");
            if (registers.size() == 1) {
                register.getSelectionModel().selectFirst();
            }
            ComboBox<BankAccountDto> bank = Kit.picker(banks, BankAccountDto::name, "Compte bancaire (facultatif)");
            TextField reference = Kit.text(null, "N° de transaction, de chèque…");
            DatePicker date = Kit.date(LocalDate.now());
            date.setMaxWidth(Double.MAX_VALUE);
            Ui.Form form = new Ui.Form()
                    .full(Ui.caption("Reste à payer : " + Formats.money(d.due())))
                    .pair("amount", "Montant (" + Formats.currencySymbol() + ")", amount, "methodId", "Moyen de paiement", method)
                    .pair("cashRegisterId", "Caisse (espèces)", register, "bankAccountId", "Compte bancaire", bank)
                    .pair("reference", "Référence", reference, "paidOn", "Date", date);
            Runnable sync = () -> {
                boolean cash = method.getValue() != null && method.getValue().kind().equals("CASH");
                register.setDisable(!cash);
                bank.setDisable(cash);
            };
            method.valueProperty().addListener((o, a, b) -> sync.run());
            sync.run();
            Kit.editor(overlay, (side.sale() ? "Encaisser " : "Régler ") + d.number(), form, side.sale() ? "Encaisser" : "Régler", 620,
                    () -> {
                        PaymentMethodDto m = method.getValue();
                        boolean cash = m != null && m.kind().equals("CASH");
                        return ctx.api().payDocument(side.base(), d.id(), new PaymentRequest(Kit.number(amount), m == null ? null : m.id(),
                                reference.getText(), date.getValue(), cash && register.getValue() != null ? register.getValue().id() : null,
                                !cash && bank.getValue() != null ? bank.getValue().id() : null, null));
                    }, paid -> {
                        overlay.success(side.sale() ? "Encaissement enregistré." : "Règlement enregistré.");
                        reopen(paid);
                    });
        });
    }

    private List<CashRegisterDto> safeRegisters() {
        try {
            return ctx.session().can(ErpModule.CASH, Action.VIEW) ? ctx.api().cashRegisters() : List.of();
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    private List<BankAccountDto> safeBanks() {
        try {
            return ctx.session().can(ErpModule.FINANCE, Action.VIEW) ? ctx.api().bankAccounts() : List.of();
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    // ------------------------------------------------------------------ retour, réception, annulation

    private void openReturn(DocumentDto d) {
        Kit.SheetVm loader = new Kit.SheetVm();
        loader.run(() -> new Object[] {ctx.api().paymentMethods(), safeRegisters(), safeBanks(),
                ctx.session().can(ErpModule.STOCK, Action.VIEW) ? ctx.api().warehouses() : List.of()}, data -> {
            @SuppressWarnings("unchecked")
            List<PaymentMethodDto> methods = ((List<PaymentMethodDto>) data[0]).stream().filter(PaymentMethodDto::active).toList();
            @SuppressWarnings("unchecked")
            List<CashRegisterDto> registers = ((List<CashRegisterDto>) data[1]).stream().filter(x -> x.openSessionId() != null).toList();
            @SuppressWarnings("unchecked")
            List<BankAccountDto> banks = (List<BankAccountDto>) data[2];
            @SuppressWarnings("unchecked")
            List<WarehouseDto> warehouses = ((List<WarehouseDto>) data[3]).stream().filter(WarehouseDto::active).toList();
            Map<UUID, TextField> qty = new LinkedHashMap<>();
            GridPane grid = linesGrid(d.lines(), qty, "Quantité retournée", l -> l.quantity());
            CheckBox restock = new CheckBox(side.sale() ? "Remettre en stock (marchandise en bon état)" : "Sortir du stock");
            restock.setSelected(true);
            restock.setDisable(!side.sale());
            ComboBox<WarehouseDto> warehouse = Kit.picker(warehouses, WarehouseDto::name, "Entrepôt");
            Kit.select(warehouse, WarehouseDto::id, d.warehouseId());
            TextField reason = Kit.text(null, "Produit défectueux, erreur de commande…");
            CheckBox refund = new CheckBox(side.sale() ? "Rembourser le trop-perçu au client" : "Le fournisseur rembourse le trop-payé");
            ComboBox<PaymentMethodDto> method = Kit.picker(methods, PaymentMethodDto::name, "Moyen de remboursement");
            methods.stream().filter(m -> m.kind().equals("CASH")).findFirst().ifPresent(m -> method.getSelectionModel().select(m));
            ComboBox<CashRegisterDto> register = Kit.picker(registers, CashRegisterDto::name, "Caisse");
            if (registers.size() == 1) {
                register.getSelectionModel().selectFirst();
            }
            ComboBox<BankAccountDto> bank = Kit.picker(banks, BankAccountDto::name, "Compte bancaire");
            Ui.Form form = new Ui.Form()
                    .field("lines", "Articles retournés", grid)
                    .field("reason", "Motif", reason)
                    .pair("restock", " ", restock, "warehouseId", "Entrepôt", warehouse)
                    .field("refund", " ", refund)
                    .pair("refundMethodId", "Moyen", method, "cashRegisterId", "Caisse", register)
                    .field("bankAccountId", "Compte bancaire", bank);
            Kit.editor(overlay, (side.sale() ? "Retour client sur " : "Retour fournisseur sur ") + d.number(), form, "Enregistrer le retour",
                    720, () -> {
                        List<ReturnLine> lines = new ArrayList<>();
                        qty.forEach((id, f) -> {
                            BigDecimal q = Kit.number(f);
                            if (q != null && q.signum() > 0) {
                                lines.add(new ReturnLine(id, q));
                            }
                        });
                        PaymentMethodDto m = method.getValue();
                        boolean cash = m != null && m.kind().equals("CASH");
                        return ctx.api().returnDocument(side.base(), d.id(), new ReturnRequest(lines, reason.getText(), restock.isSelected(),
                                warehouse.getValue() == null ? null : warehouse.getValue().id(), refund.isSelected(),
                                m == null ? null : m.id(), cash && register.getValue() != null ? register.getValue().id() : null,
                                !cash && bank.getValue() != null ? bank.getValue().id() : null));
                    }, note -> {
                        overlay.success((side.sale() ? "Avoir " : "Retour ") + note.number() + " enregistré.");
                        changed.accept(note);
                        open(d.id());
                    });
        });
    }

    private void openReceive(DocumentDto d) {
        Kit.SheetVm loader = new Kit.SheetVm();
        loader.run(() -> ctx.api().warehouses(), all -> {
            List<WarehouseDto> warehouses = all.stream().filter(WarehouseDto::active).toList();
            Map<UUID, TextField> qty = new LinkedHashMap<>();
            GridPane grid = linesGrid(d.lines(), qty, "Quantité reçue", l -> l.quantity().subtract(l.processedQuantity()));
            ComboBox<WarehouseDto> warehouse = Kit.picker(warehouses, WarehouseDto::name, "Entrepôt de réception");
            Kit.select(warehouse, WarehouseDto::id, d.warehouseId());
            if (warehouse.getValue() == null && warehouses.size() == 1) {
                warehouse.getSelectionModel().selectFirst();
            }
            TextField reference = Kit.text(null, "N° du bon de livraison du fournisseur");
            Ui.Form form = new Ui.Form()
                    .pair("warehouseId", "Entrepôt", warehouse, "reference", "Bon de livraison", reference)
                    .full(Ui.caption("Les quantités proposées sont celles qui restent à recevoir. Le coût moyen des produits est mis à jour."))
                    .field("lines", "Marchandise reçue", grid);
            Kit.editor(overlay, "Réception de " + d.number(), form, "Valider la réception", 720, () -> {
                List<ReturnLine> lines = new ArrayList<>();
                qty.forEach((id, f) -> {
                    BigDecimal q = Kit.number(f);
                    if (q != null && q.signum() > 0) {
                        lines.add(new ReturnLine(id, q));
                    }
                });
                return ctx.api().receiveOrder(d.id(), new ReceiveRequest(warehouse.getValue() == null ? null : warehouse.getValue().id(),
                        lines, reference.getText()));
            }, receipt -> {
                overlay.success("Réception " + receipt.number() + " enregistrée : stock mis à jour.");
                changed.accept(receipt);
                open(d.id());
            });
        });
    }

    private GridPane linesGrid(List<LineDto> lines, Map<UUID, TextField> qty, String header,
                               java.util.function.Function<LineDto, BigDecimal> suggested) {
        GridPane grid = new GridPane();
        grid.setHgap(14);
        grid.setVgap(6);
        Label h1 = new Label("Article");
        Label h2 = new Label("Facturé / commandé");
        Label h3 = new Label(header);
        for (Label h : List.of(h1, h2, h3)) {
            h.getStyleClass().add("csme-field-label");
        }
        grid.addRow(0, h1, h2, h3);
        int r = 1;
        for (LineDto l : lines) {
            BigDecimal s = suggested.apply(l);
            if (s.signum() <= 0 && header.startsWith("Quantité reçue")) {
                continue;
            }
            Label name = new Label(l.description());
            name.setMaxWidth(320);
            TextField f = Kit.decimal(header.startsWith("Quantité reçue") ? s : null, "0");
            f.setPrefWidth(120);
            qty.put(l.id(), f);
            grid.addRow(r++, name, new Label(Formats.qty(l.quantity()) + (l.unit() == null ? "" : " " + l.unit())), f);
        }
        return grid;
    }

    private void openCancel(DocumentDto d) {
        TextField reason = Kit.text(null, "Obligatoire pour un document validé");
        Ui.Form form = new Ui.Form()
                .full(Ui.caption(d.kind().equals("INVOICE") && !"DRAFT".equals(d.status())
                        ? "La facture garde son numéro. Le stock est remis en place et les écritures comptables sont contre-passées."
                        : "Le document reste consultable avec la mention « Annulé »."))
                .field("reason", "Motif d'annulation", reason);
        Kit.editor(overlay, "Annuler " + side.singular(d.kind()).toLowerCase() + (d.number() == null ? "" : " " + d.number()), form,
                "Annuler le document", 560, () -> ctx.api().cancelDocument(side.base(), d.id(), reason.getText()), cancelled -> {
                    overlay.success("Document annulé.");
                    reopen(cancelled);
                });
    }
}
