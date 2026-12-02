package com.csme.desktop.ui.operations;

import com.csme.desktop.AppContext;
import com.csme.desktop.ui.common.Formats;
import com.csme.desktop.ui.common.Kit;
import com.csme.desktop.ui.common.Overlay;
import com.csme.desktop.ui.common.Page;
import com.csme.desktop.ui.common.Ui;
import com.csme.desktop.ui.common.ViewModel;
import com.csme.shared.dto.OperationsDtos.NamedAmount;
import com.csme.shared.dto.OperationsDtos.SalesReport;
import com.csme.shared.security.Action;
import com.csme.shared.security.ErpModule;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

/** Rapports d'analyse des ventes : évolution, marges, meilleurs produits et clients, commerciaux, catégories, moyens de paiement. */
public final class ReportsPage extends ViewModel implements Page {

    private enum Period { MONTH, QUARTER, YEAR, LAST12 }

    private final AppContext ctx;
    private final Overlay overlay;
    private final Kit.Segmented<Period> period = new Kit.Segmented<>(p -> switch (p) {
        case MONTH -> "Ce mois";
        case QUARTER -> "Ce trimestre";
        case YEAR -> "Cette année";
        case LAST12 -> "12 derniers mois";
    }, Period.values());
    private final Kit.Stat revenue = new Kit.Stat("Chiffre d'affaires HT", "chart", "green");
    private final Kit.Stat margin = new Kit.Stat("Marge brute", "percent", "indigo");
    private final Kit.Stat invoices = new Kit.Stat("Factures", "receipt", "blue");
    private final Kit.Stat basket = new Kit.Stat("Panier moyen", "cart", "orange");
    private final BarChart<String, Number> chart = new BarChart<>(new CategoryAxis(), new NumberAxis());
    private final GridPane grid = new GridPane();
    private final VBox root;
    private SalesReport last;

    public ReportsPage(AppContext ctx, Overlay overlay) {
        this.ctx = ctx;
        this.overlay = overlay;
        period.select(Period.YEAR);
        period.valueProperty().addListener((o, a, b) -> onShow());
        chart.setLegendVisible(false);
        chart.setAnimated(false);
        chart.setPrefHeight(230);
        chart.setMinHeight(200);
        grid.setHgap(16);
        grid.setVgap(16);
        javafx.scene.layout.ColumnConstraints c = new javafx.scene.layout.ColumnConstraints();
        c.setPercentWidth(50);
        grid.getColumnConstraints().addAll(c, c);

        List<Node> actions = new ArrayList<>(List.of(Ui.spinner(busyProperty())));
        if (ctx.session().can(ErpModule.REPORTS, Action.EXPORT)) {
            Button export = Ui.secondary("Exporter (CSV)", "download");
            export.setOnAction(e -> export());
            actions.add(export);
        }
        VBox body = new VBox(16, Kit.stats(revenue, margin, invoices, basket), Ui.card(Ui.sectionTitle("Chiffre d'affaires par mois"), chart), grid);
        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("csme-sheet-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        root = new VBox(16, Ui.pageHeader("Rapports", "Analyse des ventes à partir des factures validées", actions.toArray(Node[]::new)),
                Ui.errorBanner(errorProperty()), Kit.toolbar(period.node()), scroll);
        root.getStyleClass().add("csme-page");
    }

    @Override
    public Node view() {
        return root;
    }

    @Override
    public void onShow() {
        LocalDate today = LocalDate.now();
        LocalDate from = switch (period.value() == null ? Period.YEAR : period.value()) {
            case MONTH -> today.withDayOfMonth(1);
            case QUARTER -> today.withMonth(((today.getMonthValue() - 1) / 3) * 3 + 1).withDayOfMonth(1);
            case YEAR -> today.withDayOfYear(1);
            case LAST12 -> today.minusMonths(11).withDayOfMonth(1);
        };
        execute(() -> ctx.api().salesReport(from, today), this::show);
    }

