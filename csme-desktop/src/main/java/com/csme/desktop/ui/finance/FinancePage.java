package com.csme.desktop.ui.finance;

import com.csme.desktop.AppContext;
import com.csme.desktop.ui.common.Formats;
import com.csme.desktop.ui.common.Kit;
import com.csme.desktop.ui.common.Overlay;
import com.csme.desktop.ui.common.Page;
import com.csme.desktop.ui.common.Tables;
import com.csme.desktop.ui.common.Ui;
import com.csme.desktop.ui.common.ViewModel;
import com.csme.shared.dto.CashDtos.BankAccountDto;
import com.csme.shared.dto.CashDtos.BankTransactionDto;
import com.csme.shared.dto.CashDtos.BankTransactionRequest;
import com.csme.shared.dto.CashDtos.CashRegisterDto;
import com.csme.shared.dto.CashDtos.SaveBankAccountRequest;
import com.csme.shared.dto.FinanceDtos.AgingLine;
import com.csme.shared.dto.FinanceDtos.BudgetDto;
import com.csme.shared.dto.FinanceDtos.ExpenseCategory;
import com.csme.shared.dto.FinanceDtos.ExpenseDto;
import com.csme.shared.dto.FinanceDtos.ExpenseRequest;
import com.csme.shared.dto.FinanceDtos.FinanceOverview;
import com.csme.shared.dto.FinanceDtos.MonthAmount;
import com.csme.shared.dto.FinanceDtos.SaveBudgetRequest;
import com.csme.shared.dto.PartnerDtos.SupplierDto;
import com.csme.shared.dto.TradeDtos.PaymentMethodDto;
import com.csme.shared.security.Action;
import com.csme.shared.security.ErpModule;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** Finances : trésorerie, flux, dépenses, budgets, comptes bancaires et rapprochement, créances et dettes par ancienneté. */
public final class FinancePage extends ViewModel implements Page {

    private enum Tab { EXPENSES, BUDGETS, BANK, RECEIVABLES, PAYABLES }

    private final AppContext ctx;
    private final Overlay overlay;
    private final Kit.Stat treasury = new Kit.Stat("Trésorerie disponible", "bank", "green");
    private final Kit.Stat receivables = new Kit.Stat("Créances clients", "arrow-down", "blue");
    private final Kit.Stat payables = new Kit.Stat("Dettes fournisseurs", "arrow-up", "orange");
    private final Kit.Stat result = new Kit.Stat("Résultat du mois", "chart", "indigo");
    private final BarChart<String, Number> flow = new BarChart<>(new CategoryAxis(), new NumberAxis());
    private final Kit.Segmented<Tab> tabs = new Kit.Segmented<>(t -> switch (t) {
        case EXPENSES -> "Dépenses";
        case BUDGETS -> "Budgets";
        case BANK -> "Banque";
        case RECEIVABLES -> "Créances clients";
        case PAYABLES -> "Dettes fournisseurs";
    }, Tab.values());
    private final StackPane content = new StackPane();
    private final ObservableList<ExpenseDto> expenses = FXCollections.observableArrayList();
    private final ObservableList<BudgetDto> budgets = FXCollections.observableArrayList();
    private final ObservableList<BankAccountDto> banks = FXCollections.observableArrayList();
    private final ObservableList<BankTransactionDto> transactions = FXCollections.observableArrayList();
    private final ObservableList<AgingLine> aging = FXCollections.observableArrayList();
    private final ComboBox<BankAccountDto> bankPicker = Kit.picker(List.of(), BankAccountDto::name, "Compte bancaire");
    private final TableView<BankTransactionDto> bankTable = Tables.table("Aucun mouvement sur ce compte.");
    private final Node expensesView;
    private final Node budgetsView;
    private final Node bankView;
    private final Node agingView;
    private final VBox root;
    private final boolean canCreate;
    private final boolean canUpdate;

