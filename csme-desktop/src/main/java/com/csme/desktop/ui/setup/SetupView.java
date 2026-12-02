package com.csme.desktop.ui.setup;

import atlantafx.base.controls.PasswordTextField;
import atlantafx.base.theme.Styles;
import com.csme.desktop.AppContext;
import com.csme.desktop.ui.common.Icons;
import com.csme.desktop.ui.common.Ui;
import com.csme.desktop.ui.common.ViewModel;
import com.csme.shared.dto.SetupDtos.SetupRequest;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javafx.animation.FadeTransition;
import javafx.animation.ParallelTransition;
import javafx.animation.TranslateTransition;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import javafx.util.StringConverter;

/**
 * Assistant de premier lancement, à la manière de l'assistant de configuration d'un Mac :
 * Bienvenue → Votre entreprise → Votre compte → Récapitulatif. À la fin, l'entreprise, ses rôles et le
 * compte du directeur général sont créés et la session s'ouvre directement.
 */
public final class SetupView extends ViewModel {

    /** Devise ou pays proposé : code ISO et libellé. */
    public record Choice(String code, String label) {
    }

    static final List<Choice> CURRENCIES = List.of(
            new Choice("XAF", "Franc CFA BEAC (XAF)"), new Choice("XOF", "Franc CFA BCEAO (XOF)"),
            new Choice("EUR", "Euro (EUR)"), new Choice("USD", "Dollar américain (USD)"),
            new Choice("NGN", "Naira nigérian (NGN)"), new Choice("GHS", "Cedi ghanéen (GHS)"),
            new Choice("MAD", "Dirham marocain (MAD)"), new Choice("CDF", "Franc congolais (CDF)"),
            new Choice("GBP", "Livre sterling (GBP)"), new Choice("CHF", "Franc suisse (CHF)"),
            new Choice("CAD", "Dollar canadien (CAD)"));

    static final List<Choice> COUNTRIES = List.of(
            new Choice("CM", "Cameroun"), new Choice("GA", "Gabon"), new Choice("TD", "Tchad"),
            new Choice("CF", "République centrafricaine"), new Choice("CG", "Congo"), new Choice("GQ", "Guinée équatoriale"),
            new Choice("CD", "République démocratique du Congo"), new Choice("CI", "Côte d'Ivoire"),
            new Choice("SN", "Sénégal"), new Choice("BJ", "Bénin"), new Choice("BF", "Burkina Faso"),
            new Choice("ML", "Mali"), new Choice("NE", "Niger"), new Choice("TG", "Togo"), new Choice("NG", "Nigeria"),
            new Choice("GH", "Ghana"), new Choice("MA", "Maroc"), new Choice("FR", "France"), new Choice("BE", "Belgique"),
            new Choice("CH", "Suisse"), new Choice("CA", "Canada"), new Choice("US", "États-Unis"));

    private static final Set<String> COMPANY_FIELDS = Set.of("name", "legalName", "currency", "country", "code");

    private final AppContext ctx;
    private final Runnable onDone;
    private final BorderPane root = new BorderPane();
    private final StackPane stage = new StackPane();
    private final HBox dots = new HBox(6);
    private final Button back = new Button("Retour");
    private final Button next = new Button("Continuer");

    private final TextField companyName = new TextField();
    private final TextField legalName = new TextField();
    private final ComboBox<Choice> currency = choiceBox(CURRENCIES, "XAF");
    private final ComboBox<Choice> country = choiceBox(COUNTRIES, "CM");
    private final TextField fullName = new TextField();
    private final TextField email = new TextField();
    private final PasswordTextField password = new PasswordTextField();
    private final PasswordTextField confirm = new PasswordTextField();

    private final Ui.Form companyForm = new Ui.Form();
    private final Ui.Form accountForm = new Ui.Form();
    private int step;

