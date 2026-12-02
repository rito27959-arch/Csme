package com.csme.desktop.ui.settings;

import com.csme.desktop.AppContext;
import com.csme.desktop.ui.common.Overlay;
import com.csme.desktop.ui.common.Page;
import com.csme.desktop.ui.common.Ui;
import com.csme.desktop.ui.common.ViewModel;
import com.csme.shared.dto.CompanyDtos.CompanyProfileDto;
import com.csme.shared.dto.CompanyDtos.UpdateCompanyProfileRequest;
import com.csme.shared.security.Action;
import com.csme.shared.security.ErpModule;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** Informations générales de l'entreprise (en-têtes des documents, coordonnées, identifiants légaux). */
public final class SettingsPage extends ViewModel implements Page {

    private final AppContext ctx;
    private final Overlay overlay;
    private final boolean canUpdate;
    private final TextField name = new TextField();
    private final TextField legalName = new TextField();
    private final TextField address = new TextField();
    private final TextField city = new TextField();
    private final TextField phone = new TextField();
    private final TextField email = new TextField();
    private final TextField website = new TextField();
    private final TextField taxId = new TextField();
    private final TextField tradeRegister = new TextField();
    private final Label code = new Label("—");
    private final Label currency = new Label("—");
    private final Label country = new Label("—");
    private final ScrollPane root;

    public SettingsPage(AppContext ctx, Overlay overlay) {
        this.ctx = ctx;
        this.overlay = overlay;
        this.canUpdate = ctx.session().can(ErpModule.SETTINGS, Action.UPDATE);

        Ui.Form identity = new Ui.Form()
                .field("name", "Nom commercial", name)
                .field("legalName", "Raison sociale", legalName)
                .field("taxId", "Numéro d'identification fiscale", taxId)
                .field("tradeRegister", "Registre du commerce", tradeRegister);
        Ui.Form contact = new Ui.Form()
                .field("address", "Adresse", address)
                .field("city", "Ville", city)
                .field("phone", "Téléphone", phone)
                .field("email", "Adresse électronique", email)
                .field("website", "Site web", website);
        identity.bindErrors(fieldErrorsProperty());
        contact.bindErrors(fieldErrorsProperty());
        for (TextField f : new TextField[] {name, legalName, address, city, phone, email, website, taxId, tradeRegister}) {
            f.setEditable(canUpdate);
        }

        GridPane fixed = new GridPane();
        fixed.setHgap(24);
        fixed.setVgap(8);
        fixed.addRow(0, Ui.caption("Code"), Ui.caption("Devise"), Ui.caption("Pays"));
        fixed.addRow(1, code, currency, country);

        VBox identityCard = Ui.card(section("Identité"), identity.node());
        VBox contactCard = Ui.card(section("Coordonnées"), contact.node());
        VBox fixedCard = Ui.card(section("Fixé à la création"), fixed,
                Ui.caption("Le code, la devise et le pays fondent les données déjà enregistrées : ils ne sont pas modifiables."));
        HBox columns = new HBox(18, identityCard, contactCard);
        HBox.setHgrow(identityCard, Priority.ALWAYS);
        HBox.setHgrow(contactCard, Priority.ALWAYS);
        identityCard.setPrefWidth(0);
        contactCard.setPrefWidth(0);

        HBox header = Ui.pageHeader("Paramètres", "Informations générales de l'entreprise", Ui.spinner(busyProperty()));
        if (canUpdate) {
            Button save = Ui.primary("Enregistrer", "check");
            save.disableProperty().bind(busyProperty());
            save.setOnAction(e -> save());
            header.getChildren().add(save);
        }
        VBox page = new VBox(header, Ui.errorBanner(errorProperty()), columns, fixedCard, managementRow());
        page.getStyleClass().add("csme-page");
        root = new ScrollPane(page);
        root.setFitToWidth(true);
        root.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
    }

    // ------------------------------------------------------------------ règles de gestion et moyens de paiement

    private final javafx.collections.ObservableList<com.csme.shared.dto.TradeDtos.PaymentMethodDto> methods =
            javafx.collections.FXCollections.observableArrayList();
    private final javafx.scene.control.CheckBox negativeStock = new javafx.scene.control.CheckBox(
            "Autoriser les sorties qui rendent le stock négatif");

