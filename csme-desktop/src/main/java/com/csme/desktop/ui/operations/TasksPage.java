package com.csme.desktop.ui.operations;

import com.csme.desktop.AppContext;
import com.csme.desktop.ui.common.Formats;
import com.csme.desktop.ui.common.Kanban;
import com.csme.desktop.ui.common.Kit;
import com.csme.desktop.ui.common.Overlay;
import com.csme.desktop.ui.common.Page;
import com.csme.desktop.ui.common.Ui;
import com.csme.desktop.ui.common.ViewModel;
import com.csme.shared.dto.OperationsDtos.SaveTaskRequest;
import com.csme.shared.dto.OperationsDtos.TaskDto;
import com.csme.shared.dto.TradeDtos.SalespersonDto;
import com.csme.shared.security.Action;
import com.csme.shared.security.ErpModule;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** Productivité : tâches de l'équipe en colonnes « À faire / En cours / Terminé », priorités et échéances. */
public final class TasksPage extends ViewModel implements Page {

    private enum Filter { ALL, MINE }

    static final Map<String, String> COLUMNS = new LinkedHashMap<>();
    static final Map<String, String> PRIORITIES = Map.of("LOW", "Basse", "NORMAL", "Normale", "HIGH", "Haute", "URGENT", "Urgente");

    static {
        COLUMNS.put("TODO", "À faire");
        COLUMNS.put("IN_PROGRESS", "En cours");
        COLUMNS.put("DONE", "Terminé");
    }

    private final AppContext ctx;
    private final Overlay overlay;
    private final Kanban<TaskDto> board;
    private final Kit.Segmented<Filter> filter = new Kit.Segmented<>(f -> f == Filter.ALL ? "Toute l'équipe" : "Mes tâches", Filter.values());
    private final Kit.Stat open = new Kit.Stat("Tâches ouvertes", "tasks", "purple");
    private final Kit.Stat late = new Kit.Stat("En retard", "clock", "red");
    private final Kit.Stat urgent = new Kit.Stat("Urgentes", "activity", "orange");
    private final Kit.Stat done = new Kit.Stat("Terminées cette semaine", "check", "green");
    private final VBox root;
    private List<TaskDto> all = List.of();

    public TasksPage(AppContext ctx, Overlay overlay) {
        this.ctx = ctx;
        this.overlay = overlay;
        boolean canMove = ctx.session().can(ErpModule.PRODUCTIVITY, Action.UPDATE);
        board = new Kanban<>(List.copyOf(COLUMNS.keySet()), COLUMNS, TaskDto::status, t -> t.id().toString(), this::card,
                canMove ? this::move : null, null);
        filter.valueProperty().addListener((o, a, b) -> render());
        Node boardNode = board.node();
        VBox.setVgrow(boardNode, Priority.ALWAYS);
        List<Node> actions = new ArrayList<>(List.of(Ui.spinner(busyProperty())));
        if (ctx.session().can(ErpModule.PRODUCTIVITY, Action.CREATE)) {
            Button add = Ui.primary("Nouvelle tâche", "plus");
            add.setOnAction(e -> openTask(null));
            actions.add(add);
        }
        root = new VBox(16, Ui.pageHeader("Productivité", "Tâches de l'équipe, priorités et échéances", actions.toArray(Node[]::new)),
                Ui.errorBanner(errorProperty()), Kit.stats(open, late, urgent, done), Kit.toolbar(filter.node(), Ui.spacer(),
                Ui.caption("Glissez une tâche pour changer son état · double-clic pour la modifier")), boardNode);
        root.getStyleClass().add("csme-page");
    }

    @Override
    public Node view() {
        return root;
    }

    @Override
    public void onShow() {
        execute(ctx.api()::tasks, list -> {
            all = list;
            render();
        });
    }

    @Override
    public Optional<PrimaryAction> primaryAction() {
        return ctx.session().can(ErpModule.PRODUCTIVITY, Action.CREATE)
                ? Optional.of(new PrimaryAction("Nouvelle tâche", "plus", () -> openTask(null))) : Optional.empty();
    }