    public FinancePage(AppContext ctx, Overlay overlay) {
        this.ctx = ctx;
        this.overlay = overlay;
        this.canCreate = ctx.session().can(ErpModule.FINANCE, Action.CREATE);
        this.canUpdate = ctx.session().can(ErpModule.FINANCE, Action.UPDATE);
        flow.setLegendVisible(true);
        flow.setAnimated(false);
        flow.setPrefHeight(200);
        flow.setMinHeight(180);
        flow.setCategoryGap(26);
        flow.setBarGap(3);
        flow.getStyleClass().add("csme-flow-chart");

        expensesView = buildExpenses();
        budgetsView = buildBudgets();
        bankView = buildBank();
        agingView = buildAging();
        content.getChildren().setAll(expensesView);
        VBox.setVgrow(content, Priority.ALWAYS);
        tabs.valueProperty().addListener((o, a, t) -> switchTab(t));

        List<Node> actions = new ArrayList<>(List.of(Ui.spinner(busyProperty())));
        if (canCreate) {
            Button expense = Ui.primary("Nouvelle dépense", "plus");
            expense.setOnAction(e -> openExpense());
            actions.add(expense);
        }
        VBox chartCard = Ui.card(Ui.sectionTitle("Flux de trésorerie (6 derniers mois)"), flow);
        root = new VBox(16, Ui.pageHeader("Finances", "Trésorerie, dépenses, budgets, banque, créances et dettes", actions.toArray(Node[]::new)),
                Ui.errorBanner(errorProperty()), Kit.stats(treasury, receivables, payables, result), chartCard,
                Kit.toolbar(tabs.node()), content);
        root.getStyleClass().add("csme-page");
    }

    @Override
    public Node view() {
        return root;
    }

    @Override
    public void onShow() {
        execute(ctx.api()::financeOverview, this::showOverview);
        switchTab(tabs.value());
    }

    @Override
    public Optional<PrimaryAction> primaryAction() {
        return canCreate ? Optional.of(new PrimaryAction("Nouvelle dépense", "plus", this::openExpense)) : Optional.empty();
    }

    private void switchTab(Tab t) {
        Kit.SheetVm vm = new Kit.SheetVm();
        vm.errorProperty().addListener((o, a, m) -> errorProperty().set(m));
        switch (t == null ? Tab.EXPENSES : t) {
            case EXPENSES -> {
                content.getChildren().setAll(expensesView);
                vm.run(ctx.api()::expenses, expenses::setAll);
            }
            case BUDGETS -> {
                content.getChildren().setAll(budgetsView);
                vm.run(() -> ctx.api().budgets(LocalDate.now().getYear()), budgets::setAll);
            }
            case BANK -> {
                content.getChildren().setAll(bankView);
                vm.run(ctx.api()::bankAccounts, list -> {
                    BankAccountDto selected = bankPicker.getValue();
                    banks.setAll(list);
                    bankPicker.getItems().setAll(list);
                    if (selected != null) {
                        Kit.select(bankPicker, BankAccountDto::id, selected.id());
                    } else if (!list.isEmpty()) {
                        bankPicker.getSelectionModel().selectFirst();
                    }
                    loadTransactions();
                });
            }
            case RECEIVABLES, PAYABLES -> {
                content.getChildren().setAll(agingView);
                vm.run(() -> ctx.api().aging(t == Tab.RECEIVABLES ? "SALE" : "PURCHASE"), aging::setAll);
            }
        }
    }

    private void showOverview(FinanceOverview o) {
        BigDecimal total = o.cash().add(o.bank()).add(o.mobileMoney());
        treasury.set(Formats.money(total)).note("Caisse " + Formats.money(o.cash()) + " · Banque " + Formats.money(o.bank())
                + " · Mobile " + Formats.money(o.mobileMoney()), null);
        receivables.set(Formats.money(o.receivables()));
        payables.set(Formats.money(o.payables()));
        BigDecimal r = o.incomeThisMonth().subtract(o.expensesThisMonth());
        result.set(Formats.money(r)).note("Produits " + Formats.money(o.incomeThisMonth()) + " · Charges "
                + Formats.money(o.expensesThisMonth()), r.signum() >= 0 ? "success" : "danger");
        XYChart.Series<String, Number> in = new XYChart.Series<>();
        in.setName("Entrées");
        XYChart.Series<String, Number> out = new XYChart.Series<>();
        out.setName("Sorties");
        for (MonthAmount m : o.cashFlow()) {
            in.getData().add(new XYChart.Data<>(m.month(), m.inflow()));
            out.getData().add(new XYChart.Data<>(m.month(), m.outflow()));
        }
        flow.getData().setAll(List.of(in, out));
    }

    // ------------------------------------------------------------------ vues

