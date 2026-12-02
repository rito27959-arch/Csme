package com.csme.desktop.ui.finance;

import com.csme.desktop.AppContext;
import com.csme.desktop.ui.common.Formats;
import com.csme.desktop.ui.common.Kit;
import com.csme.desktop.ui.common.Overlay;
import com.csme.desktop.ui.common.Page;
import com.csme.desktop.ui.common.Pager;
import com.csme.desktop.ui.common.Tables;
import com.csme.desktop.ui.common.Ui;
import com.csme.desktop.ui.common.ViewModel;
import com.csme.shared.dto.FinanceDtos.AccountDto;
import com.csme.shared.dto.FinanceDtos.EntryDto;
import com.csme.shared.dto.FinanceDtos.EntryLineDto;
import com.csme.shared.dto.FinanceDtos.EntryLineInput;
import com.csme.shared.dto.FinanceDtos.LedgerLine;
import com.csme.shared.dto.FinanceDtos.ManualEntryRequest;
import com.csme.shared.dto.FinanceDtos.PeriodDto;
import com.csme.shared.dto.FinanceDtos.SaveAccountRequest;
import com.csme.shared.dto.FinanceDtos.StatementLine;
import com.csme.shared.dto.FinanceDtos.Statements;
import com.csme.shared.dto.FinanceDtos.TrialBalanceLine;
import com.csme.shared.security.Action;
import com.csme.shared.security.ErpModule;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** Comptabilité : journal des écritures, plan comptable, grand livre, balance, états financiers et clôture des périodes. */
public final class AccountingPage extends ViewModel implements Page {

    private enum Tab { JOURNAL, CHART, LEDGER, BALANCE, STATEMENTS, PERIODS }

    static final Map<String, String> JOURNALS = Map.of("VT", "Ventes", "AC", "Achats", "CA", "Caisse", "BQ", "Banque",
            "OD", "Opérations diverses", "PA", "Paie");
    static final Map<String, String> TYPES = Map.of("ASSET", "Actif", "LIABILITY", "Passif", "EQUITY", "Capitaux propres",
            "INCOME", "Produit", "EXPENSE", "Charge");

    private final AppContext ctx;
    private final Overlay overlay;
    private final Kit.Segmented<Tab> tabs = new Kit.Segmented<>(t -> switch (t) {
        case JOURNAL -> "Journal";
        case CHART -> "Plan comptable";
        case LEDGER -> "Grand livre";
        case BALANCE -> "Balance";
        case STATEMENTS -> "États financiers";
        case PERIODS -> "Périodes";
    }, Tab.values());
    private final StackPane content = new StackPane();
    private final ObservableList<EntryDto> entries = FXCollections.observableArrayList();
    private final ObservableList<AccountDto> accounts = FXCollections.observableArrayList();
    private final FilteredList<AccountDto> filteredAccounts = new FilteredList<>(accounts);
    private final ObservableList<LedgerLine> ledger = FXCollections.observableArrayList();
    private final ObservableList<TrialBalanceLine> balance = FXCollections.observableArrayList();
    private final ObservableList<PeriodDto> periods = FXCollections.observableArrayList();
    private final ComboBox<String> journal;
    private final TextField search = Ui.searchField("Libellé, numéro, référence…", 260);
    private final ComboBox<AccountDto> ledgerAccount = Kit.picker(List.of(), a -> a.code() + "  " + a.name(), "Compte");
    private final VBox statementsBox = new VBox(16);
    private final Pager pager;
    private final Label balanceCheck = new Label();
    private final Node journalView;
    private final Node chartView;
    private final Node ledgerView;
    private final Node balanceView;
    private final Node statementsView;
    private final Node periodsView;
    private final VBox root;
    private int page;

