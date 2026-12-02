package com.csme.server.application;

import static com.csme.server.application.PartnerService.company;
import static com.csme.server.application.PartnerService.with;

import com.csme.server.domain.error.BusinessRuleException;
import com.csme.server.domain.error.ConflictException;
import com.csme.server.domain.error.NotFoundException;
import com.csme.server.domain.rules.Checks;
import com.csme.shared.dto.OperationsDtos.AssetDto;
import com.csme.shared.dto.OperationsDtos.AssetEventDto;
import com.csme.shared.dto.OperationsDtos.AssetEventRequest;
import com.csme.shared.dto.OperationsDtos.AssetStatusRequest;
import com.csme.shared.dto.OperationsDtos.CampaignDto;
import com.csme.shared.dto.OperationsDtos.OpportunityDto;
import com.csme.shared.dto.OperationsDtos.SaveAssetRequest;
import com.csme.shared.dto.OperationsDtos.SaveCampaignRequest;
import com.csme.shared.dto.OperationsDtos.SaveOpportunityRequest;
import com.csme.shared.dto.OperationsDtos.SaveTaskRequest;
import com.csme.shared.dto.OperationsDtos.StageRequest;
import com.csme.shared.dto.OperationsDtos.TaskDto;
import com.csme.shared.dto.PartnerDtos.SaveCustomerRequest;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Patrimoine (amortissement linéaire, maintenance), CRM (opportunités, conversion des prospects), campagnes, tâches. */
@Service
@Transactional
public class OperationsService {

    private static final Set<String> ASSET_CATEGORIES = Set.of("BUILDING", "VEHICLE", "EQUIPMENT", "IT", "FURNITURE", "LAND", "OTHER");
    private static final Set<String> ASSET_STATUSES = Set.of("IN_SERVICE", "MAINTENANCE", "DISPOSED");
    private static final Set<String> EVENT_KINDS = Set.of("MAINTENANCE", "REPAIR", "INCIDENT", "INSPECTION", "TRANSFER");
    private static final Set<String> STAGES = Set.of("NEW", "QUALIFIED", "PROPOSAL", "NEGOTIATION", "WON", "LOST");
    private static final Set<String> CHANNELS = Set.of("SMS", "EMAIL", "SOCIAL", "RADIO", "TV", "FLYER", "EVENT", "OTHER");
    private static final Set<String> CAMPAIGN_STATUSES = Set.of("PLANNED", "RUNNING", "DONE", "CANCELLED");
    private static final Set<String> TASK_STATUSES = Set.of("TODO", "IN_PROGRESS", "DONE");
    private static final Set<String> PRIORITIES = Set.of("LOW", "NORMAL", "HIGH", "URGENT");

    private final NamedParameterJdbcTemplate jdbc;
    private final Sequences sequences;
    private final PartnerService partners;
    private final AuditService audit;

    public OperationsService(NamedParameterJdbcTemplate jdbc, Sequences sequences, PartnerService partners, AuditService audit) {
        this.jdbc = jdbc;
        this.sequences = sequences;
        this.partners = partners;
        this.audit = audit;
    }

    // ========================================================================= patrimoine

    private static final RowMapper<AssetDto> ASSET = (rs, i) -> {
        BigDecimal cost = Rows.money(rs, "cost");
        int life = rs.getInt("useful_life_years");
        LocalDate acquired = Rows.date(rs, "acquired_on");
        LocalDate until = rs.getDate("disposed_on") != null ? Rows.date(rs, "disposed_on") : LocalDate.now();
        BigDecimal depreciation = depreciation(cost, life, acquired, until, rs.getString("category"));
        return new AssetDto(Rows.uuid(rs, "id"), rs.getString("code"), rs.getString("name"), rs.getString("category"), acquired, cost,
                life, depreciation, cost.subtract(depreciation), Rows.uuid(rs, "agency_id"), rs.getString("agency_name"),
                Rows.uuid(rs, "employee_id"), rs.getString("employee_name"), rs.getString("serial_number"), rs.getString("status"),
                Rows.date(rs, "disposed_on"), rs.getString("notes"), Rows.money(rs, "maintenance"));
    };

