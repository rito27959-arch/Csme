package com.csme.desktop.ui.common;

import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * Tableau en colonnes (pipeline commercial, tâches) avec glisser-déposer d'une colonne à l'autre,
 * à la manière des tableaux de Rappels ou de Freeform.
 */
public final class Kanban<T> {

    private final HBox root = new HBox(14);
    private final List<String> columns;
    private final Map<String, String> titles;
    private final Function<T, String> columnOf;
    private final Function<T, String> idOf;
    private final Function<T, Node> card;
    private final BiConsumer<T, String> onMove;
    private final Function<String, String> footer;
    private List<T> items = List.of();

    public Kanban(List<String> columns, Map<String, String> titles, Function<T, String> columnOf, Function<T, String> idOf,
                  Function<T, Node> card, BiConsumer<T, String> onMove, Function<String, String> footer) {
        this.columns = columns;
        this.titles = titles;
        this.columnOf = columnOf;
        this.idOf = idOf;
        this.card = card;
        this.onMove = onMove;
        this.footer = footer;
        root.setFillHeight(true);
    }

    public Node node() {
        ScrollPane scroll = new ScrollPane(root);
        scroll.setFitToHeight(true);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("csme-sheet-scroll");
        return scroll;
    }

    public void setItems(List<T> items) {
        this.items = List.copyOf(items);
        render();
    }

    private void render() {
        root.getChildren().clear();
        for (String col : columns) {
            List<T> inCol = items.stream().filter(i -> col.equals(columnOf.apply(i))).toList();
            Label title = new Label(titles.get(col));
            title.getStyleClass().add("csme-kanban-title");
            Label count = Ui.badge(String.valueOf(inCol.size()), "neutral");
            HBox head = new HBox(8, title, count, Ui.spacer());
            head.setAlignment(Pos.CENTER_LEFT);
            VBox cards = new VBox(8);
            for (T item : inCol) {
                Node c = card.apply(item);
                c.getStyleClass().add("csme-kanban-card");
                if (onMove != null) {
                    c.setOnDragDetected(e -> {
                        Dragboard db = c.startDragAndDrop(TransferMode.MOVE);
                        ClipboardContent content = new ClipboardContent();
                        content.putString(idOf.apply(item));
                        db.setContent(content);
                        db.setDragView(c.snapshot(null, null));
                        e.consume();
                    });
                }
                cards.getChildren().add(c);
            }
            ScrollPane scroll = new ScrollPane(cards);
            scroll.setFitToWidth(true);
            scroll.getStyleClass().add("csme-sheet-scroll");
            VBox.setVgrow(scroll, Priority.ALWAYS);
            VBox column = new VBox(10, head, scroll);
            String f = footer == null ? null : footer.apply(col);
            if (f != null) {
                column.getChildren().add(Ui.caption(f));
            }
            column.getStyleClass().add("csme-kanban-column");
            column.setMinWidth(230);
            column.setPrefWidth(250);
            HBox.setHgrow(column, Priority.ALWAYS);
            column.setMaxWidth(Double.MAX_VALUE);
            if (onMove != null) {
                column.setOnDragOver(e -> {
                    if (e.getDragboard().hasString()) {
                        e.acceptTransferModes(TransferMode.MOVE);
                        if (!column.getStyleClass().contains("csme-kanban-drop")) {
                            column.getStyleClass().add("csme-kanban-drop");
                        }
                    }
                    e.consume();
                });
                column.setOnDragExited(e -> column.getStyleClass().remove("csme-kanban-drop"));
                column.setOnDragDropped(e -> {
                    String id = e.getDragboard().getString();
                    items.stream().filter(i -> idOf.apply(i).equals(id)).findFirst().ifPresent(i -> {
                        if (!col.equals(columnOf.apply(i))) {
                            onMove.accept(i, col);
                        }
                    });
                    e.setDropCompleted(true);
                    e.consume();
                });
            }
            root.getChildren().add(column);
        }
    }
}
