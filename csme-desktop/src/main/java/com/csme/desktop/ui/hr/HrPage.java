package com.csme.desktop.ui.hr;

import com.csme.desktop.AppContext;
import com.csme.desktop.ui.common.Formats;
import com.csme.desktop.ui.common.Kit;
import com.csme.desktop.ui.common.Overlay;
import com.csme.desktop.ui.common.Page;
import com.csme.desktop.ui.common.Tables;
import com.csme.desktop.ui.common.Ui;
import com.csme.desktop.ui.common.ViewModel;
import com.csme.shared.dto.AgencyDtos.AgencyDto;
import com.csme.shared.dto.DepartmentDtos.DepartmentDto;
import com.csme.shared.dto.HrDtos.EmployeeDto;
import com.csme.shared.dto.HrDtos.HrOverview;
import com.csme.shared.dto.HrDtos.LeaveDto;
import com.csme.shared.dto.HrDtos.LeaveRequest;
import com.csme.shared.dto.HrDtos.PayrollRunDto;
import com.csme.shared.dto.HrDtos.PayrollSettingsDto;
import com.csme.shared.dto.HrDtos.PayslipAdjustment;
import com.csme.shared.dto.HrDtos.PayslipDto;
import com.csme.shared.dto.HrDtos.SaveEmployeeRequest;
import com.csme.shared.security.Action;
import com.csme.shared.security.ErpModule;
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
import javafx.collections.transformation.SortedList;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** Ressources humaines : dossiers et contrats, congés (demande et décision), paie mensuelle et paramètres de paie. */
public final class HrPage extends ViewModel implements Page {

    private enum Tab { EMPLOYEES, LEAVES, PAYROLL, SETTINGS }

    static final Map<String, String> CONTRACTS = Map.of("CDI", "CDI", "CDD", "CDD", "STAGE", "Stage", "CONSULTANT", "Consultant",
            "JOURNALIER", "Journalier");
    static final Map<String, String> LEAVES = Map.of("ANNUAL", "Congé annuel", "SICK", "Maladie", "MATERNITY", "Maternité",
            "PATERNITY", "Paternité", "UNPAID", "Sans solde", "OTHER", "Autre");

    private final AppContext ctx;
    private final Overlay overlay;
    private final Kit.Segmented<Tab> tabs = new Kit.Segmented<>(t -> switch (t) {
        case EMPLOYEES -> "Employés";
        case LEAVES -> "Congés";
        case PAYROLL -> "Paie";
        case SETTINGS -> "Paramètres de paie";
    }, Tab.values());
    private final Kit.Stat staff = new Kit.Stat("Employés actifs", "person", "teal");
    private final Kit.Stat away = new Kit.Stat("En congé aujourd'hui", "calendar", "blue");
    private final Kit.Stat pending = new Kit.Stat("Demandes à traiter", "clock", "orange");
    private final Kit.Stat payroll = new Kit.Stat("Masse salariale mensuelle", "wallet", "green");
    private final ObservableList<EmployeeDto> employees = FXCollections.observableArrayList();
    private final FilteredList<EmployeeDto> filtered = new FilteredList<>(employees);
    private final ObservableList<LeaveDto> leaves = FXCollections.observableArrayList();
    private final ObservableList<PayrollRunDto> runs = FXCollections.observableArrayList();
    private final TextField search = Ui.searchField("Nom, matricule, poste…", 260);
    private final StackPane content = new StackPane();
    private final VBox settingsBox = new VBox(12);
    private final Node employeesView;
    private final Node leavesView;
    private final Node payrollView;
    private final VBox root;
    private final boolean canCreate;
    private final boolean canUpdate;
    private final boolean canValidate;