    public AccountingPage(AppContext ctx, Overlay overlay) {
        this.ctx = ctx;
        this.overlay = overlay;
        List<String> codes = new ArrayList<>();
        codes.add(null);
        codes.addAll(List.of("VT", "AC", "CA", "BQ", "PA", "OD"));
        journal = Kit.picker(codes, c -> c + " · " + JOURNALS.get(c), "Tous les journaux");
        journal.setPrefWidth(220);
        journal.setMaxWidth(220);
        pager = new Pager(p -> {
            page = p;
            loadEntries();
        });
        journalView = buildJournal();
        chartView = buildChart();
        ledgerView = buildLedger();
        balanceView = buildBalance();
        ScrollPane st = new ScrollPane(statementsBox);
        st.setFitToWidth(true);
        st.getStyleClass().add("csme-sheet-scroll");
        statementsView = st;
        periodsView = buildPeriods();
        content.getChildren().setAll(journalView);
        VBox.setVgrow(content, Priority.ALWAYS);
        tabs.valueProperty().addListener((o, a, t) -> switchTab(t));
        journal.valueProperty().addListener((o, a, b) -> {
            page = 0;
            loadEntries();
        });
        search.setOnAction(e -> {
            page = 0;
            loadEntries();
        });
        search.textProperty().addListener((o, a, b) -> filteredAccounts.setPredicate(acc -> Kit.matches(b, acc.code(), acc.name())));

        List<Node> actions = new ArrayList<>(List.of(Ui.spinner(busyProperty())));
        if (ctx.session().can(ErpModule.ACCOUNTING, Action.UPDATE)) {
            Button account = Ui.secondary("Nouveau compte", "plus");
            account.setOnAction(e -> openAccount());
            actions.add(account);
        }
        if (ctx.session().can(ErpModule.ACCOUNTING, Action.CREATE)) {
            Button entry = Ui.primary("Écriture manuelle", "edit");
            entry.setOnAction(e -> openEntry());
            actions.add(entry);
        }
        root = new VBox(16, Ui.pageHeader("Comptabilité", "Écritures automatiques, plan comptable, états et clôtures",
                actions.toArray(Node[]::new)), Ui.errorBanner(errorProperty()), Kit.toolbar(tabs.node(), Ui.spacer(), journal, search),
                content);
        root.getStyleClass().add("csme-page");
        switchTab(Tab.JOURNAL);
    }

    @Override
    public Node view() {
        return root;
    }

    @Override
    public void onShow() {
        execute(ctx.api()::accounts, list -> {
            accounts.setAll(list);
            ledgerAccount.getItems().setAll(list);
            switchTab(tabs.value());
        });
    }

    @Override
    public Optional<PrimaryAction> primaryAction() {
        return ctx.session().can(ErpModule.ACCOUNTING, Action.CREATE)
                ? Optional.of(new PrimaryAction("Écriture manuelle", "edit", this::openEntry)) : Optional.empty();
    }

    @Override
    public void focusSearch() {
        search.requestFocus();
    }

    private void switchTab(Tab t) {
        Tab tab = t == null ? Tab.JOURNAL : t;
        journal.setVisible(tab == Tab.JOURNAL);
        journal.setManaged(tab == Tab.JOURNAL);
        search.setVisible(tab == Tab.JOURNAL || tab == Tab.CHART);
        search.setManaged(tab == Tab.JOURNAL || tab == Tab.CHART);
        switch (tab) {
            case JOURNAL -> {
                content.getChildren().setAll(journalView);
                loadEntries();
            }
            case CHART -> content.getChildren().setAll(chartView);
            case LEDGER -> {
                content.getChildren().setAll(ledgerView);
                if (ledgerAccount.getValue() == null && !accounts.isEmpty()) {
                    accounts.stream().filter(a -> a.code().equals("571")).findFirst()
                            .ifPresent(a -> ledgerAccount.getSelectionModel().select(a));
                }
                loadLedger();
            }
            case BALANCE -> {
                content.getChildren().setAll(balanceView);
                execute(() -> ctx.api().trialBalance(null, null), list -> {
                    balance.setAll(list);
                    BigDecimal d = list.stream().map(TrialBalanceLine::debit).reduce(BigDecimal.ZERO, BigDecimal::add);
                    BigDecimal c = list.stream().map(TrialBalanceLine::credit).reduce(BigDecimal.ZERO, BigDecimal::add);
                    boolean ok = d.compareTo(c) == 0;
                    balanceCheck.setText((ok ? "✓ Balance équilibrée" : "⚠ Balance déséquilibrée") + " — total débit " + Formats.money(d)
                            + " · total crédit " + Formats.money(c));
                    balanceCheck.getStyleClass().setAll("label", ok ? "csme-tone-success" : "csme-tone-danger");
                });
            }
            case STATEMENTS -> {
                content.getChildren().setAll(statementsView);
                LocalDate from = LocalDate.now().withDayOfYear(1);
                execute(() -> ctx.api().statements(from, LocalDate.now()), this::showStatements);
            }
            case PERIODS -> {
                content.getChildren().setAll(periodsView);
                execute(() -> ctx.api().periods(LocalDate.now().getYear()), periods::setAll);
            }
        }
    }

