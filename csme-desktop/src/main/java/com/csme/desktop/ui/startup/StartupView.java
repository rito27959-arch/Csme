package com.csme.desktop.ui.startup;

import atlantafx.base.theme.Styles;
import com.csme.desktop.ui.common.Ui;
import java.awt.Desktop;
import java.nio.file.Path;
import javafx.animation.FadeTransition;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/** Écran de démarrage : logo, message d'étape, barre de progression ; en cas d'échec, explication et solutions. */
public final class StartupView {

    private final StackPane root = new StackPane();
    private final Label message = new Label("Démarrage…");
    private final VBox content;

    public StartupView() {
        StackPane logo = new StackPane(new Label("C"));
        logo.getStyleClass().addAll("csme-logo", "csme-logo-hero");
        Label name = new Label("CSME ERP");
        name.getStyleClass().add("csme-large-title");
        message.getStyleClass().add("csme-subtitle");
        ProgressBar bar = new ProgressBar(ProgressBar.INDETERMINATE_PROGRESS);
        bar.setPrefWidth(220);
        bar.getStyleClass().add(Styles.SMALL);
        content = new VBox(16, logo, name, message, bar);
        content.setAlignment(Pos.CENTER);
        root.getChildren().add(content);
        root.getStyleClass().add("csme-window");
        FadeTransition fade = new FadeTransition(Duration.millis(400), content);
        content.setOpacity(0);
        fade.setToValue(1);
        fade.play();
    }

    public Node view() {
        return root;
    }

    public void setMessage(String text) {
        message.setText(text);
    }

    /** Remplace la progression par une explication de l'échec et des actions possibles. */
    public void showError(String title, String detail, Path logs, Runnable retry) {
        StackPane icon = Ui.tile("shield", "orange", 56);
        Label t = new Label(title);
        t.getStyleClass().add("csme-sheet-title");
        Label d = new Label(detail);
        d.setWrapText(true);
        d.setMaxWidth(460);
        d.getStyleClass().add("csme-empty-text");
        Button again = Ui.primary("Réessayer", "refresh");
        again.setOnAction(e -> retry.run());
        HBox actions = new HBox(10, again);
        actions.setAlignment(Pos.CENTER);
        if (logs != null && Desktop.isDesktopSupported()) {
            Button open = Ui.secondary("Ouvrir les journaux", "file");
            open.setOnAction(e -> new Thread(() -> {
                try {
                    Desktop.getDesktop().open(logs.toFile());
                } catch (Exception ignored) {
                    // Pas d'explorateur disponible : le chemin reste affiché.
                }
            }).start());
            actions.getChildren().add(open);
        }
        VBox box = new VBox(14, icon, t, d, actions);
        if (logs != null) {
            box.getChildren().add(Ui.caption("Journaux : " + logs));
        }
        box.setAlignment(Pos.CENTER);
        root.getChildren().setAll(box);
    }
}
