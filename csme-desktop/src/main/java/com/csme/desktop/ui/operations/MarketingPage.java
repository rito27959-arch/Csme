package com.csme.desktop.ui.operations;

import com.csme.desktop.AppContext;
import com.csme.desktop.ui.common.Formats;
import com.csme.desktop.ui.common.Kanban;
import com.csme.desktop.ui.common.Kit;
import com.csme.desktop.ui.common.Overlay;
import com.csme.desktop.ui.common.Page;
import com.csme.desktop.ui.common.Tables;
import com.csme.desktop.ui.common.Ui;
import com.csme.desktop.ui.common.ViewModel;
import com.csme.shared.dto.OperationsDtos.CampaignDto;
import com.csme.shared.dto.OperationsDtos.OpportunityDto;
import com.csme.shared.dto.OperationsDtos.SaveCampaignRequest;
import com.csme.shared.dto.OperationsDtos.SaveOpportunityRequest;
import com.csme.shared.dto.PartnerDtos.CustomerDto;
import com.csme.shared.dto.TradeDtos.SalespersonDto;
import com.csme.shared.security.Action;
import com.csme.shared.security.ErpModule;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** CRM et marketing : pipeline des opportunités (glisser-déposer entre étapes) et campagnes avec leur rendement. */
public final class MarketingPage extends ViewModel implements Page {

    private enum Tab { PIPELINE, CAMPAIGNS }

    static final Map<String, String> STAGES = new LinkedHashMap<>();
    static final Map<String, String> CHANNELS = Map.of("SMS", "SMS", "EMAIL", "E-mail", "SOCIAL", "Réseaux sociaux", "RADIO", "Radio",
            "TV", "Télévision", "FLYER", "Prospectus", "EVENT", "Événement", "OTHER", "Autre");
    static final Map<String, String> CAMPAIGN_STATUS = Map.of("PLANNED", "Prévue", "RUNNING", "En cours", "DONE", "Terminée",
            "CANCELLED", "Annulée");

    static {
        STAGES.put("NEW", "Nouvelles");
        STAGES.put("QUALIFIED", "Qualifiées");
        STAGES.put("PROPOSAL", "Proposition");
        STAGES.put("NEGOTIATION", "Négociation");
        STAGES.put("WON", "Gagnées");
        STAGES.put("LOST", "Perdues");
    }

    private final AppContext ctx;
    private final Overlay overlay;
    private final Kit.Segmented<Tab> tabs = new Kit.Segmented<>(t -> t == Tab.PIPELINE ? "Opportunités" : "Campagnes", Tab.values());
    private final Kit.Stat pipeline = new Kit.Stat("Pipeline en cours", "target", "orange");
    private final Kit.Stat weighted = new Kit.Stat("Affaires gagnées", "star", "green");
    private final Kit.Stat conversion = new Kit.Stat("Taux de transformation", "percent", "indigo");
    private final Kit.Stat campaignsStat = new Kit.Stat("Campagnes actives", "megaphone", "pink");
    private final List<OpportunityDto> opportunities = new ArrayList<>();
    private final ObservableList<CampaignDto> campaigns = FXCollections.observableArrayList();
    private final Kanban<OpportunityDto> board;
    private final StackPane content = new StackPane();
    private final Node campaignsView;
    private final VBox root;
    private final boolean crm;
    private final boolean marketing;