    /** Amortissement linéaire au prorata des mois écoulés ; les terrains ne s'amortissent pas. */
    static BigDecimal depreciation(BigDecimal cost, int lifeYears, LocalDate acquired, LocalDate until, String category) {
        if (lifeYears <= 0 || "LAND".equals(category) || acquired == null || until.isBefore(acquired)) {
            return BigDecimal.ZERO;
        }
        long months = ChronoUnit.MONTHS.between(acquired.withDayOfMonth(1), until.withDayOfMonth(1));
        BigDecimal ratio = BigDecimal.valueOf(Math.min(months, lifeYears * 12L)).divide(BigDecimal.valueOf(lifeYears * 12L), 6, RoundingMode.HALF_UP);
        return cost.multiply(ratio).setScale(2, RoundingMode.HALF_UP);
    }

    private static final String ASSET_SELECT = """
            select a.*, ag.name as agency_name, e.first_name || ' ' || e.last_name as employee_name,
                   coalesce((select sum(cost) from asset_events v where v.asset_id = a.id), 0) as maintenance
            from assets a left join agencies ag on ag.id = a.agency_id left join employees e on e.id = a.employee_id
            where a.company_id = :company""";

    @Transactional(readOnly = true)
    public List<AssetDto> assets() {
        return jdbc.query(ASSET_SELECT + " order by a.code", company(), ASSET);
    }

    private AssetDto asset(UUID id) {
        return jdbc.query(ASSET_SELECT + " and a.id = :id", with(company(), "id", id), ASSET).stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Bien"));
    }