    public HrPage(AppContext ctx, Overlay overlay) {
        this.ctx = ctx;
        this.overlay = overlay;
        this.canCreate = ctx.session().can(ErpModule.HR, Action.CREATE);
        this.canUpdate = ctx.session().can(ErpModule.HR, Action.UPDATE);
        this.canValidate = ctx.session().can(ErpModule.HR, Action.VALIDATE);
        employeesView = buildEmployees();
        leavesView = buildLeaves();
        payrollView = buildPayroll();
        content.getChildren().setAll(employeesView);
        VBox.setVgrow(content, Priority.ALWAYS);
        tabs.valueProperty().addListener((o, a, t) -> switchTab(t));
        search.textProperty().addListener((o, a, b) -> filtered.setPredicate(e -> Kit.matches(b, e.fullName(), e.matricule(),
                e.jobTitle(), e.departmentName())));

        List<Node> actions = new ArrayList<>(List.of(Ui.spinner(busyProperty())));
        if (canCreate) {
            Button leave = Ui.secondary("Demande de congé", "calendar");
            leave.setOnAction(e -> openLeave(null));
            Button add = Ui.primary("Nouvel employé", "person-plus");
            add.setOnAction(e -> openEmployee(null));
            actions.add(leave);
            actions.add(add);
        }
        root = new VBox(16, Ui.pageHeader("Ressources humaines", "Personnel, contrats, congés et paie", actions.toArray(Node[]::new)),
                Ui.errorBanner(errorProperty()), Kit.stats(staff, away, pending, payroll), Kit.toolbar(tabs.node(), Ui.spacer(), search),
                content);
        root.getStyleClass().add("csme-page");
    }

    @Override
    public Node view() {
        return root;
    }

    @Override
    public void onShow() {
        execute(ctx.api()::hrOverview, this::showOverview);
        switchTab(tabs.value());
    }

    @Override
    public Optional<PrimaryAction> primaryAction() {
        return canCreate ? Optional.of(new PrimaryAction("Nouvel employé", "person-plus", () -> openEmployee(null))) : Optional.empty();
    }

    @Override
    public void focusSearch() {
        search.requestFocus();
    }

    private void showOverview(HrOverview o) {
        staff.set(Formats.number(o.activeEmployees())).note(o.contractsEndingSoon() == 0 ? null
                : o.contractsEndingSoon() + " contrat(s) se terminent sous 30 jours", "warning");
        away.set(Formats.number(o.onLeaveToday()));
        pending.set(Formats.number(o.pendingLeaves())).note(o.pendingLeaves() == 0 ? "Rien en attente" : "À décider",
                o.pendingLeaves() == 0 ? "success" : "warning");
        payroll.set(Formats.money(o.monthlyPayroll())).note("Salaires de base et indemnités", null);
    }

    private void switchTab(Tab t) {
        Tab tab = t == null ? Tab.EMPLOYEES : t;
        search.setVisible(tab == Tab.EMPLOYEES);
        search.setManaged(tab == Tab.EMPLOYEES);
        Kit.SheetVm vm = new Kit.SheetVm();
        vm.errorProperty().addListener((o, a, m) -> errorProperty().set(m));
        switch (tab) {
            case EMPLOYEES -> {
                content.getChildren().setAll(employeesView);
                vm.run(ctx.api()::employees, employees::setAll);
            }
            case LEAVES -> {
                content.getChildren().setAll(leavesView);
                vm.run(ctx.api()::leaves, leaves::setAll);
            }
            case PAYROLL -> {
                content.getChildren().setAll(payrollView);
                vm.run(ctx.api()::payrollRuns, runs::setAll);
            }
            case SETTINGS -> {
                content.getChildren().setAll(settingsBox);
                vm.run(ctx.api()::payrollSettings, this::showSettings);
            }
        }
    }

    // ------------------------------------------------------------------ employés