    private Node buildExpenses() {
        TableView<ExpenseDto> table = Tables.table(Ui.emptyState("receipt", "Aucune dépense", "Enregistrez loyers, factures "
                + "d'électricité, carburant… Chaque dépense est payée depuis une caisse, un compte ou par mobile money, et comptabilisée.", null));
        table.getColumns().addAll(List.of(
                Tables.text("Date", e -> Formats.date(e.spentOn())),
                Tables.titled("Dépense", ExpenseDto::label, e -> e.number() + " · compte " + e.accountCode()),
                Tables.node("Catégorie", e -> Ui.badge(e.category(), "accent")),
                Tables.text("Fournisseur", e -> Kit.dash(e.supplierName())),
                Tables.text("Moyen", ExpenseDto::method),
                Tables.number("Montant", ExpenseDto::amount, Formats::money),
                Tables.text("Par", e -> Kit.dash(e.userEmail()))));
        table.setItems(expenses);
        return table;
    }

    private Node buildBudgets() {
        TableView<BudgetDto> table = Tables.table(Ui.emptyState("target", "Aucun budget", "Fixez un budget annuel par "
                + "catégorie de dépense : la consommation se met à jour à chaque dépense enregistrée.", null));
        table.getColumns().addAll(List.of(
                Tables.titled("Catégorie", BudgetDto::category, b -> "Année " + b.year()),
                Tables.number("Budget", BudgetDto::amount, Formats::money),
                Tables.number("Consommé", BudgetDto::spent, Formats::money),
                Tables.number("Disponible", BudgetDto::remaining, Formats::money),
                Tables.node("Consommation", b -> {
                    double ratio = b.amount().signum() == 0 ? 1 : b.spent().doubleValue() / b.amount().doubleValue();
                    ProgressBar bar = new ProgressBar(Math.min(1, ratio));
                    bar.setPrefWidth(140);
                    if (ratio > 1) {
                        bar.getStyleClass().add(atlantafx.base.theme.Styles.DANGER);
                    } else if (ratio > 0.8) {
                        bar.getStyleClass().add(atlantafx.base.theme.Styles.WARNING);
                    }
                    HBox box = new HBox(8, bar, Ui.caption(Math.round(ratio * 100) + " %"));
                    box.setAlignment(Pos.CENTER_LEFT);
                    return box;
                })));
        table.setItems(budgets);
        VBox.setVgrow(table, Priority.ALWAYS);
        VBox box = new VBox(10, table);
        if (canUpdate) {
            Button set = Ui.secondary("Définir un budget", "target");
            set.setOnAction(e -> openBudget());
            HBox bar = new HBox(Ui.spacer(), set);
            box.getChildren().addFirst(bar);
        }
        return box;
    }

    private Node buildBank() {
        bankTable.getColumns().addAll(List.of(
                Tables.text("Date", t -> Formats.date(t.occurredOn())),
                Tables.text("Libellé", BankTransactionDto::label),
                Tables.text("Référence", t -> Kit.dash(t.reference())),
                Tables.number("Montant", BankTransactionDto::amount, v -> (v.signum() > 0 ? "+" : "") + Formats.money(v)),
                Tables.node("Rapproché", t -> t.reconciled() ? Ui.badge("Pointé", "success") : Ui.badge("À pointer", "warning"))));
        bankTable.setItems(transactions);
        bankTable.getSelectionModel().setSelectionMode(javafx.scene.control.SelectionMode.MULTIPLE);
        VBox.setVgrow(bankTable, Priority.ALWAYS);
        bankPicker.setPrefWidth(260);
        bankPicker.setMaxWidth(260);
        bankPicker.valueProperty().addListener((o, a, b) -> loadTransactions());
        HBox bar = new HBox(8, bankPicker, Ui.spacer());
        bar.setAlignment(Pos.CENTER_LEFT);
        if (canUpdate) {
            Button add = Ui.secondary("Nouveau compte", "plus");
            add.setOnAction(e -> openBankAccount());
            bar.getChildren().add(add);
        }
        if (canCreate) {
            Button line = Ui.secondary("Mouvement du relevé", "file");
            line.setOnAction(e -> openBankLine());
            bar.getChildren().add(line);
        }
        if (ctx.session().can(ErpModule.FINANCE, Action.VALIDATE)) {
            Button reconcile = Ui.primary("Pointer la sélection", "check");
            reconcile.setOnAction(e -> reconcile());
            bar.getChildren().add(reconcile);
        }
        return new VBox(10, bar, Ui.caption("Sélectionnez les mouvements présents sur le relevé de la banque (Ctrl + clic) puis pointez-les."),
                bankTable);
    }