    public SetupView(AppContext ctx, Runnable onDone) {
        this.ctx = ctx;
        this.onDone = onDone;
        root.getStyleClass().addAll("csme-window", "csme-setup");
        root.setCenter(stage);

        back.getStyleClass().add(Styles.FLAT);
        back.setOnAction(e -> show(step - 1));
        next.getStyleClass().addAll(Styles.ACCENT, Styles.LARGE);
        next.setDefaultButton(true);
        next.setPrefWidth(220);
        next.setOnAction(e -> advance());
        StackPane backHolder = new StackPane(back);
        backHolder.setPrefWidth(120);
        StackPane.setAlignment(back, Pos.CENTER_LEFT);
        Region balance = new Region();
        balance.setPrefWidth(120);
        HBox footer = new HBox(backHolder, Ui.spacer(), new VBox(10, next, dots), Ui.spacer(), balance);
        ((VBox) footer.getChildren().get(2)).setAlignment(Pos.CENTER);
        footer.getStyleClass().add("csme-setup-footer");
        root.setBottom(footer);

        companyName.setPromptText("Ex. Établissements Ngoa & Fils");
        legalName.setPromptText("Ex. Établissements Ngoa & Fils SARL");
        fullName.setPromptText("Prénom et nom");
        email.setPromptText("prenom.nom@entreprise.cm");
        password.setPromptText("10 caractères minimum");
        confirm.setPromptText("Retapez le mot de passe");
        companyForm.field("name", "Nom de l'entreprise", companyName)
                .field("legalName", "Raison sociale (facultatif)", legalName)
                .field("currency", "Devise de travail", currency)
                .field("country", "Pays", country);
        accountForm.field("adminFullName", "Votre nom", fullName)
                .field("adminEmail", "Adresse électronique (servira à vous connecter)", email)
                .field("adminPassword", "Mot de passe", withEye(password))
                .field("confirm", "Confirmation", withEye(confirm));
        companyForm.bindErrors(fieldErrorsProperty());
        accountForm.bindErrors(fieldErrorsProperty());

        show(0);
    }

    public Node view() {
        return root;
    }

    // ------------------------------------------------------------------------ étapes

    private void show(int target) {
        step = Math.max(0, Math.min(target, 3));
        Node content = switch (step) {
            case 0 -> welcome();
            case 1 -> page("building", "indigo", "Votre entreprise",
                    "Ces informations apparaîtront sur vos documents. Vous pourrez les compléter plus tard.",
                    companyForm.node());
            case 2 -> page("users", "blue", "Votre compte",
                    "Vous serez le directeur général : vous aurez tous les droits et pourrez créer les comptes de vos collaborateurs.",
                    new VBox(4, accountForm.node(), passwordRules()));
            default -> page("check", "green", "Tout est prêt",
                    "Vérifiez les informations ; vous pourrez les modifier ensuite dans « Paramètres ».", summary());
        };
        ScrollPane scroll = new ScrollPane(center(content));
        scroll.setFitToWidth(true);
        scroll.setFitToHeight(true);
        scroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        stage.getChildren().setAll(scroll);
        content.setOpacity(0);
        content.setTranslateX(18);
        FadeTransition fade = new FadeTransition(Duration.millis(220), content);
        fade.setToValue(1);
        TranslateTransition slide = new TranslateTransition(Duration.millis(260), content);
        slide.setToX(0);
        new ParallelTransition(fade, slide).play();

        back.setVisible(step > 0 && step < 4);
        back.disableProperty().bind(busyProperty());
        next.disableProperty().unbind();
        switch (step) {
            case 0 -> next.setText("Commencer");
            case 1 -> {
                next.setText("Continuer");
                next.disableProperty().bind(companyName.textProperty().isEmpty());
                Platform.runLater(companyName::requestFocus);
            }
            case 2 -> {
                next.setText("Continuer");
                next.disableProperty().bind(accountComplete().not());
                Platform.runLater(fullName::requestFocus);
            }
            default -> {
                next.setText("Créer mon entreprise");
                next.disableProperty().bind(busyProperty());
            }
        }
        renderDots();
    }

    private void advance() {
        switch (step) {
            case 0, 1 -> show(step + 1);
            case 2 -> {
                if (!password.getPassword().equals(confirm.getPassword())) {
                    fieldErrorsProperty().set(Map.of("confirm", "Les deux mots de passe ne correspondent pas."));
                    return;
                }
                fieldErrorsProperty().set(Map.of());
                show(3);
            }
            default -> create();
        }
    }