    private Node buildEmployees() {
        TableView<EmployeeDto> table = Tables.table(Ui.emptyState("briefcase", "Aucun employé", "Créez les dossiers du personnel : "
                + "contrat, poste, département, salaire. Ils servent aux congés et à la paie.", null));
        table.getColumns().addAll(List.of(
                Tables.node("", e -> Ui.avatar(e.fullName(), 30)),
                Tables.titled("Employé", EmployeeDto::fullName, e -> e.matricule() + (e.jobTitle() == null ? "" : " · " + e.jobTitle())),
                Tables.width(Tables.text("Département", e -> Kit.dash(e.departmentName())), 120, 150),
                Tables.width(Tables.node("Contrat", e -> Ui.badge(CONTRACTS.get(e.contractType())
                        + (e.contractEnd() == null ? "" : " → " + Formats.date(e.contractEnd())), "accent")), 150, 160),
                Tables.width(Tables.text("Embauche", e -> Formats.date(e.hireDate())), 92, 95),
                Tables.number("Salaire de base", EmployeeDto::baseSalary, Formats::money),
                Tables.number("Congés (j)", EmployeeDto::leaveBalance, Formats::qty),
                Tables.node("Statut", e -> switch (e.status()) {
                    case "ACTIVE" -> Ui.badge("Actif", "success");
                    case "SUSPENDED" -> Ui.badge("Suspendu", "warning");
                    default -> Ui.badge("Sorti", "neutral");
                })));
        table.getColumns().getFirst().setMaxWidth(52);
        table.getColumns().getFirst().setMinWidth(52);
        if (canUpdate) {
            table.getColumns().add(Tables.menuColumn(e -> Ui.rowMenu(
                    Ui.menuItem("Modifier…", "edit", () -> openEmployee(e)),
                    Ui.menuItem("Demande de congé…", "calendar", () -> openLeave(e)),
                    new SeparatorMenuItem(),
                    Ui.menuItem(e.status().equals("ACTIVE") ? "Suspendre" : "Réactiver", "power", () -> setStatus(e,
                            e.status().equals("ACTIVE") ? "SUSPENDED" : "ACTIVE")),
                    Ui.menuItem("Enregistrer le départ…", "logout", () -> overlay.confirm("Départ de " + e.fullName() + " ?",
                            "L'employé ne sera plus inclus dans la paie à partir de maintenant. Son dossier reste consultable.",
                            "Enregistrer le départ", true, () -> setStatus(e, "LEFT"))))));
            Tables.onDoubleClick(table, this::openEmployee);
        }
        SortedList<EmployeeDto> sorted = new SortedList<>(filtered);
        sorted.comparatorProperty().bind(table.comparatorProperty());
        table.setItems(sorted);
        return table;
    }

    private void setStatus(EmployeeDto e, String status) {
        execute(() -> ctx.api().setEmployeeStatus(e.id(), status, null), updated -> {
            employees.replaceAll(x -> x.id().equals(updated.id()) ? updated : x);
            overlay.success("Statut mis à jour.");
        }, err -> overlay.error(err.getMessage()));
    }