    private void render() {
        boolean mine = filter.value() == Filter.MINE;
        List<TaskDto> shown = all.stream().filter(t -> !mine || ctx.session().user().id().equals(t.assigneeId())).toList();
        board.setItems(shown);
        LocalDate today = LocalDate.now();
        open.set(Formats.number(shown.stream().filter(t -> !t.status().equals("DONE")).count()));
        long lateCount = shown.stream().filter(t -> !t.status().equals("DONE") && t.dueDate() != null && t.dueDate().isBefore(today)).count();
        late.set(Formats.number(lateCount)).note(lateCount == 0 ? "Tout est à l'heure" : "Échéance dépassée", lateCount == 0 ? "success" : "danger");
        urgent.set(Formats.number(shown.stream().filter(t -> !t.status().equals("DONE") && t.priority().equals("URGENT")).count()));
        done.set(Formats.number(shown.stream().filter(t -> t.doneAt() != null
                && t.doneAt().isAfter(java.time.Instant.now().minus(java.time.Duration.ofDays(7)))).count()));
    }

    private Node card(TaskDto t) {
        Label title = new Label(t.title());
        title.getStyleClass().add("csme-cell-title");
        title.setWrapText(true);
        if (t.status().equals("DONE")) {
            title.setStyle("-fx-strikethrough: true; -fx-opacity: 0.6;");
        }
        Label priority = Ui.badge(PRIORITIES.get(t.priority()), switch (t.priority()) {
            case "URGENT" -> "danger";
            case "HIGH" -> "warning";
            case "LOW" -> "neutral";
            default -> "accent";
        });
        HBox meta = new HBox(6, priority, Ui.spacer());
        meta.setAlignment(Pos.CENTER_LEFT);
        if (t.dueDate() != null) {
            Label due = Ui.caption(Formats.date(t.dueDate()));
            if (!t.status().equals("DONE") && t.dueDate().isBefore(LocalDate.now())) {
                due.getStyleClass().add("csme-tone-danger");
            }
            meta.getChildren().add(due);
        }
        if (t.assigneeName() != null) {
            meta.getChildren().add(Ui.avatar(t.assigneeName(), 20));
        }
        VBox card = new VBox(6, title);
        if (t.description() != null) {
            Label d = Ui.caption(t.description());
            d.setWrapText(true);
            d.setMaxHeight(36);
            card.getChildren().add(d);
        }
        card.getChildren().add(meta);
        card.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2 && ctx.session().can(ErpModule.PRODUCTIVITY, Action.UPDATE)) {
                openTask(t);
            }
        });
        return card;
    }

    private void move(TaskDto t, String status) {
        execute(() -> ctx.api().moveTask(t.id(), status), updated -> onShow(), err -> overlay.error(err.getMessage()));
    }

    private void openTask(TaskDto existing) {
        execute(() -> ctx.session().can(ErpModule.SALES, Action.VIEW) ? ctx.api().salespeople() : List.<SalespersonDto>of(), people -> {
            List<SalespersonDto> list = new ArrayList<>(people);
            list.addFirst(null);
            boolean isNew = existing == null;
            var title = Kit.text(isNew ? null : existing.title(), "Relancer les impayés de novembre…");
            var description = Kit.area(isNew ? null : existing.description(), 3);
            ComboBox<String> priority = Kit.picker(List.of("LOW", "NORMAL", "HIGH", "URGENT"), PRIORITIES::get, null);
            priority.getSelectionModel().select(isNew ? "NORMAL" : existing.priority());
            ComboBox<SalespersonDto> assignee = Kit.picker(list, SalespersonDto::fullName, "Non attribuée");
            Kit.select(assignee, SalespersonDto::id, isNew ? ctx.session().user().id() : existing.assigneeId());
            var due = Kit.date(isNew ? LocalDate.now().plusDays(3) : existing.dueDate());
            Ui.Form form = new Ui.Form().field("title", "Tâche", title).field("description", "Détails", description)
                    .pair("priority", "Priorité", priority, "dueDate", "Échéance", due)
                    .field("assigneeId", "Responsable", assignee);
            Kit.editor(overlay, isNew ? "Nouvelle tâche" : "Modifier la tâche", form, isNew ? "Créer" : "Enregistrer", 600,
                    () -> ctx.api().saveTask(isNew ? null : existing.id(), new SaveTaskRequest(title.getText(), description.getText(),
                            priority.getValue(), assignee.getValue() == null ? null : assignee.getValue().id(), due.getValue())), t -> {
                        overlay.success("Tâche enregistrée.");
                        onShow();
                    });
        });
    }
}