    private Node buildAging() {
        TableView<AgingLine> table = Tables.table(Ui.emptyState("check", "Rien en attente", "Aucune facture ouverte : tout est réglé.", null));
        table.getColumns().addAll(List.of(
                Tables.titled("Tiers", AgingLine::partnerName, a -> null),
                Tables.number("Non échu", AgingLine::notDue, Formats::money),
                Tables.number("1 – 30 j", AgingLine::days30, Formats::money),
                Tables.number("31 – 60 j", AgingLine::days60, Formats::money),
                Tables.number("61 – 90 j", AgingLine::days90, Formats::money),
                Tables.number("+ 90 j", AgingLine::over90, Formats::money),
                Tables.number("Total", AgingLine::total, Formats::money)));
        table.setItems(aging);
        return table;
    }

    private void loadTransactions() {
        BankAccountDto b = bankPicker.getValue();
        if (b == null) {
            transactions.clear();
            return;
        }
        Kit.SheetVm vm = new Kit.SheetVm();
        vm.run(() -> ctx.api().bankTransactions(b.id()), transactions::setAll);
    }

    // ------------------------------------------------------------------ saisies

    private void openExpense() {
        execute(() -> new Object[] {ctx.api().expenseCategories(), ctx.api().paymentMethods(),
                ctx.session().can(ErpModule.CASH, Action.VIEW) ? ctx.api().cashRegisters() : List.of(), ctx.api().bankAccounts(),
                ctx.session().can(ErpModule.SUPPLIERS, Action.VIEW) ? ctx.api().suppliers() : List.of()}, data -> {
            @SuppressWarnings("unchecked")
            List<ExpenseCategory> cats = (List<ExpenseCategory>) data[0];
            @SuppressWarnings("unchecked")
            List<PaymentMethodDto> methods = ((List<PaymentMethodDto>) data[1]).stream().filter(PaymentMethodDto::active).toList();
            @SuppressWarnings("unchecked")
            List<CashRegisterDto> registers = ((List<CashRegisterDto>) data[2]).stream().filter(r -> r.openSessionId() != null).toList();
            @SuppressWarnings("unchecked")
            List<BankAccountDto> accounts = (List<BankAccountDto>) data[3];
            @SuppressWarnings("unchecked")
            List<SupplierDto> suppliers = new ArrayList<>((List<SupplierDto>) data[4]);
            suppliers.addFirst(null);
            ComboBox<ExpenseCategory> category = Kit.picker(cats, c -> c.name() + "  ·  " + c.accountCode(), "Catégorie");
            TextField label = Kit.text(null, "Facture ENEO de novembre…");
            TextField amount = Kit.decimal(null, "0");
            ComboBox<PaymentMethodDto> method = Kit.picker(methods, PaymentMethodDto::name, "Moyen");
            methods.stream().filter(m -> m.kind().equals("CASH")).findFirst().ifPresent(m -> method.getSelectionModel().select(m));
            ComboBox<CashRegisterDto> register = Kit.picker(registers, CashRegisterDto::name, registers.isEmpty() ? "Aucune caisse ouverte" : "Caisse");
            if (registers.size() == 1) {
                register.getSelectionModel().selectFirst();
            }
            ComboBox<BankAccountDto> bank = Kit.picker(accounts, BankAccountDto::name, "Compte (facultatif)");
            ComboBox<SupplierDto> supplier = Kit.picker(suppliers, SupplierDto::name, "Aucun");
            var date = Kit.date(LocalDate.now());
            TextField reference = Kit.text(null, "N° de facture, de reçu…");
            Runnable sync = () -> {
                boolean cash = method.getValue() != null && method.getValue().kind().equals("CASH");
                register.setDisable(!cash);
                bank.setDisable(cash);
            };
            method.valueProperty().addListener((o, a, b) -> sync.run());
            sync.run();
            Ui.Form form = new Ui.Form()
                    .pair("category", "Catégorie", category, "spentOn", "Date", date)
                    .field("label", "Libellé", label)
                    .pair("amount", "Montant (" + Formats.currencySymbol() + ")", amount, "methodId", "Payé par", method)
                    .pair("cashRegisterId", "Caisse", register, "bankAccountId", "Compte bancaire", bank)
                    .pair("supplierId", "Fournisseur", supplier, "reference", "Pièce", reference);
            Kit.editor(overlay, "Nouvelle dépense", form, "Enregistrer la dépense", 640, () -> {
                PaymentMethodDto m = method.getValue();
                boolean cash = m != null && m.kind().equals("CASH");
                return ctx.api().recordExpense(new ExpenseRequest(date.getValue(), category.getValue() == null ? null : category.getValue().name(),
                        label.getText(), Kit.number(amount), m == null ? null : m.id(),
                        supplier.getValue() == null ? null : supplier.getValue().id(), reference.getText(),
                        cash && register.getValue() != null ? register.getValue().id() : null,
                        !cash && bank.getValue() != null ? bank.getValue().id() : null));
            }, e -> {
                overlay.success("Dépense " + e.number() + " enregistrée et comptabilisée.");
                tabs.select(Tab.EXPENSES);
                onShow();
            });
        });
    }

