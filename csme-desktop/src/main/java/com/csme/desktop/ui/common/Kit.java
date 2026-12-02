package com.csme.desktop.ui.common;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.Function;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

/**
 * Briques des écrans métier : cartes d'indicateurs, contrôle segmenté, listes de choix, champs numériques
 * et feuilles d'édition. Elles donnent à tous les modules la même allure et le même comportement.
 */
public final class Kit {

    private Kit() {
    }

    // ------------------------------------------------------------------ indicateurs

    /** Carte d'indicateur : tuile colorée, valeur en grand, libellé et précision facultative. */
    public static final class Stat {
        private final Label value = new Label("—");
        private final Label note = new Label();
        private final VBox node;

        public Stat(String label, String icon, String tint) {
            Label l = new Label(label);
            l.getStyleClass().add("csme-kpi-label");
            HBox head = new HBox(8, Ui.tile(icon, tint, 22), l);
            head.setAlignment(Pos.CENTER_LEFT);
            value.getStyleClass().add("csme-stat-value");
            note.getStyleClass().add("csme-stat-note");
            note.managedProperty().bind(note.visibleProperty());
            note.setVisible(false);
            node = new VBox(8, head, value, note);
            node.getStyleClass().addAll("csme-card", "csme-stat");
            node.setMinWidth(0);
            node.setPrefWidth(0); // cartes de largeur égale, quelle que soit la longueur du texte
            HBox.setHgrow(node, Priority.ALWAYS);
            node.setMaxWidth(Double.MAX_VALUE);
        }

        public Stat set(String text) {
            value.setText(text);
            return this;
        }

        public Stat note(String text, String tone) {
            note.setText(text);
            note.setVisible(text != null && !text.isBlank());
            note.getStyleClass().removeIf(c -> c.startsWith("csme-tone-"));
            if (tone != null) {
                note.getStyleClass().add("csme-tone-" + tone);
            }
            return this;
        }

        public VBox node() {
            return node;
        }
    }

    public static HBox stats(Stat... stats) {
        HBox row = new HBox(14);
        for (Stat s : stats) {
            row.getChildren().add(s.node());
        }
        return row;
    }

    // ------------------------------------------------------------------ contrôle segmenté

    /** Contrôle segmenté façon macOS / iOS. La valeur sélectionnée est toujours définie. */
    public static final class Segmented<T> {
        private final HBox node = new HBox();
        private final ObjectProperty<T> value = new SimpleObjectProperty<>();

        @SafeVarargs
        public Segmented(Function<T, String> label, T... options) {
            ToggleGroup group = new ToggleGroup();
            node.getStyleClass().add("csme-segmented");
            node.setMaxWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
            node.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
            node.setAlignment(Pos.CENTER_LEFT);
            for (T option : options) {
                ToggleButton b = new ToggleButton(label.apply(option));
                b.setUserData(option);
                b.setToggleGroup(group);
                b.getStyleClass().add("csme-segment");
                node.getChildren().add(b);
            }
            group.selectedToggleProperty().addListener((obs, old, now) -> {
                if (now == null) {
                    group.selectToggle(old); // un segment reste toujours sélectionné
                } else {
                    @SuppressWarnings("unchecked")
                    T v = (T) now.getUserData();
                    value.set(v);
                }
            });
            ((ToggleButton) node.getChildren().getFirst()).setSelected(true);
        }

        public ObjectProperty<T> valueProperty() {
            return value;
        }

        public T value() {
            return value.get();
        }

        public void select(T option) {
            node.getChildren().stream().map(n -> (ToggleButton) n)
                    .filter(b -> Objects.equals(b.getUserData(), option)).findFirst().ifPresent(b -> b.setSelected(true));
        }

        public HBox node() {
            return node;
        }
    }

    // ------------------------------------------------------------------ saisie

