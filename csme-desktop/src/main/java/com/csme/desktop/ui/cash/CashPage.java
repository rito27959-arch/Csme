package com.csme.desktop.ui.cash;

import com.csme.desktop.AppContext;
import com.csme.desktop.ui.common.Formats;
import com.csme.desktop.ui.common.Kit;
import com.csme.desktop.ui.common.Overlay;
import com.csme.desktop.ui.common.Page;
import com.csme.desktop.ui.common.Tables;
import com.csme.desktop.ui.common.Ui;
import com.csme.desktop.ui.common.ViewModel;
import com.csme.desktop.ui.trade.DocumentEditor;
import com.csme.desktop.ui.trade.DocumentSheet;
import com.csme.desktop.ui.trade.TradeSide;
import com.csme.shared.dto.AgencyDtos.AgencyDto;
import com.csme.shared.dto.CashDtos.CashOperationDto;
import com.csme.shared.dto.CashDtos.CashOperationRequest;
import com.csme.shared.dto.CashDtos.CashRegisterDto;
import com.csme.shared.dto.CashDtos.CashSessionDto;
import com.csme.shared.dto.CashDtos.CloseSessionRequest;
import com.csme.shared.dto.CashDtos.MethodTotal;
import com.csme.shared.dto.CashDtos.SaveCashRegisterRequest;
import com.csme.shared.dto.TradeDtos.PaymentMethodDto;
import com.csme.shared.security.Action;
import com.csme.shared.security.ErpModule;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * Caisse : ouverture avec fond de caisse, vente comptoir, encaissements et décaissements, clôture avec comparaison
 * entre le théorique et le compté, historique des sessions.
 */
public final class CashPage extends ViewModel implements Page {

    private static final Map<String, String> KINDS = Map.of(
            "SALE_RECEIPT", "Encaissement vente", "PURCHASE_PAYMENT", "Paiement fournisseur", "REFUND", "Remboursement",
            "RECEIPT", "Encaissement divers", "DISBURSEMENT", "Décaissement", "WITHDRAWAL", "Retrait / versement banque",
            "DEPOSIT", "Apport", "EXPENSE", "Dépense", "SALARY", "Salaire");

    private final AppContext ctx;
    private final Overlay overlay;
    private final FlowPane cards = new FlowPane(14, 14);
    private final ObservableList<CashSessionDto> sessions = FXCollections.observableArrayList();
    private final Kit.Stat open = new Kit.Stat("Caisses ouvertes", "cash", "mint");
    private final Kit.Stat cash = new Kit.Stat("Espèces en caisse", "wallet", "green");
    private final Kit.Stat receipts = new Kit.Stat("Entrées des sessions ouvertes", "arrow-down", "blue");
    private final Kit.Stat gaps = new Kit.Stat("Écarts de clôture (30 dernières)", "activity", "orange");
    private final VBox root;
    private final boolean canOperate;
    private final boolean canClose;
    private final boolean canManage;
    private List<CashRegisterDto> registers = List.of();

    public CashPage(AppContext ctx, Overlay overlay) {
        this.ctx = ctx;
        this.overlay = overlay;
        this.canOperate = ctx.session().can(ErpModule.CASH, Action.CREATE);
        this.canClose = ctx.session().can(ErpModule.CASH, Action.VALIDATE);
        this.canManage = ctx.session().can(ErpModule.CASH, Action.UPDATE);

        TableView<CashSessionDto> table = Tables.table(Ui.emptyState("clock", "Aucune session", "Chaque ouverture de caisse crée une "
                + "session ; sa clôture compare les espèces comptées au montant théorique.", null));
        table.getColumns().addAll(List.of(
                Tables.width(Tables.titled("Caisse", CashSessionDto::registerName, s -> "Ouverte par " + s.openedBy()), 190, 220),
                Tables.width(Tables.text("Ouverture", s -> Formats.dateTime(s.openedAt())), 120, 125),
                Tables.width(Tables.text("Clôture", s -> s.closedAt() == null ? "En cours" : Formats.dateTime(s.closedAt())), 120, 125),
                Tables.width(Tables.number("Entrées", CashSessionDto::receipts, Formats::money), 110, 115),
                Tables.width(Tables.number("Sorties", CashSessionDto::disbursements, Formats::money), 110, 115),
                Tables.width(Tables.number("Théorique", CashSessionDto::expectedCash, Formats::money), 110, 115),
                Tables.width(Tables.number("Compté", CashSessionDto::countedCash, v -> v == null ? "—" : Formats.money(v)), 110, 115),
                Tables.node("Écart", s -> s.difference() == null ? Ui.badge("Ouverte", "accent")
                        : s.difference().signum() == 0 ? Ui.badge("Juste", "success")
                        : Ui.badge((s.difference().signum() > 0 ? "+" : "") + Formats.money(s.difference()), "danger"))));
        Tables.onDoubleClick(table, s -> showSession(s.id()));
        table.setItems(sessions);
        VBox.setVgrow(table, Priority.ALWAYS);

        List<Node> actions = new ArrayList<>(List.of(Ui.spinner(busyProperty())));
        if (canManage) {
            Button add = Ui.secondary("Nouvelle caisse", "plus");
            add.setOnAction(e -> openRegisterEditor());
            actions.add(add);
        }
        if (canOperate) {
            Button sale = Ui.primary("Vente comptoir", "cash");
            sale.setOnAction(e -> checkout());
            actions.add(sale);
        }
        root = new VBox(16, Ui.pageHeader("Caisse", "Ouvertures, encaissements, décaissements et clôtures", actions.toArray(Node[]::new)),
                Ui.errorBanner(errorProperty()), Kit.stats(open, cash, receipts, gaps), cards, Ui.sectionTitle("Historique des sessions"), table);
        root.getStyleClass().add("csme-page");
    }