    private void openBudget() {
        execute(ctx.api()::expenseCategories, cats -> {
            ComboBox<ExpenseCategory> category = Kit.picker(cats, ExpenseCategory::name, "Catégorie");
            TextField amount = Kit.decimal(null, "0");
            TextField year = Kit.text(String.valueOf(LocalDate.now().getYear()));
            Ui.Form form = new Ui.Form().pair("category", "Catégorie", category, "year", "Année", year)
                    .field("amount", "Budget annuel (" + Formats.currencySymbol() + ")", amount);
            Kit.editor(overlay, "Budget", form, "Enregistrer", 540, () -> {
                int y;
                try {
                    y = Integer.parseInt(year.getText().strip());
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException("Année invalide.");
                }
                return ctx.api().saveBudget(new SaveBudgetRequest(y, category.getValue() == null ? null : category.getValue().name(),
                        Kit.number(amount)));
            }, list -> {
                budgets.setAll(list);
                overlay.success("Budget enregistré.");
            });
        });
    }

    private void openBankAccount() {
        TextField name = Kit.text(null, "Compte courant Afriland");
        TextField bank = Kit.text(null, "Afriland First Bank");
        TextField number = Kit.text(null, "N° de compte / RIB");
        TextField opening = Kit.decimal(null, "0");
        Ui.Form form = new Ui.Form().pair("name", "Nom", name, "bank", "Banque", bank)
                .pair("accountNumber", "Numéro", number, "openingBalance", "Solde initial (" + Formats.currencySymbol() + ")", opening);
        Kit.editor(overlay, "Nouveau compte bancaire", form, "Créer", 600, () -> ctx.api().createBankAccount(new SaveBankAccountRequest(
                name.getText(), bank.getText(), number.getText(), Kit.number(opening))), b -> {
            overlay.success("Compte « " + b.name() + " » créé.");
            switchTab(Tab.BANK);
        });
    }

    private void openBankLine() {
        BankAccountDto b = bankPicker.getValue();
        if (b == null) {
            overlay.error("Choisissez d'abord un compte bancaire.");
            return;
        }
        var date = Kit.date(LocalDate.now());
        TextField label = Kit.text(null, "Frais de tenue de compte, virement reçu…");
        TextField amount = Kit.decimal(null, "Négatif pour un débit");
        TextField reference = Kit.text(null, null);
        CheckBox debit = new CheckBox("C'est un débit (frais, prélèvement)");
        debit.setSelected(true);
        Ui.Form form = new Ui.Form().pair("occurredOn", "Date", date, "reference", "Référence", reference)
                .field("label", "Libellé", label)
                .pair("amount", "Montant (" + Formats.currencySymbol() + ")", amount, "debit", " ", debit);
        Kit.editor(overlay, "Mouvement · " + b.name(), form, "Enregistrer", 600, () -> {
            BigDecimal a = Kit.number(amount);
            if (a != null && debit.isSelected() && a.signum() > 0) {
                a = a.negate();
            }
            return ctx.api().addBankTransaction(b.id(), new BankTransactionRequest(date.getValue(), label.getText(), a, reference.getText()));
        }, t -> {
            overlay.success("Mouvement enregistré et comptabilisé.");
            switchTab(Tab.BANK);
        });
    }

    private void reconcile() {
        BankAccountDto b = bankPicker.getValue();
        List<UUID> ids = bankTable.getSelectionModel().getSelectedItems().stream().filter(t -> !t.reconciled())
                .map(BankTransactionDto::id).toList();
        if (b == null || ids.isEmpty()) {
            overlay.error("Sélectionnez les mouvements à pointer.");
            return;
        }
        execute(() -> ctx.api().reconcile(b.id(), ids), acc -> {
            overlay.success(ids.size() + " mouvement(s) pointé(s). Solde rapproché : " + Formats.money(acc.reconciledBalance()) + ".");
            switchTab(Tab.BANK);
        });
    }
}