    // ------------------------------------------------------------------ journal

    private Node buildJournal() {
        TableView<EntryDto> table = Tables.table(Ui.emptyState("book", "Aucune écriture", "Les factures, paiements, dépenses, "
                + "opérations de caisse et la paie génèrent automatiquement leurs écritures.", null));
        table.getColumns().addAll(List.of(
                Tables.width(Tables.text("Date", e -> Formats.date(e.date())), 92, 92),
                Tables.width(Tables.node("Journal", e -> Ui.badge(e.journal(), e.reversal() ? "danger" : "accent")), 80, 80),
                Tables.width(Tables.titled("Écriture", EntryDto::label, e -> e.number() + (e.reference() == null ? "" : " · " + e.reference())
                        + (e.reversal() ? " · contre-passation" : "")), 260, 360),
                Tables.text("Comptes", e -> String.join(", ", e.lines().stream().map(EntryLineDto::accountCode).distinct().toList())),
                Tables.width(Tables.number("Montant", EntryDto::amount, Formats::money), 120, 130),
                Tables.text("Par", e -> Kit.dash(e.userEmail()))));
        Tables.onDoubleClick(table, this::showEntry);
        table.setItems(entries);
        VBox.setVgrow(table, Priority.ALWAYS);
        return new VBox(10, table, pager);
    }

    private void loadEntries() {
        Kit.SheetVm vm = new Kit.SheetVm();
        vm.run(() -> ctx.api().entries(journal.getValue(), search.getText(), page, 50), r -> {
            entries.setAll(r.items());
            pager.update(r);
        });
    }

    private void showEntry(EntryDto e) {
        GridPane grid = new GridPane();
        grid.setHgap(18);
        grid.setVgap(6);
        String[] heads = {"Compte", "Intitulé", "Libellé", "Débit", "Crédit"};
        for (int i = 0; i < heads.length; i++) {
            Label h = new Label(heads[i]);
            h.getStyleClass().add("csme-field-label");
            grid.add(h, i, 0);
        }
        int r = 1;
        for (EntryLineDto l : e.lines()) {
            grid.addRow(r++, new Label(l.accountCode()), new Label(Kit.dash(l.accountName())), Ui.caption(Kit.dash(l.partner() != null
                    ? l.partner() : l.label())), new Label(l.debit().signum() == 0 ? "" : Formats.money(l.debit())),
                    new Label(l.credit().signum() == 0 ? "" : Formats.money(l.credit())));
        }
        Button close = new Button("Fermer");
        close.setCancelButton(true);
        close.setOnAction(ev -> overlay.close());
        VBox box = new VBox(12, Ui.caption(JOURNALS.get(e.journal()) + " · " + Formats.date(e.date()) + " · " + Kit.dash(e.userEmail())), grid);
        overlay.sheet(e.number() + " — " + e.label(), box, 760, close);
    }

    // ------------------------------------------------------------------ plan comptable, grand livre, balance