    @Override
    public Node view() {
        return root;
    }

    @Override
    public void onShow() {
        execute(() -> new Object[] {ctx.api().cashRegisters(), ctx.api().cashSessions(null)}, data -> {
            @SuppressWarnings("unchecked")
            List<CashRegisterDto> rs = (List<CashRegisterDto>) data[0];
            @SuppressWarnings("unchecked")
            List<CashSessionDto> ss = (List<CashSessionDto>) data[1];
            registers = rs;
            sessions.setAll(ss);
            renderCards();
            long openCount = rs.stream().filter(r -> r.openSessionId() != null).count();
            open.set(openCount + " / " + rs.size());
            cash.set(Formats.money(rs.stream().map(r -> r.currentCash() == null ? BigDecimal.ZERO : r.currentCash())
                    .reduce(BigDecimal.ZERO, BigDecimal::add)));
            receipts.set(Formats.money(ss.stream().filter(s -> "OPEN".equals(s.status())).map(CashSessionDto::receipts)
                    .reduce(BigDecimal.ZERO, BigDecimal::add)));
            BigDecimal gapTotal = ss.stream().limit(30).map(s -> s.difference() == null ? BigDecimal.ZERO : s.difference())
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            long gapCount = ss.stream().limit(30).filter(s -> s.difference() != null && s.difference().signum() != 0).count();
            gaps.set(Formats.money(gapTotal)).note(gapCount == 0 ? "Aucun écart" : gapCount + " session(s) avec écart",
                    gapCount == 0 ? "success" : "warning");
        });
    }

    @Override
    public Optional<PrimaryAction> primaryAction() {
        return canOperate ? Optional.of(new PrimaryAction("Vente comptoir", "cash", this::checkout)) : Optional.empty();
    }

    private void renderCards() {
        cards.getChildren().clear();
        if (registers.isEmpty()) {
            Button create = canManage ? Ui.primary("Créer une caisse", "plus") : null;
            if (create != null) {
                create.setOnAction(e -> openRegisterEditor());
            }
            cards.getChildren().add(Ui.emptyState("cash", "Aucune caisse", "Créez une caisse par point de vente : elle "
                    + "s'ouvre avec un fond de caisse et se clôture en fin de journée.", create));
            return;
        }
        for (CashRegisterDto r : registers) {
            cards.getChildren().add(card(r));
        }
    }

