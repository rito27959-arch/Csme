package com.csme.desktop.ui.common;

import java.util.function.Function;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;

/** Fabrique de colonnes de tableau typées. */
public final class Tables {

    private Tables() {
    }

    public static <S> TableView<S> table(String emptyText) {
        TableView<S> table = new TableView<>();
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        Label empty = new Label(emptyText);
        empty.getStyleClass().add("csme-empty");
        table.setPlaceholder(empty);
        return table;
    }

    /** Tableau dont l'état vide est une vue explicative avec action (et non une simple phrase). */
    public static <S> TableView<S> table(Node emptyState) {
        TableView<S> table = new TableView<>();
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        table.setPlaceholder(emptyState);
        return table;
    }

    /** Double-clic sur une ligne : ouvre l'élément (modification). */
    public static <S> void onDoubleClick(TableView<S> table, java.util.function.Consumer<S> action) {
        table.setRowFactory(t -> {
            javafx.scene.control.TableRow<S> row = new javafx.scene.control.TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()) {
                    action.accept(row.getItem());
                }
            });
            return row;
        });
    }

    /** Colonne d'actions étroite (menu « … »). */
    public static <S> TableColumn<S, S> menuColumn(java.util.function.Function<S, Node> render) {
        TableColumn<S, S> col = node("", render);
        col.setMinWidth(60);
        col.setPrefWidth(60);
        col.setMaxWidth(60);
        return col;
    }

    public static <S> TableColumn<S, String> text(String title, Function<S, String> value) {
        TableColumn<S, String> col = new TableColumn<>(title);
        col.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(value.apply(c.getValue())));
        return col;
    }

    public static <S> TableColumn<S, S> node(String title, Function<S, Node> render) {
        TableColumn<S, S> col = new TableColumn<>(title);
        col.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue()));
        col.setCellFactory(c -> new TableCell<>() {
            @Override
            protected void updateItem(S item, boolean empty) {
                super.updateItem(item, empty);
                setText(null);
                setGraphic(empty || item == null ? null : render.apply(item));
            }
        });
        col.setSortable(false);
        if (title.isEmpty()) {
            // Colonne d'actions : largeur fixe, elle ne prend pas l'espace des colonnes utiles.
            col.setMinWidth(64);
            col.setPrefWidth(110);
            col.setMaxWidth(150);
            col.setResizable(false);
        }
        return col;
    }

    /** Colonne numérique alignée à droite (montants, quantités), triable sur la valeur. */
    public static <S> TableColumn<S, S> number(String title, Function<S, java.math.BigDecimal> value,
                                               Function<java.math.BigDecimal, String> format) {
        TableColumn<S, S> col = new TableColumn<>(title);
        col.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue()));
        col.setComparator((a, b) -> {
            java.math.BigDecimal x = value.apply(a);
            java.math.BigDecimal y = value.apply(b);
            return x == null ? (y == null ? 0 : -1) : y == null ? 1 : x.compareTo(y);
        });
        col.setCellFactory(c -> new TableCell<>() {
            @Override
            protected void updateItem(S item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(null);
                setText(empty || item == null ? null : format.apply(value.apply(item)));
            }
        });
        col.getStyleClass().add("csme-num");
        col.setPrefWidth(110);
        return col;
    }

    /** Colonne principale : titre en gras et sous-titre discret (ex. nom et référence). */
    public static <S> TableColumn<S, S> titled(String title, Function<S, String> main, Function<S, String> sub) {
        TableColumn<S, S> col = node(title, item -> {
            Label m = new Label(main.apply(item));
            m.getStyleClass().add("csme-cell-title");
            String s = sub.apply(item);
            if (s == null || s.isBlank()) {
                return m;
            }
            Label d = new Label(s);
            d.getStyleClass().add("csme-cell-sub");
            javafx.scene.layout.VBox box = new javafx.scene.layout.VBox(1, m, d);
            box.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            return box;
        });
        col.setSortable(true);
        col.setPrefWidth(250);
        col.setMinWidth(160);
        col.setComparator((a, b) -> String.CASE_INSENSITIVE_ORDER.compare(main.apply(a), main.apply(b)));
        return col;
    }

    /** Largeurs d'une colonne (minimale, préférée) ; la politique de redimensionnement répartit le reste. */
    public static <S, T> TableColumn<S, T> width(TableColumn<S, T> col, double min, double pref) {
        col.setMinWidth(min);
        col.setPrefWidth(pref);
        return col;
    }
}
