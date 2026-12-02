package com.csme.server.application;

import static com.csme.server.application.PartnerService.company;
import static com.csme.server.application.PartnerService.with;

import com.csme.server.domain.error.BusinessRuleException;
import com.csme.server.domain.error.ConflictException;
import com.csme.server.domain.error.NotFoundException;
import com.csme.server.domain.rules.Checks;
import com.csme.shared.dto.HrDtos.EmployeeDto;
import com.csme.shared.dto.HrDtos.EmployeeStatusRequest;
import com.csme.shared.dto.HrDtos.HrOverview;
import com.csme.shared.dto.HrDtos.LeaveDecision;
import com.csme.shared.dto.HrDtos.LeaveDto;
import com.csme.shared.dto.HrDtos.LeaveRequest;
import com.csme.shared.dto.HrDtos.PayrollRunDto;
import com.csme.shared.dto.HrDtos.PayrollSettingsDto;
import com.csme.shared.dto.HrDtos.PayslipAdjustment;
import com.csme.shared.dto.HrDtos.PayslipDto;
import com.csme.shared.dto.HrDtos.SaveEmployeeRequest;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ressources humaines : dossiers des employés et contrats, congés (demande, décision, solde), paie mensuelle
 * (bulletins calculés avec des taux configurables, validation comptabilisée).
 */
@Service
@Transactional
public class HrService {

    private static final Set<String> CONTRACTS = Set.of("CDI", "CDD", "STAGE", "CONSULTANT", "JOURNALIER");
    private static final Set<String> STATUSES = Set.of("ACTIVE", "SUSPENDED", "LEFT");
    private static final Set<String> LEAVE_KINDS = Set.of("ANNUAL", "SICK", "MATERNITY", "PATERNITY", "UNPAID", "OTHER");
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private static final RowMapper<EmployeeDto> EMPLOYEE = (rs, i) -> new EmployeeDto(Rows.uuid(rs, "id"), rs.getString("matricule"),
            rs.getString("first_name"), rs.getString("last_name"), rs.getString("job_title"), Rows.uuid(rs, "department_id"),
            rs.getString("department_name"), Rows.uuid(rs, "agency_id"), rs.getString("agency_name"), rs.getString("phone"),
            rs.getString("email"), rs.getString("address"), Rows.date(rs, "birth_date"), Rows.date(rs, "hire_date"),
            rs.getString("contract_type"), Rows.date(rs, "contract_end"), Rows.money(rs, "base_salary"),
            Rows.money(rs, "allowances"), Rows.money(rs, "leave_balance"), rs.getString("status"), Rows.date(rs, "exit_date"));

    private static final String EMPLOYEE_SELECT = """
            select e.*, d.name as department_name, a.name as agency_name from employees e
            left join departments d on d.id = e.department_id left join agencies a on a.id = e.agency_id
            where e.company_id = :company""";

    private final NamedParameterJdbcTemplate jdbc;
    private final Sequences sequences;
    private final LedgerService ledger;
    private final AuditService audit;

    public HrService(NamedParameterJdbcTemplate jdbc, Sequences sequences, LedgerService ledger, AuditService audit) {
        this.jdbc = jdbc;
        this.sequences = sequences;
        this.ledger = ledger;
        this.audit = audit;
    }

    // ------------------------------------------------------------------------- employés

    @Transactional(readOnly = true)
    public List<EmployeeDto> employees() {
        return jdbc.query(EMPLOYEE_SELECT + " order by e.last_name, e.first_name", company(), EMPLOYEE);
    }

    @Transactional(readOnly = true)
    public EmployeeDto employee(UUID id) {
        return jdbc.query(EMPLOYEE_SELECT + " and e.id = :id", with(company(), "id", id), EMPLOYEE).stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Employé"));
    }