    private Node card(CashRegisterDto r) {
        boolean isOpen = r.openSessionId() != null;
        Label name = new Label(r.name());
        name.getStyleClass().add("csme-section-title");
        HBox head = new HBox(10, Ui.tile("cash", isOpen ? "green" : "gray", 30), new VBox(1, name, Ui.caption(r.agencyName())),
                Ui.spacer(), Ui.badge(isOpen ? "Ouverte" : "Fermée", isOpen ? "success" : "neutral"));
        head.setAlignment(Pos.CENTER_LEFT);
        VBox card = new VBox(10, head);
        if (isOpen) {
            Label amount = new Label(Formats.money(r.currentCash()));
            amount.getStyleClass().add("csme-stat-value");
            card.getChildren().addAll(new VBox(2, Ui.caption("Espèces théoriques"), amount),
                    Ui.caption("Ouverte par " + r.openedBy() + " · " + Formats.relative(r.openedAt())));
            HBox buttons = new HBox(8);
            if (canOperate) {
                Button op = Ui.secondary("Opération", "swap");
                op.setOnAction(e -> openOperation(r));
                buttons.getChildren().add(op);
            }
            Button detail = Ui.iconButton("file", "Détail de la session");
            detail.setOnAction(e -> showSession(r.openSessionId()));
            buttons.getChildren().add(detail);
            if (canClose) {
                Button close = Ui.primary("Clôturer", "lock");
                close.setOnAction(e -> openClose(r));
                buttons.getChildren().add(close);
            }
            card.getChildren().add(buttons);
        } else {
            card.getChildren().add(Ui.caption("Ouvrez la caisse pour encaisser en espèces."));
            if (canOperate && r.active()) {
                Button openButton = Ui.primary("Ouvrir la caisse", "power");
                openButton.setOnAction(e -> openSession(r));
                card.getChildren().add(openButton);
            }
        }
        card.getStyleClass().addAll("csme-card", "csme-register-card");
        return card;
    }

    private void checkout() {
        if (registers.stream().noneMatch(r -> r.openSessionId() != null)) {
            overlay.error("Ouvrez d'abord une caisse pour encaisser une vente.");
            return;
        }
        DocumentEditor.open(ctx, overlay, TradeSide.SALES, "INVOICE", null, true, invoice -> {
            overlay.success("Vente " + invoice.number() + " encaissée.");
            onShow();
            new DocumentSheet(ctx, overlay, TradeSide.SALES, d -> onShow()).open(invoice.id());
        });
    }

    private void openSession(CashRegisterDto r) {
        TextField amount = Kit.decimal(null, "0");
        Ui.Form form = new Ui.Form().full(Ui.caption("Comptez les espèces présentes dans le tiroir avant la première vente."))
                .field("openingFloat", "Fond de caisse (" + Formats.currencySymbol() + ")", amount);
        Kit.editor(overlay, "Ouvrir « " + r.name() + " »", form, "Ouvrir la caisse", 480,
                () -> ctx.api().openCash(r.id(), Kit.number(amount)), s -> {
                    overlay.success("Caisse ouverte.");
                    onShow();
                });
    }

    private void openOperation(CashRegisterDto r) {
        execute(() -> ctx.api().paymentMethods(), methods -> {
            ComboBox<String> kind = Kit.picker(List.of("RECEIPT", "DISBURSEMENT", "WITHDRAWAL", "DEPOSIT"), KINDS::get, null);
            kind.getSelectionModel().select("DISBURSEMENT");
            List<PaymentMethodDto> active = methods.stream().filter(PaymentMethodDto::active).toList();
            ComboBox<PaymentMethodDto> method = Kit.picker(active, PaymentMethodDto::name, "Moyen");
            active.stream().filter(m -> m.kind().equals("CASH")).findFirst().ifPresent(m -> method.getSelectionModel().select(m));
            TextField amount = Kit.decimal(null, "0");
            TextField label = Kit.text(null, "Achat de fournitures, versement en banque…");
            TextField reference = Kit.text(null, "Pièce justificative (facultatif)");
            Ui.Form form = new Ui.Form().pair("kind", "Type", kind, "methodId", "Moyen", method)
                    .pair("amount", "Montant (" + Formats.currencySymbol() + ")", amount, "reference", "Référence", reference)
                    .field("label", "Libellé", label);
            Kit.editor(overlay, "Opération de caisse · " + r.name(), form, "Enregistrer", 600, () -> ctx.api().cashOperation(r.id(),
                    new CashOperationRequest(kind.getValue(), Kit.number(amount), method.getValue() == null ? null : method.getValue().id(),
                            label.getText(), reference.getText())), op -> {
                overlay.success(KINDS.get(op.kind()) + " enregistré : " + Formats.money(op.amount().abs()) + ".");
                onShow();
            });
        });
    }