    private void show(SalesReport r) {
        last = r;
        revenue.set(Formats.money(r.revenue())).note("Du " + Formats.date(r.from()) + " au " + Formats.date(r.to()), null);
        BigDecimal pct = r.revenue().signum() == 0 ? BigDecimal.ZERO
                : r.grossMargin().multiply(BigDecimal.valueOf(100)).divide(r.revenue(), 1, RoundingMode.HALF_UP);
        margin.set(Formats.money(r.grossMargin())).note(Formats.percent(pct) + " du chiffre d'affaires", pct.signum() >= 0 ? "success" : "danger");
        invoices.set(Formats.number(r.invoices()));
        basket.set(Formats.money(r.averageBasket()));
        XYChart.Series<String, Number> s = new XYChart.Series<>();
        for (NamedAmount m : r.byMonth()) {
            YearMonth ym = YearMonth.parse(m.label());
            s.getData().add(new XYChart.Data<>(ym.getMonth().getDisplayName(TextStyle.SHORT, Locale.FRANCE) + " " + (ym.getYear() % 100), m.amount()));
        }
        chart.getData().setAll(List.of(s));
        grid.getChildren().clear();
        grid.add(ranking("Meilleurs produits", r.topProducts(), true), 0, 0);
        grid.add(ranking("Meilleurs clients", r.topCustomers(), false), 1, 0);
        grid.add(ranking("Par commercial", r.bySalesperson(), false), 0, 1);
        grid.add(ranking("Par catégorie", r.byCategory(), true), 1, 1);
        grid.add(ranking("Encaissements par moyen de paiement", r.byPaymentMethod(), false), 0, 2);
    }

    /** Classement avec barres horizontales proportionnelles, à la manière de l'app Santé. */
    private VBox ranking(String title, List<NamedAmount> rows, boolean quantities) {
        VBox card = Ui.card(Ui.sectionTitle(title));
        if (rows.isEmpty()) {
            card.getChildren().add(Ui.caption("Aucune donnée sur la période."));
            return card;
        }
        BigDecimal max = rows.stream().map(NamedAmount::amount).max(BigDecimal::compareTo).orElse(BigDecimal.ONE);
        for (NamedAmount row : rows) {
            Label name = new Label(row.label());
            name.setMaxWidth(260);
            Label amount = new Label(Formats.money(row.amount()));
            amount.getStyleClass().add("csme-semibold");
            HBox line = new HBox(8, name, Ui.spacer(), quantities ? Ui.caption(Formats.qty(row.quantity()) + " u.")
                    : Ui.caption(Formats.qty(row.quantity()) + " op."), amount);
            line.setAlignment(Pos.CENTER_LEFT);
            Region track = new Region();
            track.getStyleClass().add("csme-hbar-track");
            track.setMaxWidth(Double.MAX_VALUE);
            Region bar = new Region();
            bar.getStyleClass().add("csme-hbar");
            double ratio = max.signum() == 0 ? 0 : Math.max(0.02, row.amount().doubleValue() / max.doubleValue());
            bar.maxWidthProperty().bind(track.widthProperty().multiply(ratio));
            bar.prefWidthProperty().bind(track.widthProperty().multiply(ratio));
            StackPane bars = new StackPane(track, bar);
            bars.setAlignment(Pos.CENTER_LEFT);
            card.getChildren().add(new VBox(4, line, bars));
        }
        return card;
    }

    private void export() {
        if (last == null) {
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Exporter le rapport");
        chooser.setInitialFileName("rapport-ventes-" + last.from() + "-" + last.to() + ".csv");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV (Excel)", "*.csv"));
        var file = chooser.showSaveDialog(overlay.window());
        if (file == null) {
            return;
        }
        StringBuilder csv = new StringBuilder("﻿Rubrique;Libellé;Quantité;Montant HT\n");
        append(csv, "Mois", last.byMonth());
        append(csv, "Produit", last.topProducts());
        append(csv, "Client", last.topCustomers());
        append(csv, "Commercial", last.bySalesperson());
        append(csv, "Catégorie", last.byCategory());
        append(csv, "Moyen de paiement", last.byPaymentMethod());
        csv.append("Total;Chiffre d'affaires;").append(last.invoices()).append(';').append(last.revenue().toPlainString()).append('\n');
        csv.append("Total;Marge brute;;").append(last.grossMargin().toPlainString()).append('\n');
        try {
            Files.writeString(file.toPath(), csv.toString(), StandardCharsets.UTF_8);
            overlay.success("Rapport exporté : " + file.getName());
        } catch (IOException e) {
            overlay.error("Export impossible : " + e.getMessage());
        }
    }

    private static void append(StringBuilder csv, String section, List<NamedAmount> rows) {
        for (NamedAmount r : rows) {
            csv.append(section).append(';').append(r.label().replace(';', ',')).append(';')
                    .append(r.quantity().stripTrailingZeros().toPlainString()).append(';')
                    .append(r.amount().setScale(2, RoundingMode.HALF_UP).toPlainString()).append('\n');
        }
    }
}