    private void create() {
        SetupRequest request = new SetupRequest(companyName.getText(), legalName.getText(),
                currency.getValue() == null ? null : currency.getValue().code(),
                country.getValue() == null ? null : country.getValue().code(),
                fullName.getText(), email.getText(), password.getPassword());
        execute(() -> ctx.api().setup(request), tokens -> {
            ctx.session().open(tokens);
            onDone.run();
        }, failure -> {
            // Retour à l'étape qui contient le champ en erreur.
            Map<String, String> errors = failure.fieldErrors();
            if (errors.keySet().stream().anyMatch(COMPANY_FIELDS::contains)) {
                show(1);
                fieldErrorsProperty().set(errors);
            } else if (!errors.isEmpty()) {
                show(2);
                fieldErrorsProperty().set(errors);
            }
        });
    }

    // ------------------------------------------------------------------------ contenus

    private Node welcome() {
        StackPane logo = new StackPane(new Label("C"));
        logo.getStyleClass().addAll("csme-logo", "csme-logo-hero");
        Label title = new Label("Bienvenue dans CSME ERP");
        title.getStyleClass().add("csme-setup-title");
        Label text = new Label("Configurons votre entreprise : cela prend deux minutes. "
                + "Vos données restent sur cet ordinateur, protégées par un mot de passe.");
        text.getStyleClass().add("csme-setup-subtitle");
        text.setWrapText(true);
        VBox features = new VBox(14,
                feature("layers", "orange", "Agences et départements", "Organisez votre entreprise telle qu'elle est."),
                feature("users", "indigo", "Collaborateurs et rôles", "Chacun accède uniquement à ce qui le concerne."),
                feature("shield", "green", "Sécurité et traçabilité", "Chaque action est enregistrée dans le journal d'audit."));
        VBox.setMargin(features, new Insets(18, 0, 0, 0));
        VBox box = new VBox(14, logo, title, text, features);
        box.setAlignment(Pos.TOP_CENTER);
        return box;
    }