    private void openEmployee(EmployeeDto existing) {
        execute(() -> new Object[] {ctx.session().can(ErpModule.DEPARTMENTS, Action.VIEW) ? ctx.api().departments() : List.of(),
                ctx.session().can(ErpModule.AGENCIES, Action.VIEW) ? ctx.api().agencies() : List.of()}, data -> {
            @SuppressWarnings("unchecked")
            List<DepartmentDto> deps = new ArrayList<>((List<DepartmentDto>) data[0]);
            deps.addFirst(null);
            @SuppressWarnings("unchecked")
            List<AgencyDto> ags = new ArrayList<>((List<AgencyDto>) data[1]);
            ags.addFirst(null);
            boolean isNew = existing == null;
            TextField first = Kit.text(isNew ? null : existing.firstName());
            TextField last = Kit.text(isNew ? null : existing.lastName());
            TextField matricule = Kit.text(isNew ? null : existing.matricule(), "Automatique (EMP-0001…)");
            TextField job = Kit.text(isNew ? null : existing.jobTitle(), "Comptable, vendeuse…");
            ComboBox<DepartmentDto> dep = Kit.picker(deps, DepartmentDto::name, "Aucun");
            ComboBox<AgencyDto> agency = Kit.picker(ags, AgencyDto::name, "Aucune");
            if (!isNew) {
                Kit.select(dep, DepartmentDto::id, existing.departmentId());
                Kit.select(agency, AgencyDto::id, existing.agencyId());
            }
            TextField phone = Kit.text(isNew ? null : existing.phone());
            TextField email = Kit.text(isNew ? null : existing.email());
            TextField address = Kit.text(isNew ? null : existing.address());
            var birth = Kit.date(isNew ? null : existing.birthDate());
            var hire = Kit.date(isNew ? LocalDate.now() : existing.hireDate());
            ComboBox<String> contract = Kit.picker(List.of("CDI", "CDD", "STAGE", "CONSULTANT", "JOURNALIER"), CONTRACTS::get, null);
            contract.getSelectionModel().select(isNew ? "CDI" : existing.contractType());
            var end = Kit.date(isNew ? null : existing.contractEnd());
            TextField salary = Kit.decimal(isNew ? null : existing.baseSalary(), "0");
            TextField allowances = Kit.decimal(isNew ? null : existing.allowances(), "Transport, logement…");
            String cur = " (" + Formats.currencySymbol() + ")";
            Ui.Form form = new Ui.Form()
                    .pair("firstName", "Prénom", first, "lastName", "Nom", last)
                    .pair("matricule", "Matricule", matricule, "jobTitle", "Poste", job)
                    .pair("departmentId", "Département", dep, "agencyId", "Agence", agency)
                    .pair("phone", "Téléphone", phone, "email", "Adresse électronique", email)
                    .pair("address", "Adresse", address, "birthDate", "Date de naissance", birth)
                    .pair("contractType", "Contrat", contract, "hireDate", "Date d'embauche", hire)
                    .pair("contractEnd", "Fin de contrat (CDD, stage)", end, "baseSalary", "Salaire de base" + cur, salary)
                    .field("allowances", "Indemnités mensuelles" + cur, allowances);
            Kit.editor(overlay, isNew ? "Nouvel employé" : "Dossier de " + existing.fullName(), form, isNew ? "Créer le dossier" : "Enregistrer",
                    680, () -> {
                        SaveEmployeeRequest r = new SaveEmployeeRequest(matricule.getText(), first.getText(), last.getText(), job.getText(),
                                dep.getValue() == null ? null : dep.getValue().id(), agency.getValue() == null ? null : agency.getValue().id(),
                                phone.getText(), email.getText(), address.getText(), birth.getValue(), hire.getValue(), contract.getValue(),
                                end.getValue(), Kit.number(salary), Kit.number(allowances));
                        return isNew ? ctx.api().createEmployee(r) : ctx.api().updateEmployee(existing.id(), r);
                    }, saved -> {
                        overlay.success("Dossier de " + saved.fullName() + " enregistré (" + saved.matricule() + ").");
                        tabs.select(Tab.EMPLOYEES);
                        onShow();
                    });
        });
    }

    // ------------------------------------------------------------------ congés