    public AssetDto saveAsset(UUID id, SaveAssetRequest r) {
        Checks.start()
                .required("name", r == null ? null : r.name(), "La désignation")
                .maxLength("name", r == null ? null : r.name(), 200, "La désignation")
                .rule(r != null && r.category() != null && ASSET_CATEGORIES.contains(r.category()), "category", "Catégorie inconnue.")
                .rule(r != null && r.acquiredOn() != null, "acquiredOn", "La date d'acquisition est obligatoire.")
                .rule(r != null && r.cost() != null && r.cost().signum() >= 0, "cost", "Valeur d'acquisition invalide.")
                .rule(r == null || r.usefulLifeYears() == null || (r.usefulLifeYears() >= 0 && r.usefulLifeYears() <= 100),
                        "usefulLifeYears", "Durée d'utilisation entre 0 et 100 ans.")
                .maxLength("serialNumber", r == null ? null : r.serialNumber(), 120, "Le numéro de série")
                .maxLength("notes", r == null ? null : r.notes(), 1000, "Les notes")
                .throwIfInvalid();
        String code = PartnerService.upper(r.code());
        if (id != null) {
            asset(id);
        }
        if (code == null) {
            code = id == null ? sequences.format("IMMO", 4) : asset(id).code();
        }
        Map<String, Object> p = with(with(company(), "code", code), "self", id);
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from assets where company_id = :company and code = :code and (cast(:self as uuid) is null or id <> :self))""",
                p, Boolean.class))) {
            throw new ConflictException("Le code " + code + " est déjà utilisé.");
        }
        UUID assetId = id == null ? UUID.randomUUID() : id;
        p.put("id", assetId);
        p.put("name", r.name().strip());
        p.put("category", r.category());
        p.put("acquired", r.acquiredOn());
        p.put("cost", r.cost());
        p.put("life", r.usefulLifeYears() == null ? 5 : r.usefulLifeYears());
        p.put("agency", r.agencyId());
        p.put("employee", r.employeeId());
        p.put("serial", Checks.clean(r.serialNumber()));
        p.put("notes", Checks.clean(r.notes()));
        if (id == null) {
            jdbc.update("""
                    insert into assets (id, company_id, code, name, category, acquired_on, cost, useful_life_years, agency_id, employee_id,
                                        serial_number, notes)
                    values (:id, :company, :code, :name, :category, :acquired, :cost, :life, :agency, :employee, :serial, :notes)""", p);
        } else {
            jdbc.update("""
                    update assets set code = :code, name = :name, category = :category, acquired_on = :acquired, cost = :cost,
                           useful_life_years = :life, agency_id = :agency, employee_id = :employee, serial_number = :serial,
                           notes = :notes, updated_at = now(), version = version + 1
                    where id = :id and company_id = :company""", p);
        }
        audit.success(id == null ? "ASSET_CREATED" : "ASSET_UPDATED", "Asset", assetId, null, Map.of("code", code, "name", r.name().strip()));
        return asset(assetId);
    }

    public AssetDto setAssetStatus(UUID id, AssetStatusRequest r) {
        AssetDto a = asset(id);
        Checks.start().rule(r != null && r.status() != null && ASSET_STATUSES.contains(r.status()), "status", "Statut inconnu.").throwIfInvalid();
        if ("DISPOSED".equals(a.status())) {
            throw new BusinessRuleException("ASSET_DISPOSED", "Ce bien est sorti du patrimoine.");
        }
        Map<String, Object> p = with(with(company(), "id", id), "status", r.status());
        p.put("disposed", "DISPOSED".equals(r.status()) ? (r.date() == null ? LocalDate.now() : r.date()) : null);
        jdbc.update("update assets set status = :status, disposed_on = :disposed, updated_at = now() where id = :id and company_id = :company", p);
        audit.success("ASSET_UPDATED", "Asset", id, Map.of("status", a.status()), Map.of("status", r.status()));
        return asset(id);
    }

    @Transactional(readOnly = true)
    public List<AssetEventDto> assetEvents(UUID id) {
        return jdbc.query("select * from asset_events where asset_id = :id and company_id = :company order by occurred_on desc, created_at desc",
                with(company(), "id", id), (rs, i) -> new AssetEventDto(Rows.uuid(rs, "id"), rs.getString("kind"),
                        Rows.date(rs, "occurred_on"), Rows.money(rs, "cost"), rs.getString("note"), rs.getString("user_email")));
    }

    public List<AssetEventDto> addAssetEvent(UUID id, AssetEventRequest r) {
        asset(id);
        Checks.start()
                .rule(r != null && r.kind() != null && EVENT_KINDS.contains(r.kind()), "kind", "Type d'intervention inconnu.")
                .required("note", r == null ? null : r.note(), "La description")
                .maxLength("note", r == null ? null : r.note(), 500, "La description")
                .rule(r == null || r.cost() == null || r.cost().signum() >= 0, "cost", "Coût invalide.")
                .throwIfInvalid();
        Map<String, Object> p = with(with(company(), "asset", id), "kind", r.kind());
        p.put("date", r.occurredOn() == null ? LocalDate.now() : r.occurredOn());
        p.put("cost", r.cost() == null ? BigDecimal.ZERO : r.cost());
        p.put("note", r.note().strip());
        p.put("user", TreasuryService.actorEmail());
        jdbc.update("""
                insert into asset_events (id, company_id, asset_id, kind, occurred_on, cost, note, user_email)
                values (gen_random_uuid(), :company, :asset, :kind, :date, :cost, :note, :user)""", p);
        audit.success("ASSET_UPDATED", "Asset", id, null, Map.of("event", r.kind()));
        return assetEvents(id);
    }

    // ========================================================================= CRM

    private static final String OPPORTUNITY_SELECT = """
            select o.*, c.name as customer_name, u.full_name as owner_name, k.name as campaign_name from opportunities o
            left join customers c on c.id = o.customer_id left join users u on u.id = o.owner_id
            left join campaigns k on k.id = o.campaign_id where o.company_id = :company""";

    private static final RowMapper<OpportunityDto> OPPORTUNITY = (rs, i) -> new OpportunityDto(Rows.uuid(rs, "id"),
            rs.getString("title"), Rows.uuid(rs, "customer_id"), rs.getString("customer_name"), rs.getString("prospect_name"),
            rs.getString("contact"), rs.getString("phone"), rs.getString("email"), Rows.money(rs, "amount"), rs.getString("stage"),
            Rows.date(rs, "expected_close"), Rows.uuid(rs, "owner_id"), rs.getString("owner_name"), rs.getString("source"),
            Rows.uuid(rs, "campaign_id"), rs.getString("campaign_name"), rs.getString("notes"), rs.getString("lost_reason"),
            Rows.instant(rs, "created_at"), Rows.instant(rs, "updated_at"));

    @Transactional(readOnly = true)
    public List<OpportunityDto> opportunities() {
        return jdbc.query(OPPORTUNITY_SELECT + " order by o.updated_at desc", company(), OPPORTUNITY);
    }

    private OpportunityDto opportunity(UUID id) {
        return jdbc.query(OPPORTUNITY_SELECT + " and o.id = :id", with(company(), "id", id), OPPORTUNITY).stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Opportunité"));
    }

    public OpportunityDto saveOpportunity(UUID id, SaveOpportunityRequest r) {
        Checks c = Checks.start()
                .required("title", r == null ? null : r.title(), "L'intitulé")
                .maxLength("title", r == null ? null : r.title(), 200, "L'intitulé")
                .rule(r != null && (r.customerId() != null || Checks.clean(r.prospectName()) != null), "prospectName",
                        "Choisissez un client ou saisissez le nom du prospect.")
                .rule(r == null || r.amount() == null || r.amount().signum() >= 0, "amount", "Montant invalide.");
        if (r != null) {
            c.email("email", r.email()).maxLength("prospectName", r.prospectName(), 200, "Le nom")
                    .maxLength("notes", r.notes(), 1000, "Les notes");
        }
        c.throwIfInvalid();
        if (id != null) {
            opportunity(id);
        }
        UUID oppId = id == null ? UUID.randomUUID() : id;
        Map<String, Object> p = with(with(company(), "id", oppId), "title", r.title().strip());
        p.put("customer", r.customerId());
        p.put("prospect", r.customerId() == null ? Checks.clean(r.prospectName()) : null);
        p.put("contact", Checks.clean(r.contact()));
        p.put("phone", Checks.clean(r.phone()));
        p.put("email", Checks.normalizeEmail(Checks.clean(r.email())));
        p.put("amount", r.amount() == null ? BigDecimal.ZERO : r.amount());
        p.put("close", r.expectedClose());
        p.put("owner", r.ownerId());
        p.put("source", Checks.clean(r.source()));
        p.put("campaign", r.campaignId());
        p.put("notes", Checks.clean(r.notes()));
        if (id == null) {
            jdbc.update("""
                    insert into opportunities (id, company_id, title, customer_id, prospect_name, contact, phone, email, amount,
                                               expected_close, owner_id, source, campaign_id, notes)
                    values (:id, :company, :title, :customer, :prospect, :contact, :phone, :email, :amount, :close, :owner, :source,
                            :campaign, :notes)""", p);
        } else {
            jdbc.update("""
                    update opportunities set title = :title, customer_id = :customer, prospect_name = :prospect, contact = :contact,
                           phone = :phone, email = :email, amount = :amount, expected_close = :close, owner_id = :owner,
                           source = :source, campaign_id = :campaign, notes = :notes, updated_at = now(), version = version + 1
                    where id = :id and company_id = :company""", p);
        }
        audit.success(id == null ? "OPPORTUNITY_CREATED" : "OPPORTUNITY_UPDATED", "Opportunity", oppId, null,
                Map.of("title", r.title().strip()));
        return opportunity(oppId);
    }

    /** Changement d'étape. Gagnée : un prospect devient automatiquement client. */
    public OpportunityDto moveOpportunity(UUID id, StageRequest r) {
        OpportunityDto o = opportunity(id);
        Checks.start()
                .rule(r != null && r.stage() != null && STAGES.contains(r.stage()), "stage", "Étape inconnue.")
                .rule(r == null || !"LOST".equals(r.stage()) || Checks.clean(r.lostReason()) != null, "lostReason",
                        "Indiquez pourquoi l'affaire est perdue.")
                .throwIfInvalid();
        UUID customerId = o.customerId();
        if ("WON".equals(r.stage()) && customerId == null) {
            customerId = partners.createCustomer(new SaveCustomerRequest(null, o.prospectName(), "COMPANY", o.phone(), o.email(),
                    null, null, null, null, "Converti depuis l'opportunité « " + o.title() + " »")).id();
        }
        Map<String, Object> p = with(with(company(), "id", id), "stage", r.stage());
        p.put("customer", customerId);
        p.put("reason", "LOST".equals(r.stage()) ? Checks.clean(r.lostReason()) : null);
        jdbc.update("""
                update opportunities set stage = :stage, customer_id = :customer, lost_reason = :reason, updated_at = now(),
                       version = version + 1 where id = :id and company_id = :company""", p);
        audit.success("OPPORTUNITY_UPDATED", "Opportunity", id, Map.of("stage", o.stage()), Map.of("stage", r.stage()));
        return opportunity(id);
    }

    // ========================================================================= campagnes

    @Transactional(readOnly = true)
    public List<CampaignDto> campaigns() {
        return jdbc.query("""
                select k.*, (select count(*) from opportunities o where o.campaign_id = k.id) as leads,
                       (select count(*) from opportunities o where o.campaign_id = k.id and o.stage = 'WON') as won,
                       coalesce((select sum(amount) from opportunities o where o.campaign_id = k.id and o.stage = 'WON'), 0) as won_amount
                from campaigns k where k.company_id = :company order by k.start_date desc""", company(), (rs, i) -> new CampaignDto(
                Rows.uuid(rs, "id"), rs.getString("name"), rs.getString("channel"), rs.getString("status"), Rows.date(rs, "start_date"),
                Rows.date(rs, "end_date"), Rows.money(rs, "budget"), Rows.money(rs, "spent"), rs.getString("audience"),
                rs.getInt("reach"), rs.getString("notes"), rs.getLong("leads"), rs.getLong("won"), Rows.money(rs, "won_amount")));
    }

    public CampaignDto saveCampaign(UUID id, SaveCampaignRequest r) {
        Checks.start()
                .required("name", r == null ? null : r.name(), "Le nom")
                .maxLength("name", r == null ? null : r.name(), 200, "Le nom")
                .rule(r != null && r.channel() != null && CHANNELS.contains(r.channel()), "channel", "Canal inconnu.")
                .rule(r == null || r.status() == null || CAMPAIGN_STATUSES.contains(r.status()), "status", "Statut inconnu.")
                .rule(r != null && r.startDate() != null, "startDate", "La date de début est obligatoire.")
                .rule(r == null || r.endDate() == null || r.startDate() == null || !r.endDate().isBefore(r.startDate()), "endDate",
                        "La fin précède le début.")
                .rule(r == null || r.budget() == null || r.budget().signum() >= 0, "budget", "Budget invalide.")
                .rule(r == null || r.spent() == null || r.spent().signum() >= 0, "spent", "Dépense invalide.")
                .throwIfInvalid();
        UUID campaignId = id == null ? UUID.randomUUID() : id;
        Map<String, Object> p = with(with(company(), "id", campaignId), "name", r.name().strip());
        p.put("channel", r.channel());
        p.put("status", r.status() == null ? "PLANNED" : r.status());
        p.put("start", r.startDate());
        p.put("end", r.endDate());
        p.put("budget", r.budget() == null ? BigDecimal.ZERO : r.budget());
        p.put("spent", r.spent() == null ? BigDecimal.ZERO : r.spent());
        p.put("audience", Checks.clean(r.audience()));
        p.put("reach", r.reach() == null ? 0 : Math.max(0, r.reach()));
        p.put("notes", Checks.clean(r.notes()));
        int n = id == null ? jdbc.update("""
                insert into campaigns (id, company_id, name, channel, status, start_date, end_date, budget, spent, audience, reach, notes)
                values (:id, :company, :name, :channel, :status, :start, :end, :budget, :spent, :audience, :reach, :notes)""", p)
                : jdbc.update("""
                update campaigns set name = :name, channel = :channel, status = :status, start_date = :start, end_date = :end,
                       budget = :budget, spent = :spent, audience = :audience, reach = :reach, notes = :notes, updated_at = now(),
                       version = version + 1 where id = :id and company_id = :company""", p);
        if (n == 0) {
            throw new NotFoundException("Campagne");
        }
        audit.success(id == null ? "CAMPAIGN_CREATED" : "CAMPAIGN_UPDATED", "Campaign", campaignId, null, Map.of("name", r.name().strip()));
        return campaigns().stream().filter(k -> k.id().equals(campaignId)).findFirst().orElseThrow();
    }

    // ========================================================================= tâches

    private static final String TASK_SELECT = """
            select t.*, u.full_name as assignee_name from tasks t left join users u on u.id = t.assignee_id
            where t.company_id = :company""";

    private static final RowMapper<TaskDto> TASK = (rs, i) -> new TaskDto(Rows.uuid(rs, "id"), rs.getString("title"),
            rs.getString("description"), rs.getString("status"), rs.getString("priority"), Rows.uuid(rs, "assignee_id"),
            rs.getString("assignee_name"), Rows.date(rs, "due_date"), rs.getString("created_by"), Rows.instant(rs, "done_at"),
            Rows.instant(rs, "created_at"));

    @Transactional(readOnly = true)
    public List<TaskDto> tasks() {
        return jdbc.query(TASK_SELECT + """
                 order by case t.status when 'DONE' then 1 else 0 end,
                          case t.priority when 'URGENT' then 0 when 'HIGH' then 1 when 'NORMAL' then 2 else 3 end,
                          t.due_date nulls last, t.created_at desc limit 2000""", company(), TASK);
    }

    private TaskDto task(UUID id) {
        return jdbc.query(TASK_SELECT + " and t.id = :id", with(company(), "id", id), TASK).stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Tâche"));
    }

    public TaskDto saveTask(UUID id, SaveTaskRequest r) {
        Checks c = Checks.start()
                .required("title", r == null ? null : r.title(), "L'intitulé")
                .maxLength("title", r == null ? null : r.title(), 200, "L'intitulé")
                .maxLength("description", r == null ? null : r.description(), 2000, "La description")
                .rule(r == null || r.priority() == null || PRIORITIES.contains(r.priority()), "priority", "Priorité inconnue.");
        if (r != null && r.assigneeId() != null) {
            c.rule(Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from users where id = :id and company_id = :company)",
                    with(company(), "id", r.assigneeId()), Boolean.class)), "assigneeId", "Utilisateur inconnu.");
        }
        c.throwIfInvalid();
        UUID taskId = id == null ? UUID.randomUUID() : id;
        Map<String, Object> p = with(with(company(), "id", taskId), "title", r.title().strip());
        p.put("description", Checks.clean(r.description()));
        p.put("priority", r.priority() == null ? "NORMAL" : r.priority());
        p.put("assignee", r.assigneeId());
        p.put("due", r.dueDate());
        p.put("user", TreasuryService.actorEmail());
        int n = id == null ? jdbc.update("""
                insert into tasks (id, company_id, title, description, priority, assignee_id, due_date, created_by)
                values (:id, :company, :title, :description, :priority, :assignee, :due, :user)""", p)
                : jdbc.update("""
                update tasks set title = :title, description = :description, priority = :priority, assignee_id = :assignee,
                       due_date = :due, updated_at = now(), version = version + 1 where id = :id and company_id = :company""", p);
        if (n == 0) {
            throw new NotFoundException("Tâche");
        }
        audit.success(id == null ? "TASK_CREATED" : "TASK_UPDATED", "Task", taskId, null, Map.of("title", r.title().strip()));
        return task(taskId);
    }

    public TaskDto moveTask(UUID id, String status) {
        task(id);
        Checks.start().rule(status != null && TASK_STATUSES.contains(status), "status", "Statut inconnu.").throwIfInvalid();
        jdbc.update("""
                update tasks set status = :status, done_at = case when :status = 'DONE' then now() else null end, updated_at = now()
                where id = :id and company_id = :company""", with(with(company(), "id", id), "status", status));
        audit.success("TASK_UPDATED", "Task", id, null, Map.of("status", status));
        return task(id);
    }

    public void deleteTask(UUID id) {
        if (jdbc.update("delete from tasks where id = :id and company_id = :company", with(company(), "id", id)) == 0) {
            throw new NotFoundException("Tâche");
        }
        audit.success("TASK_DELETED", "Task", id, null, null);
    }
}