    public EmployeeDto createEmployee(SaveEmployeeRequest r) {
        validate(r);
        String matricule = PartnerService.upper(r.matricule());
        if (matricule == null) {
            do {
                matricule = sequences.format("EMP", 4);
            } while (matriculeTaken(matricule, null));
        } else if (matriculeTaken(matricule, null)) {
            throw new ConflictException("Le matricule " + matricule + " est déjà attribué.");
        }
        UUID id = UUID.randomUUID();
        Map<String, Object> p = params(id, matricule, r);
        jdbc.update("""
                insert into employees (id, company_id, matricule, first_name, last_name, job_title, department_id, agency_id, phone,
                                       email, address, birth_date, hire_date, contract_type, contract_end, base_salary, allowances)
                values (:id, :company, :matricule, :firstName, :lastName, :jobTitle, :department, :agency, :phone, :email, :address,
                        :birthDate, :hireDate, :contract, :contractEnd, :salary, :allowances)""", p);
        audit.success("EMPLOYEE_CREATED", "Employee", id, null, Map.of("matricule", matricule, "name", r.firstName() + " " + r.lastName()));
        return employee(id);
    }

    public EmployeeDto updateEmployee(UUID id, SaveEmployeeRequest r) {
        EmployeeDto before = employee(id);
        validate(r);
        String matricule = PartnerService.upper(r.matricule()) == null ? before.matricule() : PartnerService.upper(r.matricule());
        if (matriculeTaken(matricule, id)) {
            throw new ConflictException("Le matricule " + matricule + " est déjà attribué.");
        }
        jdbc.update("""
                update employees set matricule = :matricule, first_name = :firstName, last_name = :lastName, job_title = :jobTitle,
                       department_id = :department, agency_id = :agency, phone = :phone, email = :email, address = :address,
                       birth_date = :birthDate, hire_date = :hireDate, contract_type = :contract, contract_end = :contractEnd,
                       base_salary = :salary, allowances = :allowances, updated_at = now(), version = version + 1
                where id = :id and company_id = :company""", params(id, matricule, r));
        audit.success("EMPLOYEE_UPDATED", "Employee", id, Map.of("salary", before.baseSalary(), "job", String.valueOf(before.jobTitle())),
                Map.of("salary", r.baseSalary() == null ? BigDecimal.ZERO : r.baseSalary(), "job", String.valueOf(r.jobTitle())));
        return employee(id);
    }

    public EmployeeDto setStatus(UUID id, EmployeeStatusRequest r) {
        employee(id);
        Checks.start().rule(r != null && r.status() != null && STATUSES.contains(r.status()), "status", "Statut inconnu.")
                .throwIfInvalid();
        Map<String, Object> p = with(with(company(), "id", id), "status", r.status());
        p.put("exit", "LEFT".equals(r.status()) ? (r.exitDate() == null ? LocalDate.now() : r.exitDate()) : null);
        jdbc.update("update employees set status = :status, exit_date = :exit, updated_at = now() where id = :id and company_id = :company", p);
        audit.success("EMPLOYEE_UPDATED", "Employee", id, null, Map.of("status", r.status()));
        return employee(id);
    }

    private void validate(SaveEmployeeRequest r) {
        Checks c = Checks.start()
                .required("firstName", r == null ? null : r.firstName(), "Le prénom")
                .required("lastName", r == null ? null : r.lastName(), "Le nom")
                .maxLength("firstName", r == null ? null : r.firstName(), 80, "Le prénom")
                .maxLength("lastName", r == null ? null : r.lastName(), 80, "Le nom")
                .rule(r != null && r.hireDate() != null, "hireDate", "La date d'embauche est obligatoire.")
                .rule(r != null && r.contractType() != null && CONTRACTS.contains(r.contractType()), "contractType", "Type de contrat inconnu.")
                .rule(r == null || r.contractEnd() == null || r.hireDate() == null || r.contractEnd().isAfter(r.hireDate()),
                        "contractEnd", "La fin de contrat doit suivre l'embauche.")
                .rule(r == null || !"CDD".equals(r.contractType()) || r.contractEnd() != null, "contractEnd",
                        "Un CDD a une date de fin.")
                .rule(r == null || r.baseSalary() == null || r.baseSalary().signum() >= 0, "baseSalary", "Salaire invalide.")
                .rule(r == null || r.allowances() == null || r.allowances().signum() >= 0, "allowances", "Indemnités invalides.");
        if (r != null) {
            c.email("email", r.email()).maxLength("phone", r.phone(), 40, "Le téléphone").maxLength("jobTitle", r.jobTitle(), 120, "Le poste");
            if (r.departmentId() != null) {
                c.rule(exists("departments", r.departmentId()), "departmentId", "Département inconnu.");
            }
            if (r.agencyId() != null) {
                c.rule(exists("agencies", r.agencyId()), "agencyId", "Agence inconnue.");
            }
        }
        c.throwIfInvalid();
    }