    private Node buildLeaves() {
        TableView<LeaveDto> table = Tables.table(Ui.emptyState("calendar", "Aucune demande", "Les demandes de congé apparaissent ici ; "
                + "un congé annuel approuvé est déduit du solde de l'employé.", null));
        table.getColumns().addAll(List.of(
                Tables.node("", l -> Ui.avatar(l.employeeName(), 28)),
                Tables.titled("Employé", LeaveDto::employeeName, l -> LEAVES.get(l.kind())),
                Tables.text("Du", l -> Formats.date(l.startDate())),
                Tables.text("Au", l -> Formats.date(l.endDate())),
                Tables.number("Jours ouvrés", LeaveDto::days, Formats::qty),
                Tables.text("Motif", l -> Kit.dash(l.reason())),
                Tables.node("Décision", l -> switch (l.status()) {
                    case "PENDING" -> Ui.badge("En attente", "warning");
                    case "APPROVED" -> Ui.badge("Approuvé", "success");
                    case "REJECTED" -> Ui.badge("Refusé", "danger");
                    default -> Ui.badge("Annulé", "neutral");
                })));
        table.getColumns().getFirst().setMaxWidth(50);
        table.getColumns().getFirst().setMinWidth(50);
        if (canValidate) {
            table.getColumns().add(Tables.menuColumn(l -> !"PENDING".equals(l.status()) ? new Label() : Ui.rowMenu(
                    Ui.menuItem("Approuver", "check", () -> decide(l, true, null)),
                    Ui.menuItem("Refuser…", "x", () -> refuse(l)))));
        }
        table.setItems(leaves);
        return table;
    }

    private void decide(LeaveDto l, boolean approved, String note) {
        execute(() -> ctx.api().decideLeave(l.id(), approved, note), updated -> {
            leaves.replaceAll(x -> x.id().equals(updated.id()) ? updated : x);
            overlay.success(approved ? "Congé approuvé." : "Demande refusée.");
            execute(ctx.api()::hrOverview, this::showOverview);
        }, err -> overlay.error(err.getMessage()));
    }

    private void refuse(LeaveDto l) {
        TextField note = Kit.text(null, "Motif du refus");
        Kit.editor(overlay, "Refuser la demande de " + l.employeeName(), new Ui.Form().field("note", "Motif", note), "Refuser", 520,
                () -> ctx.api().decideLeave(l.id(), false, note.getText()), updated -> {
                    leaves.replaceAll(x -> x.id().equals(updated.id()) ? updated : x);
                    overlay.success("Demande refusée.");
                });
    }

    private void openLeave(EmployeeDto preset) {
        execute(ctx.api()::employees, list -> {
            List<EmployeeDto> active = list.stream().filter(e -> e.status().equals("ACTIVE")).toList();
            ComboBox<EmployeeDto> who = Kit.picker(active, e -> e.fullName() + " · solde " + Formats.qty(e.leaveBalance()) + " j", "Employé");
            if (preset != null) {
                Kit.select(who, EmployeeDto::id, preset.id());
            }
            ComboBox<String> kind = Kit.picker(List.of("ANNUAL", "SICK", "MATERNITY", "PATERNITY", "UNPAID", "OTHER"), LEAVES::get, null);
            kind.getSelectionModel().select("ANNUAL");
            var start = Kit.date(LocalDate.now().plusDays(1));
            var end = Kit.date(LocalDate.now().plusDays(5));
            TextField reason = Kit.text(null, "Facultatif");
            Ui.Form form = new Ui.Form().pair("employeeId", "Employé", who, "kind", "Type", kind)
                    .pair("startDate", "Du", start, "endDate", "Au (inclus)", end)
                    .full(Ui.caption("Seuls les jours ouvrés (lundi à vendredi) sont décomptés."))
                    .field("reason", "Motif", reason);
            Kit.editor(overlay, "Demande de congé", form, "Envoyer la demande", 620, () -> ctx.api().requestLeave(new LeaveRequest(
                    who.getValue() == null ? null : who.getValue().id(), kind.getValue(), start.getValue(), end.getValue(), reason.getText())),
                    l -> {
                        overlay.success("Demande enregistrée : " + Formats.qty(l.days()) + " jour(s) ouvré(s).");
                        tabs.select(Tab.LEAVES);
                        onShow();
                    });
        });
    }

    // ------------------------------------------------------------------ paie