    public MarketingPage(AppContext ctx, Overlay overlay) {
        this.ctx = ctx;
        this.overlay = overlay;
        this.crm = ctx.session().can(ErpModule.CUSTOMERS, Action.VIEW);
        this.marketing = ctx.session().can(ErpModule.MARKETING, Action.VIEW);
        boolean canMove = ctx.session().can(ErpModule.CUSTOMERS, Action.UPDATE);
        board = new Kanban<>(List.copyOf(STAGES.keySet()), STAGES, OpportunityDto::stage, o -> o.id().toString(), this::card,
                canMove ? this::move : null, col -> {
                    BigDecimal sum = opportunities.stream().filter(o -> o.stage().equals(col)).map(OpportunityDto::amount)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
                    return sum.signum() == 0 ? null : Formats.money(sum);
                });
        campaignsView = buildCampaigns();
        Node boardNode = board.node();
        content.getChildren().setAll(crm ? boardNode : campaignsView);
        VBox.setVgrow(content, Priority.ALWAYS);
        tabs.valueProperty().addListener((o, a, t) -> content.getChildren().setAll(t == Tab.PIPELINE ? boardNode : campaignsView));
        if (!crm) {
            tabs.select(Tab.CAMPAIGNS);
        }

        List<Node> actions = new ArrayList<>(List.of(Ui.spinner(busyProperty())));
        if (marketing && ctx.session().can(ErpModule.MARKETING, Action.CREATE)) {
            Button c = Ui.secondary("Nouvelle campagne", "megaphone");
            c.setOnAction(e -> openCampaign(null));
            actions.add(c);
        }
        if (crm && ctx.session().can(ErpModule.CUSTOMERS, Action.CREATE)) {
            Button o = Ui.primary("Nouvelle opportunité", "plus");
            o.setOnAction(e -> openOpportunity(null));
            actions.add(o);
        }
        root = new VBox(16, Ui.pageHeader("Marketing et CRM", "Prospects, opportunités et campagnes", actions.toArray(Node[]::new)),
                Ui.errorBanner(errorProperty()), Kit.stats(pipeline, weighted, conversion, campaignsStat), Kit.toolbar(tabs.node(),
                Ui.spacer(), Ui.caption(crm ? "Glissez une carte d'une colonne à l'autre pour changer d'étape." : "")), content);
        root.getStyleClass().add("csme-page");
    }

    @Override
    public Node view() {
        return root;
    }

    @Override
    public void onShow() {
        execute(() -> new Object[] {crm ? ctx.api().opportunities() : List.of(), marketing ? ctx.api().campaigns() : List.of()}, data -> {
            @SuppressWarnings("unchecked")
            List<OpportunityDto> ops = (List<OpportunityDto>) data[0];
            @SuppressWarnings("unchecked")
            List<CampaignDto> cs = (List<CampaignDto>) data[1];
            opportunities.clear();
            opportunities.addAll(ops);
            board.setItems(ops);
            campaigns.setAll(cs);
            refreshStats();
        });
    }

    @Override
    public Optional<PrimaryAction> primaryAction() {
        return crm && ctx.session().can(ErpModule.CUSTOMERS, Action.CREATE)
                ? Optional.of(new PrimaryAction("Nouvelle opportunité", "plus", () -> openOpportunity(null))) : Optional.empty();
    }