    private Node buildChart() {
        TableView<AccountDto> table = Tables.table("Aucun compte.");
        table.getColumns().addAll(List.of(
                Tables.width(Tables.text("Compte", AccountDto::code), 80, 90),
                Tables.width(Tables.text("Intitulé", AccountDto::name), 220, 320),
                Tables.node("Nature", a -> Ui.badge(TYPES.get(a.type()), switch (a.type()) {
                    case "INCOME" -> "success";
                    case "EXPENSE" -> "warning";
                    default -> "accent";
                })),
                Tables.number("Débit", AccountDto::debit, Formats::money),
                Tables.number("Crédit", AccountDto::credit, Formats::money),
                Tables.number("Solde", AccountDto::balance, v -> v.signum() == 0 ? "—" : Formats.money(v.abs()) + (v.signum() > 0 ? " D" : " C"))));
        Tables.onDoubleClick(table, a -> {
            ledgerAccount.getSelectionModel().select(a);
            tabs.select(Tab.LEDGER);
        });
        table.setItems(filteredAccounts);
        return table;
    }

    private Node buildLedger() {
        TableView<LedgerLine> table = Tables.table("Aucun mouvement sur ce compte.");
        table.getColumns().addAll(List.of(
                Tables.width(Tables.text("Date", l -> Formats.date(l.date())), 92, 92),
                Tables.width(Tables.text("Écriture", LedgerLine::number), 120, 130),
                Tables.text("Libellé", LedgerLine::label),
                Tables.number("Débit", LedgerLine::debit, v -> v.signum() == 0 ? "" : Formats.money(v)),
                Tables.number("Crédit", LedgerLine::credit, v -> v.signum() == 0 ? "" : Formats.money(v)),
                Tables.number("Solde", LedgerLine::runningBalance, v -> Formats.money(v.abs()) + (v.signum() >= 0 ? " D" : " C"))));
        table.setItems(ledger);
        VBox.setVgrow(table, Priority.ALWAYS);
        ledgerAccount.setPrefWidth(360);
        ledgerAccount.setMaxWidth(360);
        ledgerAccount.valueProperty().addListener((o, a, b) -> loadLedger());
        HBox bar = new HBox(10, ledgerAccount);
        bar.setAlignment(Pos.CENTER_LEFT);
        return new VBox(10, bar, table);
    }

    private void loadLedger() {
        AccountDto a = ledgerAccount.getValue();
        if (a == null) {
            ledger.clear();
            return;
        }
        execute(() -> ctx.api().ledger(a.code(), null, null), ledger::setAll);
    }

    private Node buildBalance() {
        TableView<TrialBalanceLine> table = Tables.table("Aucune écriture.");
        table.getColumns().addAll(List.of(
                Tables.width(Tables.text("Compte", TrialBalanceLine::code), 80, 90),
                Tables.width(Tables.text("Intitulé", TrialBalanceLine::name), 220, 300),
                Tables.number("Mouvements débit", TrialBalanceLine::debit, Formats::money),
                Tables.number("Mouvements crédit", TrialBalanceLine::credit, Formats::money),
                Tables.number("Solde débiteur", TrialBalanceLine::balanceDebit, v -> v.signum() == 0 ? "" : Formats.money(v)),
                Tables.number("Solde créditeur", TrialBalanceLine::balanceCredit, v -> v.signum() == 0 ? "" : Formats.money(v))));
        table.setItems(balance);
        VBox.setVgrow(table, Priority.ALWAYS);
        return new VBox(10, balanceCheck, table);
    }

    // ------------------------------------------------------------------ états financiers

    private void showStatements(Statements s) {
        Label title = Ui.sectionTitle("Exercice en cours : du " + Formats.date(s.from()) + " au " + Formats.date(s.to()));
        VBox income = statementCard("Compte de résultat", List.of(
                new Block("Produits", s.income(), s.totalIncome()), new Block("Charges", s.expenses(), s.totalExpenses())),
                s.result().signum() >= 0 ? "Bénéfice" : "Perte", s.result());
        VBox sheet = statementCard("Bilan", List.of(
                new Block("Actif", s.assets(), s.totalAssets()), new Block("Passif et capitaux propres", s.liabilities(), s.totalLiabilities())),
                s.totalAssets().compareTo(s.totalLiabilities()) == 0 ? "Bilan équilibré" : "Écart", s.totalAssets().subtract(s.totalLiabilities()));
        HBox.setHgrow(income, Priority.ALWAYS);
        HBox.setHgrow(sheet, Priority.ALWAYS);
        income.setPrefWidth(10);
        sheet.setPrefWidth(10);
        statementsBox.getChildren().setAll(title, new HBox(16, income, sheet));
    }