    private Node buildPayroll() {
        TableView<PayrollRunDto> table = Tables.table(Ui.emptyState("wallet", "Aucune paie", "Préparez la paie du mois : un bulletin "
                + "est calculé pour chaque employé actif avec vos taux de cotisation et d'impôt.", null));
        table.getColumns().addAll(List.of(
                Tables.titled("Période", r -> month(r.period()), r -> r.employees() + " bulletin(s)"),
                Tables.number("Brut", PayrollRunDto::grossTotal, Formats::money),
                Tables.number("Net à payer", PayrollRunDto::netTotal, Formats::money),
                Tables.number("Coût employeur", PayrollRunDto::employerTotal, Formats::money),
                Tables.node("État", r -> "DRAFT".equals(r.status()) ? Ui.badge("Brouillon", "warning") : Ui.badge("Validée", "success")),
                Tables.text("Validée par", r -> r.validatedBy() == null ? "—" : r.validatedBy() + " · " + Formats.date(r.validatedAt()))));
        Tables.onDoubleClick(table, r -> openRun(r.id()));
        table.setItems(runs);
        VBox.setVgrow(table, Priority.ALWAYS);
        VBox box = new VBox(10, table);
        if (canCreate) {
            Button generate = Ui.primary("Préparer la paie du mois", "sparkle");
            generate.setOnAction(e -> openGenerate());
            HBox bar = new HBox(Ui.caption("Double-cliquez une paie pour voir ses bulletins, ajouter primes et retenues, puis la valider."),
                    Ui.spacer(), generate);
            bar.setAlignment(Pos.CENTER_LEFT);
            box.getChildren().addFirst(bar);
        }
        return box;
    }

    private static String month(LocalDate d) {
        String m = d.getMonth().getDisplayName(TextStyle.FULL, Locale.FRANCE);
        return Character.toUpperCase(m.charAt(0)) + m.substring(1) + " " + d.getYear();
    }