    private void refreshStats() {
        List<OpportunityDto> open = opportunities.stream().filter(o -> !o.stage().equals("WON") && !o.stage().equals("LOST")).toList();
        BigDecimal openAmount = open.stream().map(OpportunityDto::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        pipeline.set(Formats.money(openAmount)).note(open.size() + " affaire(s) ouverte(s)", null);
        List<OpportunityDto> won = opportunities.stream().filter(o -> o.stage().equals("WON")).toList();
        weighted.set(Formats.money(won.stream().map(OpportunityDto::amount).reduce(BigDecimal.ZERO, BigDecimal::add)))
                .note(won.size() + " affaire(s) gagnée(s)", "success");
        long closed = opportunities.stream().filter(o -> o.stage().equals("WON") || o.stage().equals("LOST")).count();
        conversion.set(closed == 0 ? "—" : Math.round(won.size() * 100.0 / closed) + " %").note(closed + " affaire(s) conclue(s)", null);
        long running = campaigns.stream().filter(c -> c.status().equals("RUNNING")).count();
        campaignsStat.set(Formats.number(running)).note(campaigns.size() + " au total", null);
    }

    private Node card(OpportunityDto o) {
        Label title = new Label(o.title());
        title.getStyleClass().add("csme-cell-title");
        title.setWrapText(true);
        Label party = Ui.caption((o.customerId() != null ? "" : "Prospect · ") + o.party());
        Label amount = new Label(Formats.money(o.amount()));
        amount.getStyleClass().add("csme-semibold");
        HBox bottom = new HBox(6, amount, Ui.spacer());
        bottom.setAlignment(Pos.CENTER_LEFT);
        if (o.ownerName() != null) {
            bottom.getChildren().add(Ui.avatar(o.ownerName(), 20));
        }
        VBox card = new VBox(5, title, party, bottom);
        if (o.expectedClose() != null) {
            boolean late = o.expectedClose().isBefore(LocalDate.now()) && !o.stage().equals("WON") && !o.stage().equals("LOST");
            Label close = Ui.caption("Clôture prévue " + Formats.date(o.expectedClose()));
            if (late) {
                close.getStyleClass().add("csme-tone-danger");
            }
            card.getChildren().add(close);
        }
        if (o.lostReason() != null) {
            card.getChildren().add(Ui.caption("Perdue : " + o.lostReason()));
        }
        card.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2 && ctx.session().can(ErpModule.CUSTOMERS, Action.UPDATE)) {
                openOpportunity(o);
            }
        });
        return card;
    }

    private void move(OpportunityDto o, String stage) {
        if (stage.equals("LOST")) {
            TextField reason = Kit.text(null, "Prix, délai, concurrent…");
            Kit.editor(overlay, "Affaire perdue", new Ui.Form().field("lostReason", "Pourquoi ?", reason), "Confirmer", 480,
                    () -> ctx.api().moveOpportunity(o.id(), stage, reason.getText()), updated -> onShow());
            return;
        }
        execute(() -> ctx.api().moveOpportunity(o.id(), stage, null), updated -> {
            if (stage.equals("WON") && o.customerId() == null) {
                overlay.success("Affaire gagnée : « " + updated.party() + " » est désormais client.");
            }
            onShow();
        }, err -> {
            overlay.error(err.getMessage());
            onShow();
        });
    }

    private void openOpportunity(OpportunityDto existing) {
        execute(() -> new Object[] {ctx.api().customers(), ctx.api().salespeople(), marketing ? ctx.api().campaigns() : List.of()}, data -> {
            @SuppressWarnings("unchecked")
            List<CustomerDto> customers = new ArrayList<>(((List<CustomerDto>) data[0]).stream().filter(CustomerDto::active).toList());
            customers.addFirst(null);
            @SuppressWarnings("unchecked")
            List<SalespersonDto> people = new ArrayList<>((List<SalespersonDto>) data[1]);
            people.addFirst(null);
            @SuppressWarnings("unchecked")
            List<CampaignDto> cs = new ArrayList<>((List<CampaignDto>) data[2]);
            cs.addFirst(null);
            boolean isNew = existing == null;
            TextField title = Kit.text(isNew ? null : existing.title(), "Équipement du nouvel hôtel…");
            ComboBox<CustomerDto> customer = Kit.picker(customers, CustomerDto::name, "Prospect (pas encore client)");
            TextField prospect = Kit.text(isNew ? null : existing.prospectName(), "Nom du prospect");
            TextField contact = Kit.text(isNew ? null : existing.contact());
            TextField phone = Kit.text(isNew ? null : existing.phone());
            TextField email = Kit.text(isNew ? null : existing.email());
            TextField amount = Kit.decimal(isNew ? null : existing.amount(), "0");
            var close = Kit.date(isNew ? LocalDate.now().plusMonths(1) : existing.expectedClose());
            ComboBox<SalespersonDto> owner = Kit.picker(people, SalespersonDto::fullName, "Non attribuée");
            ComboBox<CampaignDto> campaign = Kit.picker(cs, CampaignDto::name, "Aucune");
            TextField source = Kit.text(isNew ? null : existing.source(), "Salon, recommandation, site…");
            var notes = Kit.area(isNew ? null : existing.notes(), 2);
            if (!isNew) {
                Kit.select(customer, CustomerDto::id, existing.customerId());
                Kit.select(owner, SalespersonDto::id, existing.ownerId());
                Kit.select(campaign, CampaignDto::id, existing.campaignId());
            } else {
                Kit.select(owner, SalespersonDto::id, ctx.session().user().id());
            }
            prospect.disableProperty().bind(customer.valueProperty().isNotNull());
            Ui.Form form = new Ui.Form().field("title", "Affaire", title)
                    .pair("customerId", "Client existant", customer, "prospectName", "ou prospect", prospect)
                    .pair("contact", "Contact", contact, "phone", "Téléphone", phone)
                    .pair("email", "Adresse électronique", email, "amount", "Montant estimé (" + Formats.currencySymbol() + ")", amount)
                    .pair("expectedClose", "Clôture prévue", close, "ownerId", "Responsable", owner)
                    .pair("campaignId", "Campagne d'origine", campaign, "source", "Source", source)
                    .field("notes", "Notes", notes);
            Kit.editor(overlay, isNew ? "Nouvelle opportunité" : existing.title(), form, isNew ? "Créer" : "Enregistrer", 680,
                    () -> ctx.api().saveOpportunity(isNew ? null : existing.id(), new SaveOpportunityRequest(title.getText(),
                            customer.getValue() == null ? null : customer.getValue().id(), prospect.getText(), contact.getText(),
                            phone.getText(), email.getText(), Kit.number(amount), close.getValue(),
                            owner.getValue() == null ? null : owner.getValue().id(), source.getText(),
                            campaign.getValue() == null ? null : campaign.getValue().id(), notes.getText())), o -> {
                        overlay.success("Opportunité enregistrée.");
                        onShow();
                    });
        });
    }

    // ------------------------------------------------------------------ campagnes

    private Node buildCampaigns() {
        TableView<CampaignDto> table = Tables.table(Ui.emptyState("megaphone", "Aucune campagne", "Planifiez vos actions (SMS, "
                + "réseaux sociaux, radio, salons) avec leur budget, puis rattachez-y les opportunités pour mesurer leur rendement.", null));
        table.getColumns().addAll(List.of(
                Tables.titled("Campagne", CampaignDto::name, c -> CHANNELS.get(c.channel()) + (c.audience() == null ? "" : " · " + c.audience())),
                Tables.text("Période", c -> Formats.date(c.startDate()) + (c.endDate() == null ? "" : " → " + Formats.date(c.endDate()))),
                Tables.number("Budget", CampaignDto::budget, Formats::money),
                Tables.number("Dépensé", CampaignDto::spent, Formats::money),
                Tables.number("Personnes touchées", c -> BigDecimal.valueOf(c.reach()), Formats::qty),
                Tables.number("Opportunités", c -> BigDecimal.valueOf(c.leads()), Formats::qty),
                Tables.number("CA gagné", CampaignDto::wonAmount, Formats::money),
                Tables.node("Statut", c -> Ui.badge(CAMPAIGN_STATUS.get(c.status()), switch (c.status()) {
                    case "RUNNING" -> "accent";
                    case "DONE" -> "success";
                    case "CANCELLED" -> "danger";
                    default -> "neutral";
                }))));
        if (ctx.session().can(ErpModule.MARKETING, Action.UPDATE)) {
            Tables.onDoubleClick(table, this::openCampaign);
        }
        table.setItems(campaigns);
        return table;
    }

    private void openCampaign(CampaignDto existing) {
        boolean isNew = existing == null;
        TextField name = Kit.text(isNew ? null : existing.name(), "Promo de fin d'année");
        ComboBox<String> channel = Kit.picker(List.of("SMS", "EMAIL", "SOCIAL", "RADIO", "TV", "FLYER", "EVENT", "OTHER"), CHANNELS::get, null);
        channel.getSelectionModel().select(isNew ? "SOCIAL" : existing.channel());
        ComboBox<String> status = Kit.picker(List.of("PLANNED", "RUNNING", "DONE", "CANCELLED"), CAMPAIGN_STATUS::get, null);
        status.getSelectionModel().select(isNew ? "PLANNED" : existing.status());
        var start = Kit.date(isNew ? LocalDate.now() : existing.startDate());
        var end = Kit.date(isNew ? LocalDate.now().plusWeeks(2) : existing.endDate());
        TextField budget = Kit.decimal(isNew ? null : existing.budget(), "0");
        TextField spent = Kit.decimal(isNew ? null : existing.spent(), "0");
        TextField audience = Kit.text(isNew ? null : existing.audience(), "Clients de Douala, 25-45 ans…");
        TextField reach = Kit.decimal(isNew ? null : BigDecimal.valueOf(existing.reach()), "0");
        var notes = Kit.area(isNew ? null : existing.notes(), 2);
        String cur = " (" + Formats.currencySymbol() + ")";
        Ui.Form form = new Ui.Form().field("name", "Nom", name)
                .pair("channel", "Canal", channel, "status", "Statut", status)
                .pair("startDate", "Début", start, "endDate", "Fin", end)
                .pair("budget", "Budget" + cur, budget, "spent", "Dépensé" + cur, spent)
                .pair("audience", "Cible", audience, "reach", "Personnes touchées", reach)
                .field("notes", "Notes", notes);
        Kit.editor(overlay, isNew ? "Nouvelle campagne" : existing.name(), form, isNew ? "Créer" : "Enregistrer", 660, () -> {
            BigDecimal r = Kit.number(reach);
            return ctx.api().saveCampaign(isNew ? null : existing.id(), new SaveCampaignRequest(name.getText(), channel.getValue(),
                    status.getValue(), start.getValue(), end.getValue(), Kit.number(budget), Kit.number(spent), audience.getText(),
                    r == null ? null : r.intValue(), notes.getText()));
        }, c -> {
            overlay.success("Campagne enregistrée.");
            tabs.select(Tab.CAMPAIGNS);
            onShow();
        });
    }
}