    /** Liste déroulante typée ; {@code null} est affiché avec le libellé vide fourni. */
    public static <T> ComboBox<T> picker(List<T> items, Function<T, String> label, String emptyLabel) {
        ComboBox<T> box = new ComboBox<>(FXCollections.observableArrayList(items));
        StringConverter<T> converter = new StringConverter<>() {
            @Override
            public String toString(T item) {
                return item == null ? (emptyLabel == null ? "" : emptyLabel) : label.apply(item);
            }

            @Override
            public T fromString(String s) {
                return null;
            }
        };
        box.setConverter(converter);
        box.setCellFactory(l -> new ListCell<>() {
            @Override
            protected void updateItem(T item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : converter.toString(item));
            }
        });
        box.setMaxWidth(Double.MAX_VALUE);
        if (emptyLabel != null) {
            box.setPromptText(emptyLabel);
        }
        return box;
    }

    /** Sélectionne dans une liste l'élément dont l'identifiant correspond. */
    public static <T, K> void select(ComboBox<T> box, Function<T, K> id, K wanted) {
        if (wanted == null) {
            return;
        }
        box.getItems().stream().filter(i -> i != null && wanted.equals(id.apply(i))).findFirst()
                .ifPresent(i -> box.getSelectionModel().select(i));
    }

    public static TextField text(String value) {
        return new TextField(value == null ? "" : value);
    }

    public static TextField text(String value, String prompt) {
        TextField f = text(value);
        f.setPromptText(prompt);
        return f;
    }

    /** Champ numérique (montant ou quantité), aligné à droite, saisie à la française. */
    public static TextField decimal(BigDecimal value, String prompt) {
        TextField f = new TextField(value == null ? "" : value.stripTrailingZeros().toPlainString().replace('.', ','));
        f.setPromptText(prompt);
        f.getStyleClass().add("csme-decimal");
        f.setTextFormatter(new javafx.scene.control.TextFormatter<String>(change ->
                change.getControlNewText().matches("[0-9 ,.\\-]*") ? change : null));
        return f;
    }

    public static BigDecimal number(TextField field) {
        return Formats.parse(field.getText());
    }

    private static final java.time.format.DateTimeFormatter FR_DATE = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy");

    /** Sélecteur de date au format français, quelle que soit la langue du système. */
    public static javafx.scene.control.DatePicker date(java.time.LocalDate value) {
        javafx.scene.control.DatePicker picker = new javafx.scene.control.DatePicker(value);
        picker.setConverter(new StringConverter<>() {
            @Override
            public String toString(java.time.LocalDate d) {
                return d == null ? "" : FR_DATE.format(d);
            }

            @Override
            public java.time.LocalDate fromString(String s) {
                if (s == null || s.isBlank()) {
                    return null;
                }
                try {
                    return java.time.LocalDate.parse(s.strip(), FR_DATE);
                } catch (java.time.format.DateTimeParseException e) {
                    throw new IllegalArgumentException("Date invalide : « " + s.strip() + " » (format jj/mm/aaaa).");
                }
            }
        });
        picker.setPromptText("jj/mm/aaaa");
        picker.setMaxWidth(Double.MAX_VALUE);
        return picker;
    }

    public static TextArea area(String value, int rows) {
        TextArea a = new TextArea(value == null ? "" : value);
        a.setPrefRowCount(rows);
        a.setWrapText(true);
        return a;
    }

    // ------------------------------------------------------------------ feuilles d'édition

    /** ViewModel minimal d'une feuille : occupé, erreurs générales et par champ. */
    public static final class SheetVm extends ViewModel {
        public <T> void run(Callable<T> work, Consumer<T> done) {
            execute(work, done);
        }
    }

    /**
     * Ouvre une feuille de saisie avec « Annuler » et le bouton d'enregistrement.
     * {@code work} est appelé en arrière-plan au clic (il lit les champs) ; {@code done} reçoit le résultat.
     */
    public static <T> void editor(Overlay overlay, String title, Ui.Form form, String saveText, double width,
                                  Callable<T> work, Consumer<T> done) {
        SheetVm vm = new SheetVm();
        form.bindErrors(vm.fieldErrorsProperty());
        Button cancel = new Button("Annuler");
        cancel.setCancelButton(true);
        cancel.setOnAction(e -> overlay.close());
        Button save = Ui.primary(saveText, null);
        save.setDefaultButton(true);
        save.disableProperty().bind(vm.busyProperty());
        save.setOnAction(e -> vm.run(work, result -> {
            overlay.close();
            done.accept(result);
        }));
        VBox content = new VBox(6, Ui.errorBanner(vm.errorProperty()), form.node());
        if (width > 540) {
            overlay.sheet(title, content, width, cancel, save);
        } else {
            overlay.sheet(title, content, cancel, save);
        }
    }

    /** Barre d'outils sous l'en-tête : filtres à gauche, recherche à droite. */
    public static HBox toolbar(Node... nodes) {
        HBox bar = new HBox(10, nodes);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("csme-toolbar");
        return bar;
    }

    /** Texte de recherche normalisé (sans accents, minuscules) pour un filtrage tolérant. */
    public static String fold(String s) {
        if (s == null) {
            return "";
        }
        return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(java.util.Locale.ROOT);
    }

    public static boolean matches(String query, String... fields) {
        String q = fold(query).strip();
        if (q.isEmpty()) {
            return true;
        }
        for (String f : fields) {
            if (fold(f).contains(q)) {
                return true;
            }
        }
        return false;
    }

    public static String dash(String s) {
        return s == null || s.isBlank() ? "—" : s;
    }
}