    private record Block(String title, List<StatementLine> lines, BigDecimal total) {
    }

    private VBox statementCard(String title, List<Block> blocks, String resultLabel, BigDecimal result) {
        VBox card = Ui.card(Ui.sectionTitle(title));
        for (Block b : blocks) {
            Label h = new Label(b.title());
            h.getStyleClass().add("csme-field-label");
            card.getChildren().add(h);
            if (b.lines().isEmpty()) {
                card.getChildren().add(Ui.caption("—"));
            }
            for (StatementLine l : b.lines()) {
                HBox row = new HBox(8, Ui.caption(l.code()), new Label(l.name()), Ui.spacer(), new Label(Formats.money(l.amount())));
                row.setAlignment(Pos.CENTER_LEFT);
                card.getChildren().add(row);
            }
            Label total = new Label(Formats.money(b.total()));
            total.getStyleClass().add("csme-semibold");
            HBox t = new HBox(new Label("Total " + b.title().toLowerCase()), Ui.spacer(), total);
            t.getStyleClass().add("csme-semibold");
            card.getChildren().add(t);
        }
        Label r = new Label(Formats.money(result));
        r.getStyleClass().addAll("csme-stat-value", result.signum() >= 0 ? "csme-tone-success" : "csme-tone-danger");
        HBox res = new HBox(new Label(resultLabel), Ui.spacer(), r);
        res.setAlignment(Pos.CENTER_LEFT);
        card.getChildren().add(res);
        return card;
    }

    // ------------------------------------------------------------------ périodes

    private Node buildPeriods() {
        TableView<PeriodDto> table = Tables.table("—");
        table.getColumns().addAll(List.of(
                Tables.text("Mois", p -> capitalize(p.period().getMonth().getDisplayName(TextStyle.FULL, Locale.FRANCE)) + " " + p.period().getYear()),
                Tables.number("Écritures", p -> BigDecimal.valueOf(p.entries()), Formats::qty),
                Tables.node("État", p -> p.closed() ? Ui.badge("Clôturée", "neutral")
                        : p.period().isBefore(LocalDate.now().withDayOfMonth(1)) ? Ui.badge("À clôturer", "warning") : Ui.badge("Ouverte", "success")),
                Tables.text("Clôturée le", p -> p.closed() ? Formats.dateTime(p.closedAt()) + " · " + p.closedBy() : "—")));
        if (ctx.session().can(ErpModule.ACCOUNTING, Action.VALIDATE)) {
            table.getColumns().add(Tables.menuColumn(p -> p.closed() || !p.period().isBefore(LocalDate.now().withDayOfMonth(1)) ? new Label()
                    : Ui.rowMenu(Ui.menuItem("Clôturer la période…", "lock", () -> overlay.confirm("Clôturer " + p.period().getMonthValue()
                            + "/" + p.period().getYear() + " ?", "Plus aucune écriture ne pourra être passée sur ce mois : ventes, paiements "
                            + "et corrections devront être datés d'une période ouverte.", "Clôturer", true,
                    () -> execute(() -> ctx.api().closePeriod(p.period()), list -> {
                        periods.setAll(list);
                        overlay.success("Période clôturée.");
                    }, err -> overlay.error(err.getMessage())))))));
        }
        table.setItems(periods);
        return table;
    }