    private static HBox feature(String icon, String tint, String title, String text) {
        Label t = new Label(title);
        t.getStyleClass().add("csme-semibold");
        Label d = Ui.caption(text);
        d.setWrapText(true);
        HBox row = new HBox(14, Ui.tile(icon, tint, 38), new VBox(2, t, d));
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private Node page(String icon, String tint, String title, String subtitle, Node body) {
        Label t = new Label(title);
        t.getStyleClass().add("csme-setup-title");
        Label s = new Label(subtitle);
        s.getStyleClass().add("csme-setup-subtitle");
        s.setWrapText(true);
        VBox header = new VBox(12, Ui.tile(icon, tint, 56), t, s);
        header.setAlignment(Pos.TOP_CENTER);
        VBox box = new VBox(22, header, Ui.errorBanner(errorProperty()), body);
        box.setAlignment(Pos.TOP_CENTER);
        return box;
    }

    private Node summary() {
        VBox rows = new VBox(
                summaryRow("Entreprise", companyName.getText()),
                summaryRow("Raison sociale", legalName.getText().isBlank() ? "—" : legalName.getText()),
                summaryRow("Devise", currency.getValue() == null ? "—" : currency.getValue().label()),
                summaryRow("Pays", country.getValue() == null ? "—" : country.getValue().label()),
                summaryRow("Directeur général", fullName.getText()),
                summaryRow("Connexion", email.getText().strip().toLowerCase(Locale.ROOT)));
        VBox card = Ui.card(rows);
        card.setPadding(new Insets(6, 20, 6, 20));
        return card;
    }

    private static HBox summaryRow(String key, String value) {
        Label k = new Label(key);
        k.getStyleClass().add("csme-summary-key");
        Label v = new Label(value);
        v.getStyleClass().add("csme-medium");
        v.setWrapText(true);
        HBox row = new HBox(12, k, v);
        row.getStyleClass().add("csme-summary-row");
        return row;
    }

    /** Règles du mot de passe, cochées au fur et à mesure de la saisie. */
    private Node passwordRules() {
        BooleanBinding length = Bindings.createBooleanBinding(() -> password.getPassword().length() >= 10,
                password.passwordProperty());
        BooleanBinding mix = Bindings.createBooleanBinding(() -> {
            String p = password.getPassword();
            return p.chars().anyMatch(Character::isLetter) && p.chars().anyMatch(Character::isDigit);
        }, password.passwordProperty());
        BooleanBinding same = Bindings.createBooleanBinding(
                () -> !confirm.getPassword().isEmpty() && confirm.getPassword().equals(password.getPassword()),
                password.passwordProperty(), confirm.passwordProperty());
        VBox rules = new VBox(6, rule("Au moins 10 caractères", length), rule("Des lettres et des chiffres", mix),
                rule("Les deux saisies sont identiques", same));
        rules.setPadding(new Insets(0, 0, 0, 2));
        return rules;
    }

    private static HBox rule(String text, BooleanBinding ok) {
        StackPane dot = new StackPane();
        dot.getStyleClass().add("csme-rule-dot");
        HBox row = new HBox(dot, new Label(text));
        row.getStyleClass().add("csme-rule");
        Runnable apply = () -> {
            row.getStyleClass().remove("csme-rule-ok");
            dot.getChildren().clear();
            if (ok.get()) {
                row.getStyleClass().add("csme-rule-ok");
                dot.getChildren().add(Icons.of("check", 10));
            }
        };
        ok.addListener((obs, o, n) -> apply.run());
        apply.run();
        return row;
    }

    private BooleanBinding accountComplete() {
        return Bindings.createBooleanBinding(
                () -> !fullName.getText().isBlank() && !email.getText().isBlank()
                        && password.getPassword().length() >= 10 && !confirm.getPassword().isEmpty(),
                fullName.textProperty(), email.textProperty(), password.passwordProperty(), confirm.passwordProperty());
    }

    // ------------------------------------------------------------------------ utilitaires

    private void renderDots() {
        dots.getChildren().clear();
        dots.setAlignment(Pos.CENTER);
        for (int i = 0; i < 4; i++) {
            StackPane d = new StackPane();
            d.getStyleClass().add("csme-page-dot");
            if (i == step) {
                d.getStyleClass().add("csme-page-dot-active");
            }
            dots.getChildren().add(d);
        }
    }

    private static Node center(Node content) {
        VBox card = new VBox(content);
        card.getStyleClass().add("csme-setup-card");
        card.setMaxWidth(520);
        StackPane wrapper = new StackPane(card);
        wrapper.setPadding(new Insets(56, 32, 32, 32));
        StackPane.setAlignment(card, Pos.TOP_CENTER);
        VBox.setVgrow(wrapper, Priority.ALWAYS);
        return wrapper;
    }

    private static Node withEye(PasswordTextField field) {
        StackPane eye = new StackPane(Icons.of("eye", 16));
        eye.setOpacity(0.6);
        eye.setCursor(javafx.scene.Cursor.HAND);
        eye.setOnMouseClicked(e -> {
            boolean reveal = !field.getRevealPassword();
            field.setRevealPassword(reveal);
            eye.getChildren().setAll(Icons.of(reveal ? "eye-off" : "eye", 16));
        });
        field.setRight(eye);
        return field;
    }

    private static ComboBox<Choice> choiceBox(List<Choice> choices, String preselected) {
        ComboBox<Choice> box = new ComboBox<>(FXCollections.observableArrayList(choices));
        box.setMaxWidth(Double.MAX_VALUE);
        box.setVisibleRowCount(10);
        box.setConverter(new StringConverter<>() {
            @Override
            public String toString(Choice c) {
                return c == null ? "" : c.label();
            }

            @Override
            public Choice fromString(String s) {
                return null;
            }
        });
        choices.stream().filter(c -> c.code().equals(preselected)).findFirst().ifPresent(box::setValue);
        return box;
    }
}