    private boolean exists(String table, UUID id) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from " + table + " where id = :id and company_id = :company)",
                with(company(), "id", id), Boolean.class));
    }

    private boolean matriculeTaken(String matricule, UUID self) {
        Map<String, Object> p = with(company(), "m", matricule);
        p.put("self", self);
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from employees where company_id = :company and matricule = :m
                              and (cast(:self as uuid) is null or id <> :self))""", p, Boolean.class));
    }

    private Map<String, Object> params(UUID id, String matricule, SaveEmployeeRequest r) {
        Map<String, Object> p = with(with(company(), "id", id), "matricule", matricule);
        p.put("firstName", r.firstName().strip());
        p.put("lastName", r.lastName().strip());
        p.put("jobTitle", Checks.clean(r.jobTitle()));
        p.put("department", r.departmentId());
        p.put("agency", r.agencyId());
        p.put("phone", Checks.clean(r.phone()));
        p.put("email", Checks.normalizeEmail(Checks.clean(r.email())));
        p.put("address", Checks.clean(r.address()));
        p.put("birthDate", r.birthDate());
        p.put("hireDate", r.hireDate());
        p.put("contract", r.contractType());
        p.put("contractEnd", r.contractEnd());
        p.put("salary", r.baseSalary() == null ? BigDecimal.ZERO : r.baseSalary());
        p.put("allowances", r.allowances() == null ? BigDecimal.ZERO : r.allowances());
        return p;
    }

    // ------------------------------------------------------------------------- congés

    @Transactional(readOnly = true)
    public List<LeaveDto> leaves() {
        return jdbc.query("""
                select l.*, e.first_name || ' ' || e.last_name as employee_name from leave_requests l
                join employees e on e.id = l.employee_id where l.company_id = :company
                order by case l.status when 'PENDING' then 0 else 1 end, l.start_date desc limit 1000""", company(),
                (rs, i) -> new LeaveDto(Rows.uuid(rs, "id"), Rows.uuid(rs, "employee_id"), rs.getString("employee_name"),
                        rs.getString("kind"), Rows.date(rs, "start_date"), Rows.date(rs, "end_date"), Rows.money(rs, "days"),
                        rs.getString("reason"), rs.getString("status"), rs.getString("decided_by"), Rows.instant(rs, "decided_at"),
                        rs.getString("decision_note"), Rows.instant(rs, "created_at")));
    }

    public LeaveDto requestLeave(LeaveRequest r) {
        Checks.start()
                .rule(r != null && r.employeeId() != null, "employeeId", "Choisissez l'employé.")
                .rule(r != null && r.kind() != null && LEAVE_KINDS.contains(r.kind()), "kind", "Type de congé inconnu.")
                .rule(r != null && r.startDate() != null, "startDate", "Date de début obligatoire.")
                .rule(r != null && r.endDate() != null, "endDate", "Date de fin obligatoire.")
                .rule(r == null || r.startDate() == null || r.endDate() == null || !r.endDate().isBefore(r.startDate()), "endDate",
                        "La fin précède le début.")
                .maxLength("reason", r == null ? null : r.reason(), 500, "Le motif")
                .throwIfInvalid();
        EmployeeDto e = employee(r.employeeId());
        BigDecimal days = BigDecimal.valueOf(workingDays(r.startDate(), r.endDate()));
        if (days.signum() == 0) {
            throw new BusinessRuleException("NO_WORKING_DAY", "La période choisie ne contient aucun jour ouvré.");
        }
        Map<String, Object> p = with(with(company(), "employee", e.id()), "start", r.startDate());
        p.put("end", r.endDate());
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from leave_requests where employee_id = :employee and status in ('PENDING', 'APPROVED')
                              and start_date <= :end and end_date >= :start)""", p, Boolean.class))) {
            throw new BusinessRuleException("LEAVE_OVERLAP", "Une autre demande couvre déjà une partie de cette période.");
        }
        if ("ANNUAL".equals(r.kind()) && days.compareTo(e.leaveBalance()) > 0) {
            throw new BusinessRuleException("LEAVE_BALANCE", "Solde de congés insuffisant : " + e.leaveBalance().stripTrailingZeros()
                    .toPlainString() + " jour(s) disponible(s), " + days.toPlainString() + " demandé(s).");
        }
        UUID id = UUID.randomUUID();
        p.put("id", id);
        p.put("kind", r.kind());
        p.put("days", days);
        p.put("reason", Checks.clean(r.reason()));
        jdbc.update("""
                insert into leave_requests (id, company_id, employee_id, kind, start_date, end_date, days, reason)
                values (:id, :company, :employee, :kind, :start, :end, :days, :reason)""", p);
        audit.success("LEAVE_REQUESTED", "Employee", e.id(), null, Map.of("days", days, "kind", r.kind()));
        return leaves().stream().filter(l -> l.id().equals(id)).findFirst().orElseThrow();
    }

    public LeaveDto decideLeave(UUID id, LeaveDecision d) {
        LeaveDto leave = leaves().stream().filter(l -> l.id().equals(id)).findFirst().orElseThrow(() -> new NotFoundException("Demande de congé"));
        if (!"PENDING".equals(leave.status())) {
            throw new BusinessRuleException("ALREADY_DECIDED", "Cette demande a déjà été traitée.");
        }
        boolean approved = d != null && d.approved();
        Checks.start().rule(approved || (d != null && Checks.clean(d.note()) != null), "note", "Indiquez le motif du refus.")
                .throwIfInvalid();
        if (approved && "ANNUAL".equals(leave.kind())) {
            int n = jdbc.update("""
                    update employees set leave_balance = leave_balance - :days where id = :id and company_id = :company
                      and leave_balance >= :days""", with(with(company(), "id", leave.employeeId()), "days", leave.days()));
            if (n == 0) {
                throw new BusinessRuleException("LEAVE_BALANCE", "Solde de congés insuffisant pour approuver cette demande.");
            }
        }
        Map<String, Object> p = with(with(company(), "id", id), "status", approved ? "APPROVED" : "REJECTED");
        p.put("user", TreasuryService.actorEmail());
        p.put("note", d == null ? null : Checks.clean(d.note()));
        jdbc.update("""
                update leave_requests set status = :status, decided_by = :user, decided_at = now(), decision_note = :note
                where id = :id and company_id = :company""", p);
        audit.success("LEAVE_DECIDED", "Employee", leave.employeeId(), null, Map.of("approved", approved));
        return leaves().stream().filter(l -> l.id().equals(id)).findFirst().orElseThrow();
    }

    static int workingDays(LocalDate start, LocalDate end) {
        int n = 0;
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            if (d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY) {
                n++;
            }
        }
        return n;
    }

    // ------------------------------------------------------------------------- paie

    public PayrollSettingsDto settings() {
        jdbc.update("insert into payroll_settings (company_id) values (:company) on conflict do nothing", company());
        return jdbc.queryForObject("select * from payroll_settings where company_id = :company", company(), (rs, i) ->
                new PayrollSettingsDto(Rows.money(rs, "employee_social_rate"), Rows.money(rs, "employer_social_rate"),
                        Rows.money(rs, "income_tax_rate"), Rows.money(rs, "annual_leave_days")));
    }

    public PayrollSettingsDto saveSettings(PayrollSettingsDto r) {
        Checks.start()
                .rule(rate(r == null ? null : r.employeeSocialRate()), "employeeSocialRate", "Taux entre 0 et 100 %.")
                .rule(rate(r == null ? null : r.employerSocialRate()), "employerSocialRate", "Taux entre 0 et 100 %.")
                .rule(rate(r == null ? null : r.incomeTaxRate()), "incomeTaxRate", "Taux entre 0 et 100 %.")
                .rule(r != null && r.annualLeaveDays() != null && r.annualLeaveDays().signum() >= 0
                        && r.annualLeaveDays().compareTo(BigDecimal.valueOf(60)) <= 0, "annualLeaveDays", "Entre 0 et 60 jours.")
                .throwIfInvalid();
        settings();
        Map<String, Object> p = with(with(company(), "e", r.employeeSocialRate()), "r", r.employerSocialRate());
        p.put("t", r.incomeTaxRate());
        p.put("l", r.annualLeaveDays());
        jdbc.update("""
                update payroll_settings set employee_social_rate = :e, employer_social_rate = :r, income_tax_rate = :t,
                       annual_leave_days = :l where company_id = :company""", p);
        audit.success("PAYROLL_SETTINGS_UPDATED", "Company", null, null, Map.of("employee", r.employeeSocialRate(),
                "employer", r.employerSocialRate(), "tax", r.incomeTaxRate()));
        return settings();
    }

    private static boolean rate(BigDecimal v) {
        return v != null && v.signum() >= 0 && v.compareTo(HUNDRED) <= 0;
    }

    @Transactional(readOnly = true)
    public List<PayrollRunDto> runs() {
        return jdbc.queryForList("select id from payroll_runs where company_id = :company order by period desc", company(), UUID.class)
                .stream().map(id -> run(id, false)).toList();
    }

    @Transactional(readOnly = true)
    public PayrollRunDto run(UUID id, boolean withSlips) {
        Map<String, Object> p = with(company(), "id", id);
        List<PayslipDto> slips = !withSlips ? List.of() : jdbc.query("""
                select s.*, e.matricule, e.first_name || ' ' || e.last_name as name, e.job_title from payslips s
                join employees e on e.id = s.employee_id where s.run_id = :id and s.company_id = :company
                order by e.last_name, e.first_name""", p, (rs, i) -> new PayslipDto(Rows.uuid(rs, "id"), Rows.uuid(rs, "employee_id"),
                rs.getString("matricule"), rs.getString("name"), rs.getString("job_title"), Rows.money(rs, "base_salary"),
                Rows.money(rs, "allowances"), Rows.money(rs, "bonus"), Rows.money(rs, "deductions"), Rows.money(rs, "gross"),
                Rows.money(rs, "employee_social"), Rows.money(rs, "income_tax"), Rows.money(rs, "net"),
                Rows.money(rs, "employer_social")));
        return jdbc.query("""
                select r.*, (select count(*) from payslips s where s.run_id = r.id) as n from payroll_runs r
                where r.id = :id and r.company_id = :company""", p, (rs, i) -> new PayrollRunDto(Rows.uuid(rs, "id"),
                Rows.date(rs, "period"), rs.getString("status"), Rows.money(rs, "gross_total"), Rows.money(rs, "net_total"),
                Rows.money(rs, "employer_total"), rs.getInt("n"), Rows.instant(rs, "validated_at"), rs.getString("validated_by"),
                slips)).stream().findFirst().orElseThrow(() -> new NotFoundException("Paie"));
    }

    /** Prépare la paie du mois : un bulletin par employé actif embauché avant la fin du mois. */
    public PayrollRunDto generate(LocalDate month) {
        LocalDate period = (month == null ? LocalDate.now() : month).withDayOfMonth(1);
        Map<String, Object> p = with(company(), "period", period);
        if (Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from payroll_runs where company_id = :company and period = :period)",
                p, Boolean.class))) {
            throw new ConflictException("La paie de ce mois existe déjà.");
        }
        UUID id = UUID.randomUUID();
        p.put("id", id);
        jdbc.update("insert into payroll_runs (id, company_id, period) values (:id, :company, :period)", p);
        List<EmployeeDto> staff = employees().stream().filter(e -> "ACTIVE".equals(e.status()))
                .filter(e -> !e.hireDate().isAfter(period.plusMonths(1).minusDays(1))).toList();
        if (staff.isEmpty()) {
            throw new BusinessRuleException("NO_EMPLOYEE", "Aucun employé actif à payer pour ce mois.");
        }
        for (EmployeeDto e : staff) {
            Map<String, Object> q = with(with(company(), "run", id), "employee", e.id());
            q.put("base", e.baseSalary());
            q.put("allowances", e.allowances());
            jdbc.update("""
                    insert into payslips (id, company_id, run_id, employee_id, base_salary, allowances, gross, employee_social, income_tax,
                                          net, employer_social)
                    values (gen_random_uuid(), :company, :run, :employee, :base, :allowances, 0, 0, 0, 0, 0)""", q);
        }
        compute(id);
        audit.success("PAYROLL_GENERATED", "PayrollRun", id, null, Map.of("period", period.toString(), "employees", staff.size()));
        return run(id, true);
    }

    public PayrollRunDto adjust(UUID runId, UUID payslipId, PayslipAdjustment a) {
        requireDraft(runId);
        Checks.start()
                .rule(a != null && (a.bonus() == null || a.bonus().signum() >= 0), "bonus", "Prime invalide.")
                .rule(a != null && (a.deductions() == null || a.deductions().signum() >= 0), "deductions", "Retenue invalide.")
                .throwIfInvalid();
        Map<String, Object> p = with(with(company(), "id", payslipId), "run", runId);
        p.put("bonus", a.bonus() == null ? BigDecimal.ZERO : a.bonus());
        p.put("deductions", a.deductions() == null ? BigDecimal.ZERO : a.deductions());
        if (jdbc.update("update payslips set bonus = :bonus, deductions = :deductions where id = :id and run_id = :run and company_id = :company",
                p) == 0) {
            throw new NotFoundException("Bulletin");
        }
        compute(runId);
        PayrollRunDto run = run(runId, true);
        if (run.payslips().stream().anyMatch(s -> s.net().signum() < 0)) {
            throw new BusinessRuleException("NEGATIVE_NET", "Les retenues ne peuvent pas dépasser le salaire net.");
        }
        return run;
    }

    /** Validation : bulletins figés, écriture de paie, acquisition mensuelle des congés. */
    public PayrollRunDto validateRun(UUID runId) {
        requireDraft(runId);
        PayrollRunDto run = run(runId, true);
        BigDecimal gross = BigDecimal.ZERO;
        BigDecimal employeeSocial = BigDecimal.ZERO;
        BigDecimal tax = BigDecimal.ZERO;
        BigDecimal net = BigDecimal.ZERO;
        BigDecimal deductions = BigDecimal.ZERO;
        BigDecimal employer = BigDecimal.ZERO;
        for (PayslipDto s : run.payslips()) {
            gross = gross.add(s.gross());
            employeeSocial = employeeSocial.add(s.employeeSocial());
            tax = tax.add(s.incomeTax());
            net = net.add(s.net());
            deductions = deductions.add(s.deductions());
            employer = employer.add(s.employerSocial());
        }
        LocalDate end = run.period().plusMonths(1).minusDays(1);
        ledger.post("PA", end, "Paie " + run.period().getMonthValue() + "/" + run.period().getYear(), null, "PayrollRun", runId, List.of(
                LedgerService.Line.debit(LedgerService.SALARIES, gross, null),
                LedgerService.Line.debit(LedgerService.SOCIAL_CHARGES, employer, null),
                LedgerService.Line.credit(LedgerService.STAFF_PAYABLE, net, null),
                LedgerService.Line.credit("425", deductions, null),
                LedgerService.Line.credit(LedgerService.SOCIAL_SECURITY, employeeSocial.add(employer), null),
                LedgerService.Line.credit(LedgerService.TAX_WITHHELD, tax, null)));
        BigDecimal monthly = settings().annualLeaveDays().divide(BigDecimal.valueOf(12), 2, RoundingMode.HALF_UP);
        jdbc.update("""
                update employees set leave_balance = leave_balance + :monthly
                where company_id = :company and id in (select employee_id from payslips where run_id = :run)""",
                with(with(company(), "monthly", monthly), "run", runId));
        Map<String, Object> p = with(with(company(), "id", runId), "user", TreasuryService.actorEmail());
        jdbc.update("update payroll_runs set status = 'VALIDATED', validated_at = now(), validated_by = :user where id = :id and company_id = :company", p);
        audit.success("PAYROLL_VALIDATED", "PayrollRun", runId, null, Map.of("gross", gross, "net", net));
        return run(runId, true);
    }

    private void requireDraft(UUID runId) {
        PayrollRunDto run = run(runId, false);
        if (!"DRAFT".equals(run.status())) {
            throw new BusinessRuleException("PAYROLL_VALIDATED", "Cette paie est validée : elle ne peut plus être modifiée.");
        }
    }

    private void compute(UUID runId) {
        PayrollSettingsDto s = settings();
        Map<String, Object> p = with(with(company(), "run", runId), "e", s.employeeSocialRate());
        p.put("r", s.employerSocialRate());
        p.put("t", s.incomeTaxRate());
        jdbc.update("""
                update payslips set gross = base_salary + allowances + bonus,
                       employee_social = round((base_salary + allowances + bonus) * :e / 100, 2),
                       employer_social = round((base_salary + allowances + bonus) * :r / 100, 2)
                where run_id = :run and company_id = :company""", p);
        jdbc.update("""
                update payslips set income_tax = round((gross - employee_social) * :t / 100, 2)
                where run_id = :run and company_id = :company""", p);
        jdbc.update("""
                update payslips set net = gross - employee_social - income_tax - deductions where run_id = :run and company_id = :company""", p);
        jdbc.update("""
                update payroll_runs r set gross_total = t.g, net_total = t.n, employer_total = t.e
                from (select coalesce(sum(gross), 0) as g, coalesce(sum(net), 0) as n, coalesce(sum(gross + employer_social), 0) as e
                      from payslips where run_id = :run) t
                where r.id = :run and r.company_id = :company""", p);
    }

    @Transactional(readOnly = true)
    public HrOverview overview() {
        return jdbc.queryForObject("""
                select (select count(*) from employees where company_id = :company and status = 'ACTIVE') as active,
                       (select count(*) from leave_requests where company_id = :company and status = 'APPROVED'
                          and current_date between start_date and end_date) as on_leave,
                       (select count(*) from leave_requests where company_id = :company and status = 'PENDING') as pending,
                       (select count(*) from employees where company_id = :company and status = 'ACTIVE' and contract_end is not null
                          and contract_end <= current_date + 30) as ending,
                       (select coalesce(sum(base_salary + allowances), 0) from employees where company_id = :company and status = 'ACTIVE') as payroll
                """, company(), (rs, i) -> new HrOverview(rs.getLong("active"), rs.getLong("on_leave"), rs.getLong("pending"),
                rs.getLong("ending"), Rows.money(rs, "payroll")));
    }
}