    private static String capitalize(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    // ------------------------------------------------------------------ saisies

    private void openAccount() {
        TextField code = Kit.text(null, "6052");
        TextField name = Kit.text(null, "Fournitures non stockables");
        ComboBox<String> type = Kit.picker(List.of("ASSET", "LIABILITY", "EQUITY", "INCOME", "EXPENSE"), TYPES::get, "Nature");
        Ui.Form form = new Ui.Form().pair("code", "Numéro", code, "type", "Nature", type).field("name", "Intitulé", name);
        Kit.editor(overlay, "Nouveau compte", form, "Créer", 560, () -> ctx.api().createAccount(new SaveAccountRequest(code.getText(),
                name.getText(), type.getValue())), a -> {
            overlay.success("Compte " + a.code() + " créé.");
            onShow();
        });
    }

    private void openEntry() {
        ComboBox<String> jr = Kit.picker(List.of("OD", "BQ", "CA", "VT", "AC", "PA"), c -> c + " · " + JOURNALS.get(c), null);
        jr.getSelectionModel().select("OD");
        var date = Kit.date(LocalDate.now());
        TextField label = Kit.text(null, "Libellé de l'écriture");
        TextField reference = Kit.text(null, "Pièce (facultatif)");
        VBox rows = new VBox(6);
        List<TextField[]> fields = new ArrayList<>();
        Label sum = new Label();
        Runnable recompute = () -> {
            BigDecimal d = BigDecimal.ZERO;
            BigDecimal c = BigDecimal.ZERO;
            for (TextField[] f : fields) {
                try {
                    d = d.add(Kit.number(f[1]) == null ? BigDecimal.ZERO : Kit.number(f[1]));
                    c = c.add(Kit.number(f[2]) == null ? BigDecimal.ZERO : Kit.number(f[2]));
                } catch (IllegalArgumentException ignored) {
                    // saisie en cours
                }
            }
            boolean ok = d.compareTo(c) == 0 && d.signum() > 0;
            sum.setText("Débit " + Formats.money(d) + " · Crédit " + Formats.money(c) + (ok ? "  ✓ équilibrée" : "  — écart " + Formats.money(d.subtract(c).abs())));
            sum.getStyleClass().setAll("label", ok ? "csme-tone-success" : "csme-tone-warning");
        };
        Runnable addRow = () -> {
            TextField account = Kit.text(null, "Compte");
            account.setPrefWidth(110);
            TextField debit = Kit.decimal(null, "Débit");
            TextField credit = Kit.decimal(null, "Crédit");
            TextField lineLabel = Kit.text(null, "Libellé de ligne (facultatif)");
            HBox.setHgrow(lineLabel, Priority.ALWAYS);
            debit.setPrefWidth(140);
            credit.setPrefWidth(140);
            debit.textProperty().addListener((o, a, b) -> recompute.run());
            credit.textProperty().addListener((o, a, b) -> recompute.run());
            fields.add(new TextField[] {account, debit, credit, lineLabel});
            rows.getChildren().add(new HBox(8, account, lineLabel, debit, credit));
        };
        addRow.run();
        addRow.run();
        Button more = Ui.secondary("Ajouter une ligne", "plus");
        more.setOnAction(e -> addRow.run());
        recompute.run();
        Ui.Form form = new Ui.Form().pair("journal", "Journal", jr, "date", "Date", date).pair("label", "Libellé", label, "reference", "Pièce", reference)
                .field("lines", "Lignes (numéros du plan comptable)", new VBox(8, rows, new HBox(10, more, Ui.spacer(), sum)));
        Kit.editor(overlay, "Écriture manuelle", form, "Passer l'écriture", 820, () -> {
            List<EntryLineInput> lines = new ArrayList<>();
            for (TextField[] f : fields) {
                if (!f[0].getText().isBlank()) {
                    lines.add(new EntryLineInput(f[0].getText(), f[3].getText(), Kit.number(f[1]), Kit.number(f[2])));
                }
            }
            return ctx.api().manualEntry(new ManualEntryRequest(jr.getValue(), date.getValue(), label.getText(), reference.getText(), lines));
        }, e -> {
            overlay.success("Écriture " + e.number() + " passée.");
            tabs.select(Tab.JOURNAL);
            onShow();
        });
    }
}