    private void openGenerate() {
        List<LocalDate> months = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            months.add(LocalDate.now().withDayOfMonth(1).minusMonths(i));
        }
        ComboBox<LocalDate> period = Kit.picker(months, HrPage::month, null);
        period.getSelectionModel().selectFirst();
        Kit.editor(overlay, "Préparer la paie", new Ui.Form().field("period", "Mois", period), "Calculer les bulletins", 480,
                () -> ctx.api().generatePayroll(period.getValue()), run -> {
                    overlay.success("Paie de " + month(run.period()) + " calculée : " + run.employees() + " bulletin(s).");
                    switchTab(Tab.PAYROLL);
                    showRun(run);
                });
    }

    private void openRun(java.util.UUID id) {
        execute(() -> ctx.api().payrollRun(id), this::showRun);
    }

    private void showRun(PayrollRunDto run) {
        boolean draft = "DRAFT".equals(run.status());
        TableView<PayslipDto> table = Tables.table("Aucun bulletin.");
        table.getColumns().addAll(List.of(
                Tables.titled("Employé", PayslipDto::employeeName, p -> p.matricule() + (p.jobTitle() == null ? "" : " · " + p.jobTitle())),
                Tables.number("Base", PayslipDto::baseSalary, Formats::money),
                Tables.number("Indemnités", PayslipDto::allowances, Formats::money),
                Tables.number("Prime", PayslipDto::bonus, Formats::money),
                Tables.number("Brut", PayslipDto::gross, Formats::money),
                Tables.number("Cotisations", PayslipDto::employeeSocial, Formats::money),
                Tables.number("Impôt", PayslipDto::incomeTax, Formats::money),
                Tables.number("Retenues", PayslipDto::deductions, Formats::money),
                Tables.number("Net", PayslipDto::net, Formats::money)));
        if (draft && canUpdate) {
            Tables.onDoubleClick(table, p -> adjust(run, p));
        }
        table.getItems().setAll(run.payslips());
        table.setPrefHeight(360);
        Label totals = new Label("Brut " + Formats.money(run.grossTotal()) + " · Net à payer " + Formats.money(run.netTotal())
                + " · Coût employeur " + Formats.money(run.employerTotal()));
        totals.getStyleClass().add("csme-semibold");
        VBox content = new VBox(12, draft ? Ui.caption("Double-cliquez un bulletin pour ajouter une prime ou une retenue.")
                : Ui.caption("Paie validée le " + Formats.dateTime(run.validatedAt()) + " par " + run.validatedBy() + " : écriture de paie passée."),
                table, totals);
        Button close = new Button("Fermer");
        close.setCancelButton(true);
        close.setOnAction(e -> overlay.close());
        HBox bar = new HBox(8, Ui.spacer(), close);
        if (draft && canValidate) {
            Button validate = Ui.primary("Valider la paie", "check");
            validate.setOnAction(e -> overlay.confirm("Valider la paie de " + month(run.period()) + " ?", "Les bulletins sont figés, "
                    + "l'écriture de paie est passée en comptabilité et chaque employé acquiert ses jours de congé du mois.", "Valider", false,
                    () -> execute(() -> ctx.api().validatePayroll(run.id()), validated -> {
                        overlay.success("Paie validée et comptabilisée.");
                        switchTab(Tab.PAYROLL);
                    }, err -> overlay.error(err.getMessage()))));
            bar.getChildren().add(validate);
        }
        overlay.sheet("Paie · " + month(run.period()), content, 1000, (Node) bar);
    }

    private void adjust(PayrollRunDto run, PayslipDto p) {
        TextField bonus = Kit.decimal(p.bonus(), "0");
        TextField deductions = Kit.decimal(p.deductions(), "Avance, absence…");
        Ui.Form form = new Ui.Form().pair("bonus", "Prime (" + Formats.currencySymbol() + ")", bonus, "deductions",
                "Retenue (" + Formats.currencySymbol() + ")", deductions);
        Kit.editor(overlay, "Bulletin de " + p.employeeName(), form, "Recalculer", 540,
                () -> ctx.api().adjustPayslip(run.id(), p.id(), new PayslipAdjustment(Kit.number(bonus), Kit.number(deductions))),
                this::showRun);
    }

    // ------------------------------------------------------------------ paramètres

    private void showSettings(PayrollSettingsDto s) {
        TextField employee = Kit.decimal(s.employeeSocialRate(), "0");
        TextField employer = Kit.decimal(s.employerSocialRate(), "0");
        TextField tax = Kit.decimal(s.incomeTaxRate(), "0");
        TextField leave = Kit.decimal(s.annualLeaveDays(), "18");
        Kit.SheetVm vm = new Kit.SheetVm();
        Ui.Form form = new Ui.Form()
                .pair("employeeSocialRate", "Cotisations salariales (% du brut)", employee, "employerSocialRate",
                        "Charges patronales (% du brut)", employer)
                .pair("incomeTaxRate", "Impôt retenu (% du brut après cotisations)", tax, "annualLeaveDays", "Jours de congé acquis par an", leave);
        form.bindErrors(vm.fieldErrorsProperty());
        Button save = Ui.primary("Enregistrer", "check");
        save.disableProperty().bind(vm.busyProperty());
        save.setVisible(canUpdate);
        save.setOnAction(e -> vm.run(() -> ctx.api().savePayrollSettings(new PayrollSettingsDto(Kit.number(employee), Kit.number(employer),
                Kit.number(tax), Kit.number(leave))), saved -> overlay.success("Paramètres de paie enregistrés.")));
        VBox card = Ui.card(Ui.sectionTitle("Taux appliqués aux bulletins"),
                Ui.caption("CSME ERP n'impose aucun taux légal : renseignez ceux de votre pays et de votre convention collective. "
                        + "Ils s'appliquent aux paies préparées ensuite."), Ui.errorBanner(vm.errorProperty()), form.node(), new HBox(Ui.spacer(), save));
        card.setMaxWidth(820);
        settingsBox.getChildren().setAll(card);
    }
}