    private Node managementRow() {
        boolean canManage = ctx.session().can(com.csme.shared.security.ErpModule.SETTINGS, com.csme.shared.security.Action.UPDATE);
        negativeStock.setDisable(!canManage);
        negativeStock.setOnAction(e -> {
            boolean wanted = negativeStock.isSelected();
            com.csme.desktop.ui.common.Kit.SheetVm vm = new com.csme.desktop.ui.common.Kit.SheetVm();
            vm.errorProperty().addListener((o, a, m) -> {
                if (m != null) {
                    overlay.error(m);
                    negativeStock.setSelected(!wanted);
                }
            });
            vm.run(() -> ctx.api().setStockPolicy(wanted), p -> overlay.success(p.allowNegativeStock()
                    ? "Le stock négatif est désormais autorisé." : "Le stock négatif est de nouveau bloqué."));
        });
        VBox policy = Ui.card(section("Règles de gestion"), negativeStock, Ui.caption("Désactivé par défaut : une vente ou une sortie est "
                + "refusée si le stock disponible est insuffisant. À n'activer que si vous régularisez ensuite par inventaire."));

        javafx.scene.control.ListView<com.csme.shared.dto.TradeDtos.PaymentMethodDto> list = new javafx.scene.control.ListView<>(methods);
        list.setPrefHeight(230);
        list.setCellFactory(l -> new javafx.scene.control.ListCell<>() {
            @Override
            protected void updateItem(com.csme.shared.dto.TradeDtos.PaymentMethodDto m, boolean empty) {
                super.updateItem(m, empty);
                setText(null);
                if (empty || m == null) {
                    setGraphic(null);
                    return;
                }
                Label n = new Label(m.name());
                n.getStyleClass().add("csme-cell-title");
                javafx.scene.control.CheckBox active = new javafx.scene.control.CheckBox("Actif");
                active.setSelected(m.active());
                active.setDisable(!canManage);
                active.setOnAction(e -> execute(() -> ctx.api().setPaymentMethodActive(m.id(), active.isSelected()),
                        updated -> methods.replaceAll(x -> x.id().equals(updated.id()) ? updated : x)));
                HBox row = new HBox(10, n, Ui.caption(KINDS.getOrDefault(m.kind(), m.kind())), Ui.spacer(), active);
                row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
                setGraphic(row);
            }
        });
        VBox payments = Ui.card(section("Moyens de paiement"), list);
        if (canManage) {
            TextField newName = new TextField();
            newName.setPromptText("Wave, MTN MoMo, chèque certifié…");
            HBox.setHgrow(newName, Priority.ALWAYS);
            javafx.scene.control.ComboBox<String> kind = com.csme.desktop.ui.common.Kit.picker(
                    java.util.List.of("CASH", "MOBILE_MONEY", "BANK_TRANSFER", "CARD", "CHEQUE", "OTHER"), KINDS::get, null);
            kind.getSelectionModel().select("MOBILE_MONEY");
            kind.setPrefWidth(170);
            Button add = Ui.secondary("Ajouter", "plus");
            add.setOnAction(e -> execute(() -> ctx.api().createPaymentMethod(newName.getText(), kind.getValue()), m -> {
                methods.add(m);
                newName.clear();
                overlay.success("Moyen de paiement « " + m.name() + " » ajouté.");
            }));
            payments.getChildren().add(new HBox(8, newName, kind, add));
        }
        HBox row = new HBox(18, policy, payments);
        HBox.setHgrow(policy, Priority.ALWAYS);
        HBox.setHgrow(payments, Priority.ALWAYS);
        policy.setPrefWidth(0);
        payments.setPrefWidth(0);
        return row;
    }

    private static final java.util.Map<String, String> KINDS = java.util.Map.of("CASH", "Espèces", "MOBILE_MONEY", "Mobile Money",
            "BANK_TRANSFER", "Virement", "CARD", "Carte", "CHEQUE", "Chèque", "OTHER", "Autre");

    private void loadManagement() {
        com.csme.desktop.ui.common.Kit.SheetVm vm = new com.csme.desktop.ui.common.Kit.SheetVm();
        vm.run(() -> new Object[] {ctx.api().paymentMethods(), ctx.session().can(com.csme.shared.security.ErpModule.STOCK,
                com.csme.shared.security.Action.VIEW) ? ctx.api().stockPolicy() : null}, data -> {
            @SuppressWarnings("unchecked")
            java.util.List<com.csme.shared.dto.TradeDtos.PaymentMethodDto> list = (java.util.List<com.csme.shared.dto.TradeDtos.PaymentMethodDto>) data[0];
            methods.setAll(list);
            if (data[1] != null) {
                negativeStock.setSelected(((com.csme.shared.dto.StockDtos.StockPolicy) data[1]).allowNegativeStock());
            }
        });
    }

    @Override
    public Node view() {
        return root;
    }

    @Override
    public void onShow() {
        execute(() -> ctx.api().companyProfile(), this::render);
        loadManagement();
    }

    private void save() {
        UpdateCompanyProfileRequest request = new UpdateCompanyProfileRequest(name.getText(), legalName.getText(),
                address.getText(), city.getText(), phone.getText(), email.getText(), website.getText(), taxId.getText(),
                tradeRegister.getText());
        execute(() -> ctx.api().updateCompanyProfile(request), saved -> {
            render(saved);
            overlay.success("Informations de l'entreprise enregistrées.");
        });
    }

    private void render(CompanyProfileDto p) {
        name.setText(nz(p.name()));
        legalName.setText(nz(p.legalName()));
        address.setText(nz(p.address()));
        city.setText(nz(p.city()));
        phone.setText(nz(p.phone()));
        email.setText(nz(p.email()));
        website.setText(nz(p.website()));
        taxId.setText(nz(p.taxId()));
        tradeRegister.setText(nz(p.tradeRegister()));
        code.setText(p.code());
        currency.setText(p.currency());
        country.setText(p.country());
    }

    private static Label section(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("csme-section-title");
        return l;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