    private void openClose(CashRegisterDto r) {
        execute(() -> ctx.api().cashSession(r.openSessionId()), s -> {
            TextField counted = Kit.decimal(null, Formats.amount(s.expectedCash()));
            TextField note = Kit.text(null, "Obligatoire en cas d'écart");
            Label gap = new Label("—");
            gap.getStyleClass().add("csme-semibold");
            counted.textProperty().addListener((o, a, b) -> {
                try {
                    BigDecimal c = Kit.number(counted);
                    if (c == null) {
                        gap.setText("—");
                        return;
                    }
                    BigDecimal d = c.subtract(s.expectedCash());
                    gap.setText(d.signum() == 0 ? "Caisse juste" : (d.signum() > 0 ? "Excédent de " : "Manque de ") + Formats.money(d.abs()));
                    gap.getStyleClass().removeAll("csme-tone-success", "csme-tone-danger");
                    gap.getStyleClass().add(d.signum() == 0 ? "csme-tone-success" : "csme-tone-danger");
                } catch (IllegalArgumentException e) {
                    gap.setText("—");
                }
            });
            GridPane recap = summaryGrid(s);
            Ui.Form form = new Ui.Form().full(recap)
                    .pair("countedCash", "Espèces comptées (" + Formats.currencySymbol() + ")", counted, "gap", "Écart", gap)
                    .field("note", "Commentaire", note);
            Kit.editor(overlay, "Clôturer « " + r.name() + " »", form, "Clôturer la caisse", 620,
                    () -> ctx.api().closeCash(s.id(), new CloseSessionRequest(Kit.number(counted), note.getText())), closed -> {
                        overlay.success(closed.difference().signum() == 0 ? "Caisse clôturée : elle est juste."
                                : "Caisse clôturée avec un écart de " + Formats.money(closed.difference()) + ".");
                        onShow();
                    });
        });
    }

    private GridPane summaryGrid(CashSessionDto s) {
        GridPane g = new GridPane();
        g.setHgap(24);
        g.setVgap(4);
        int row = 0;
        g.addRow(row++, Ui.caption("Fond de caisse"), new Label(Formats.money(s.openingFloat())));
        for (MethodTotal m : s.byMethod()) {
            g.addRow(row++, Ui.caption(m.method()), new Label(Formats.money(m.amount())));
        }
        Label expected = new Label(Formats.money(s.expectedCash()));
        expected.getStyleClass().add("csme-semibold");
        g.addRow(row, new Label("Espèces théoriques"), expected);
        return g;
    }

    private void showSession(java.util.UUID id) {
        execute(() -> new Object[] {ctx.api().cashSession(id), ctx.api().cashOperations(id)}, data -> {
            CashSessionDto s = (CashSessionDto) data[0];
            @SuppressWarnings("unchecked")
            List<CashOperationDto> ops = (List<CashOperationDto>) data[1];
            TableView<CashOperationDto> table = Tables.table("Aucune opération.");
            table.getColumns().addAll(List.of(
                    Tables.text("Heure", o -> Formats.dateTime(o.occurredAt())),
                    Tables.text("Type", o -> KINDS.getOrDefault(o.kind(), o.kind())),
                    Tables.text("Libellé", CashOperationDto::label),
                    Tables.text("Moyen", CashOperationDto::method),
                    Tables.number("Montant", CashOperationDto::amount, v -> (v.signum() > 0 ? "+" : "") + Formats.money(v)),
                    Tables.text("Par", o -> Kit.dash(o.userEmail()))));
            table.getItems().setAll(ops);
            table.setPrefHeight(320);
            VBox content = new VBox(14, summaryGrid(s), table);
            if (s.closingNote() != null) {
                content.getChildren().add(Ui.caption("Commentaire de clôture : " + s.closingNote()));
            }
            Button close = new Button("Fermer");
            close.setCancelButton(true);
            close.setOnAction(e -> overlay.close());
            overlay.sheet("Session · " + s.registerName() + " · " + Formats.dateTime(s.openedAt()), content, 860, close);
        });
    }

    private void openRegisterEditor() {
        execute(() -> ctx.api().agencies(), agencies -> {
            List<AgencyDto> active = agencies.stream().filter(AgencyDto::active).toList();
            if (active.isEmpty()) {
                overlay.error("Créez d'abord une agence.");
                return;
            }
            TextField name = Kit.text(null, "Caisse principale, Caisse boutique…");
            ComboBox<AgencyDto> agency = Kit.picker(active, AgencyDto::name, "Agence");
            if (active.size() == 1) {
                agency.getSelectionModel().selectFirst();
            }
            Ui.Form form = new Ui.Form().field("name", "Nom", name).field("agencyId", "Agence", agency);
            Kit.editor(overlay, "Nouvelle caisse", form, "Créer", 500, () -> ctx.api().createCashRegister(
                    new SaveCashRegisterRequest(name.getText(), agency.getValue() == null ? null : agency.getValue().id())), r -> {
                overlay.success("Caisse « " + r.name() + " » créée.");
                onShow();
            });
        });
    }
}
