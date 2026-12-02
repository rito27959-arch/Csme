package com.csme.server.it;

import static org.assertj.core.api.Assertions.assertThat;

import com.csme.shared.api.ApiError;
import com.csme.shared.api.ApiRoutes;
import com.csme.shared.dto.AgencyDtos.AgencyDto;
import com.csme.shared.dto.AgencyDtos.SaveAgencyRequest;
import com.csme.shared.dto.CashDtos.BankAccountDto;
import com.csme.shared.dto.CashDtos.CashRegisterDto;
import com.csme.shared.dto.CashDtos.CashSessionDto;
import com.csme.shared.dto.CashDtos.CloseSessionRequest;
import com.csme.shared.dto.CashDtos.OpenSessionRequest;
import com.csme.shared.dto.CashDtos.SaveBankAccountRequest;
import com.csme.shared.dto.CashDtos.SaveCashRegisterRequest;
import com.csme.shared.dto.CatalogDtos.ProductDto;
import com.csme.shared.dto.CatalogDtos.SaveProductRequest;
import com.csme.shared.dto.PartnerDtos.CustomerDto;
import com.csme.shared.dto.PartnerDtos.SaveCustomerRequest;
import com.csme.shared.dto.PartnerDtos.SaveSupplierRequest;
import com.csme.shared.dto.PartnerDtos.SupplierDto;
import com.csme.shared.dto.StockDtos.SaveWarehouseRequest;
import com.csme.shared.dto.StockDtos.WarehouseDto;
import com.csme.shared.dto.TradeDtos.CancelRequest;
import com.csme.shared.dto.TradeDtos.ConvertRequest;
import com.csme.shared.dto.TradeDtos.DocumentDto;
import com.csme.shared.dto.TradeDtos.LineInput;
import com.csme.shared.dto.TradeDtos.PaymentMethodDto;
import com.csme.shared.dto.TradeDtos.PaymentRequest;
import com.csme.shared.dto.TradeDtos.ReceiveRequest;
import com.csme.shared.dto.TradeDtos.ReturnLine;
import com.csme.shared.dto.TradeDtos.ReturnRequest;
import com.csme.shared.dto.TradeDtos.SaveDocumentRequest;
import com.fasterxml.jackson.core.type.TypeReference;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Chaîne achats → stock → ventes → encaissements → retours, avec caisse et banque. */
class TradeFlowIT extends IntegrationTestBase {

    private record Setup(Tenant t, WarehouseDto warehouse, ProductDto product, CustomerDto customer, SupplierDto supplier,
                         CashRegisterDto register, BankAccountDto bank, PaymentMethodDto cash, PaymentMethodDto transfer) {
    }

    private Setup setup(String prefix, BigDecimal creditLimit) throws Exception {
        Tenant t = newTenant(prefix);
        AgencyDto agency = call(POST(ApiRoutes.AGENCIES), t.token(), new SaveAgencyRequest("DLA", "Douala", null, null), 201, AgencyDto.class);
        WarehouseDto w = call(POST(ApiRoutes.WAREHOUSES), t.token(), new SaveWarehouseRequest("MAG", "Magasin", agency.id()), 201, WarehouseDto.class);
        ProductDto p = call(POST(ApiRoutes.PRODUCTS), t.token(), new SaveProductRequest(null, null, "Riz 25 kg", null, null, null, "sac",
                new BigDecimal("10000"), new BigDecimal("15000"), new BigDecimal("10"), new BigDecimal("5"), true), 201, ProductDto.class);
        CustomerDto c = call(POST(ApiRoutes.CUSTOMERS), t.token(), new SaveCustomerRequest(null, "Boutique Mahima", null, null, null,
                null, null, null, creditLimit, null), 201, CustomerDto.class);
        SupplierDto s = call(POST(ApiRoutes.SUPPLIERS), t.token(), new SaveSupplierRequest(null, "Grossiste Sud", null, null, null, null,
                null, null, null), 201, SupplierDto.class);
        CashRegisterDto reg = call(POST(ApiRoutes.CASH_REGISTERS), t.token(), new SaveCashRegisterRequest("Caisse 1", agency.id()), 201,
                CashRegisterDto.class);
        BankAccountDto bank = call(POST(ApiRoutes.BANK_ACCOUNTS), t.token(), new SaveBankAccountRequest("Compte Afriland", "Afriland",
                null, new BigDecimal("5000000")), 201, BankAccountDto.class);
        List<PaymentMethodDto> methods = call(GET(ApiRoutes.PAYMENT_METHODS), t.token(), null, 200, new TypeReference<>() { });
        return new Setup(t, w, p, c, s, reg, bank, methods.stream().filter(m -> m.kind().equals("CASH")).findFirst().orElseThrow(),
                methods.stream().filter(m -> m.kind().equals("BANK_TRANSFER")).findFirst().orElseThrow());
    }

    @Test
    void purchaseChainReceivesStockAndPaysTheSupplier() throws Exception {
        Setup s = setup("ACH", null);
        String token = s.t().token();
        DocumentDto request = call(POST(ApiRoutes.PURCHASE_DOCUMENTS), token, new SaveDocumentRequest("REQUEST", s.supplier().id(), null,
                null, null, null, null, "Réassort", List.of(new LineInput(s.product().id(), null, new BigDecimal("100"),
                new BigDecimal("9000"), null, null))), 201, DocumentDto.class);
        assertThat(request.number()).startsWith("DA-");
        // Une demande non validée ne se transforme pas.
        perform(POST(ApiRoutes.PURCHASE_DOCUMENTS + "/" + request.id() + "/convert"), token, new ConvertRequest("ORDER"), 422);
        call(POST(ApiRoutes.PURCHASE_DOCUMENTS + "/" + request.id() + "/validate"), token, null, 200, DocumentDto.class);
        DocumentDto order = call(POST(ApiRoutes.PURCHASE_DOCUMENTS + "/" + request.id() + "/convert"), token, new ConvertRequest("ORDER"),
                201, DocumentDto.class);
        order = call(POST(ApiRoutes.PURCHASE_DOCUMENTS + "/" + order.id() + "/validate"), token, null, 200, DocumentDto.class);
        assertThat(order.status()).isEqualTo("VALIDATED");
        assertThat(order.total()).isEqualByComparingTo("990000"); // 100 × 9 000 + 10 % de taxe

        // Réception partielle puis complète.
        DocumentDto receipt1 = call(POST(ApiRoutes.PURCHASE_DOCUMENTS + "/" + order.id() + "/receipts"), token,
                new ReceiveRequest(s.warehouse().id(), List.of(new ReturnLine(order.lines().getFirst().id(), new BigDecimal("60"))), "BL 77"),
                201, DocumentDto.class);
        assertThat(receipt1.number()).startsWith("BR-");
        perform(POST(ApiRoutes.PURCHASE_DOCUMENTS + "/" + order.id() + "/receipts"), token, new ReceiveRequest(s.warehouse().id(),
                List.of(new ReturnLine(order.lines().getFirst().id(), new BigDecimal("41"))), null), 422);
        call(POST(ApiRoutes.PURCHASE_DOCUMENTS + "/" + order.id() + "/receipts"), token, new ReceiveRequest(s.warehouse().id(),
                List.of(new ReturnLine(order.lines().getFirst().id(), new BigDecimal("40"))), null), 201, DocumentDto.class);
        DocumentDto received = call(GET(ApiRoutes.PURCHASE_DOCUMENTS + "/" + order.id()), token, null, 200, DocumentDto.class);
        assertThat(received.status()).isEqualTo("RECEIVED");
        ProductDto product = call(GET(ApiRoutes.PRODUCTS), token, null, 200, new TypeReference<List<ProductDto>>() { }).getFirst();
        assertThat(product.stock()).isEqualByComparingTo("100");
        assertThat(product.purchasePrice()).isEqualByComparingTo("9000"); // coût moyen pondéré (stock initial nul)

        // Facture fournisseur : pas de seconde entrée en stock, règlement par virement.
        DocumentDto invoice = call(POST(ApiRoutes.PURCHASE_DOCUMENTS + "/" + order.id() + "/convert"), token, new ConvertRequest("INVOICE"),
                201, DocumentDto.class);
        invoice = call(POST(ApiRoutes.PURCHASE_DOCUMENTS + "/" + invoice.id() + "/validate"), token, null, 200, DocumentDto.class);
        assertThat(invoice.number()).startsWith("FF-" + LocalDate.now().getYear());
        product = call(GET(ApiRoutes.PRODUCTS), token, null, 200, new TypeReference<List<ProductDto>>() { }).getFirst();
        assertThat(product.stock()).isEqualByComparingTo("100");
        SupplierDto supplier = call(GET(ApiRoutes.SUPPLIERS), token, null, 200, new TypeReference<List<SupplierDto>>() { }).getFirst();
        assertThat(supplier.balance()).isEqualByComparingTo("990000");

        ApiError tooMuch = call(POST(ApiRoutes.PURCHASE_DOCUMENTS + "/" + invoice.id() + "/payments"), token, new PaymentRequest(
                new BigDecimal("990001"), s.transfer().id(), null, null, null, s.bank().id(), null), 400, ApiError.class);
        assertThat(tooMuch.fieldErrors()).containsKey("amount");
        DocumentDto paid = call(POST(ApiRoutes.PURCHASE_DOCUMENTS + "/" + invoice.id() + "/payments"), token, new PaymentRequest(
                new BigDecimal("990000"), s.transfer().id(), "VIR-1", null, null, s.bank().id(), null), 200, DocumentDto.class);
        assertThat(paid.status()).isEqualTo("PAID");
        List<BankAccountDto> banks = call(GET(ApiRoutes.BANK_ACCOUNTS), token, null, 200, new TypeReference<>() { });
        assertThat(banks.getFirst().balance()).isEqualByComparingTo("4010000");
    }

    @Test
    void salesChainMovesStockCollectsCashAndHandlesReturns() throws Exception {
        Setup s = setup("VTE", null);
        String token = s.t().token();
        stockIn(s, "50");

        DocumentDto quote = call(POST(ApiRoutes.SALES_DOCUMENTS), token, new SaveDocumentRequest("QUOTE", s.customer().id(),
                s.warehouse().id(), null, null, null, new BigDecimal("10"), null, List.of(new LineInput(s.product().id(), null,
                new BigDecimal("10"), null, null, null))), 201, DocumentDto.class);
        // 10 × 15 000 = 150 000 ; remise globale 10 % → 135 000 HT ; taxe 10 % → 13 500 ; total 148 500.
        assertThat(quote.total()).isEqualByComparingTo("148500");
        assertThat(quote.number()).startsWith("DEV-");
        DocumentDto invoice = call(POST(ApiRoutes.SALES_DOCUMENTS + "/" + quote.id() + "/convert"), token, new ConvertRequest("INVOICE"),
                201, DocumentDto.class);
        assertThat(invoice.number()).isNull();
        assertThat(invoice.status()).isEqualTo("DRAFT");
        invoice = call(POST(ApiRoutes.SALES_DOCUMENTS + "/" + invoice.id() + "/validate"), token, null, 200, DocumentDto.class);
        assertThat(invoice.number()).isEqualTo("FAC-" + LocalDate.now().getYear() + "-0001");
        assertThat(stockOf(s)).isEqualByComparingTo("40");
        // Une facture validée ne se modifie plus.
        perform(PUT(ApiRoutes.SALES_DOCUMENTS + "/" + invoice.id()), token, new SaveDocumentRequest("INVOICE", s.customer().id(),
                s.warehouse().id(), null, null, null, null, null, List.of(new LineInput(s.product().id(), null, BigDecimal.ONE, null, null, null))), 422);

        // Encaissement en espèces : la caisse doit être ouverte.
        PaymentRequest cash = new PaymentRequest(new BigDecimal("100000"), s.cash().id(), null, null, s.register().id(), null, null);
        ApiError closed = call(POST(ApiRoutes.SALES_DOCUMENTS + "/" + invoice.id() + "/payments"), token, cash, 422, ApiError.class);
        assertThat(closed.code()).isEqualTo("REGISTER_CLOSED");
        CashSessionDto session = call(POST(ApiRoutes.CASH_REGISTERS + "/" + s.register().id() + "/open"), token,
                new OpenSessionRequest(new BigDecimal("20000")), 201, CashSessionDto.class);
        DocumentDto partial = call(POST(ApiRoutes.SALES_DOCUMENTS + "/" + invoice.id() + "/payments"), token, cash, 200, DocumentDto.class);
        assertThat(partial.status()).isEqualTo("PARTIAL");
        assertThat(partial.due()).isEqualByComparingTo("48500");
        // Pas d'annulation d'une facture déjà encaissée.
        perform(POST(ApiRoutes.SALES_DOCUMENTS + "/" + invoice.id() + "/cancel"), token, new CancelRequest("Erreur"), 422);

        // Retour de 4 sacs en bon état : avoir de 4 × 14 850 = 59 400, remise en stock, remboursement du trop-perçu.
        DocumentDto creditNote = call(POST(ApiRoutes.SALES_DOCUMENTS + "/" + invoice.id() + "/returns"), token, new ReturnRequest(
                List.of(new ReturnLine(invoice.lines().getFirst().id(), new BigDecimal("4"))), "Sacs abîmés à la livraison", true,
                null, true, s.cash().id(), s.register().id(), null), 201, DocumentDto.class);
        assertThat(creditNote.kind()).isEqualTo("CREDIT_NOTE");
        assertThat(creditNote.total()).isEqualByComparingTo("59400");
        assertThat(stockOf(s)).isEqualByComparingTo("44");
        DocumentDto after = call(GET(ApiRoutes.SALES_DOCUMENTS + "/" + invoice.id()), token, null, 200, DocumentDto.class);
        // 148 500 − 59 400 = 89 100 dus ; 100 000 payés → 10 900 remboursés.
        assertThat(after.status()).isEqualTo("PAID");
        assertThat(after.paid()).isEqualByComparingTo("89100");
        perform(POST(ApiRoutes.SALES_DOCUMENTS + "/" + invoice.id() + "/returns"), token, new ReturnRequest(
                List.of(new ReturnLine(invoice.lines().getFirst().id(), new BigDecimal("7"))), "Trop", true, null, false, null, null, null), 422);

        // Clôture de caisse : théorique = 20 000 + 100 000 − 10 900 = 109 100.
        CashSessionDto live = call(GET(ApiRoutes.CASH_SESSIONS + "/" + session.id()), token, null, 200, CashSessionDto.class);
        assertThat(live.expectedCash()).isEqualByComparingTo("109100");
        ApiError noNote = call(POST(ApiRoutes.CASH_SESSIONS + "/" + session.id() + "/close"), token,
                new CloseSessionRequest(new BigDecimal("109000"), null), 400, ApiError.class);
        assertThat(noNote.fieldErrors()).containsKey("note");
        CashSessionDto closedSession = call(POST(ApiRoutes.CASH_SESSIONS + "/" + session.id() + "/close"), token,
                new CloseSessionRequest(new BigDecimal("109000"), "Pièce de 100 manquante"), 200, CashSessionDto.class);
        assertThat(closedSession.difference()).isEqualByComparingTo("-100");

        // Une facture non encaissée s'annule avec motif : le stock revient.
        DocumentDto other = call(POST(ApiRoutes.SALES_DOCUMENTS), token, new SaveDocumentRequest("INVOICE", s.customer().id(),
                s.warehouse().id(), null, null, null, null, null, List.of(new LineInput(s.product().id(), null, new BigDecimal("5"),
                null, null, null))), 201, DocumentDto.class);
        call(POST(ApiRoutes.SALES_DOCUMENTS + "/" + other.id() + "/validate"), token, null, 200, DocumentDto.class);
        assertThat(stockOf(s)).isEqualByComparingTo("39");
        perform(POST(ApiRoutes.SALES_DOCUMENTS + "/" + other.id() + "/cancel"), token, new CancelRequest(null), 400);
        DocumentDto cancelled = call(POST(ApiRoutes.SALES_DOCUMENTS + "/" + other.id() + "/cancel"), token,
                new CancelRequest("Commande annulée par le client"), 200, DocumentDto.class);
        assertThat(cancelled.status()).isEqualTo("CANCELLED");
        assertThat(cancelled.number()).isEqualTo("FAC-" + LocalDate.now().getYear() + "-0002"); // le numéro reste attribué
        assertThat(stockOf(s)).isEqualByComparingTo("44");

        // Comptabilité automatique : balance équilibrée, client soldé, caisse = espèces encaissées − remboursement + écart.
        List<com.csme.shared.dto.FinanceDtos.TrialBalanceLine> balance = call(GET(ApiRoutes.TRIAL_BALANCE), token, null, 200,
                new TypeReference<>() { });
        BigDecimal debit = balance.stream().map(com.csme.shared.dto.FinanceDtos.TrialBalanceLine::debit).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal credit = balance.stream().map(com.csme.shared.dto.FinanceDtos.TrialBalanceLine::credit).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(debit).isEqualByComparingTo(credit);
        BigDecimal receivable = balance.stream().filter(l -> l.code().equals("411"))
                .map(l -> l.balanceDebit().subtract(l.balanceCredit())).findFirst().orElseThrow();
        assertThat(receivable).isEqualByComparingTo("0");
        BigDecimal cashAccount = balance.stream().filter(l -> l.code().equals("571"))
                .map(l -> l.balanceDebit().subtract(l.balanceCredit())).findFirst().orElseThrow();
        assertThat(cashAccount).isEqualByComparingTo("89000");
        com.csme.shared.dto.FinanceDtos.Statements statements = call(GET(ApiRoutes.STATEMENTS), token, null, 200,
                com.csme.shared.dto.FinanceDtos.Statements.class);
        assertThat(statements.totalAssets()).isEqualByComparingTo(statements.totalLiabilities());
        // Chiffre d'affaires net : 135 000 − 54 000 (avoir HT) ; la facture annulée est contre-passée.
        assertThat(statements.totalIncome()).isEqualByComparingTo("81000");
    }

    @Test
    void creditLimitAndStockShortageBlockTheInvoice() throws Exception {
        Setup s = setup("PLF", new BigDecimal("30000"));
        String token = s.t().token();
        stockIn(s, "3");
        DocumentDto big = call(POST(ApiRoutes.SALES_DOCUMENTS), token, new SaveDocumentRequest("INVOICE", s.customer().id(),
                s.warehouse().id(), null, null, null, null, null, List.of(new LineInput(s.product().id(), null, new BigDecimal("2"),
                null, null, null))), 201, DocumentDto.class);
        ApiError limit = call(POST(ApiRoutes.SALES_DOCUMENTS + "/" + big.id() + "/validate"), token, null, 422, ApiError.class);
        assertThat(limit.code()).isEqualTo("CREDIT_LIMIT");
        DocumentDto shortage = call(POST(ApiRoutes.SALES_DOCUMENTS), token, new SaveDocumentRequest("INVOICE", s.customer().id(),
                s.warehouse().id(), null, null, null, new BigDecimal("100"), null, List.of(new LineInput(s.product().id(), null,
                new BigDecimal("4"), null, null, null))), 201, DocumentDto.class);
        ApiError insufficient = call(POST(ApiRoutes.SALES_DOCUMENTS + "/" + shortage.id() + "/validate"), token, null, 422, ApiError.class);
        assertThat(insufficient.code()).isEqualTo("INSUFFICIENT_STOCK");
        DocumentDto stillDraft = call(GET(ApiRoutes.SALES_DOCUMENTS + "/" + shortage.id()), token, null, 200, DocumentDto.class);
        assertThat(stillDraft.status()).isEqualTo("DRAFT");
        assertThat(stillDraft.number()).isNull(); // numéro non consommé : la transaction a été annulée
        assertThat(stockOf(s)).isEqualByComparingTo("3");

        // Une autre entreprise ne voit pas ces documents.
        Tenant other = newTenant("PLFX");
        perform(GET(ApiRoutes.SALES_DOCUMENTS + "/" + big.id()), other.token(), null, 404);
    }

    private void stockIn(Setup s, String qty) throws Exception {
        call(POST(ApiRoutes.STOCK_OPERATIONS), s.t().token(), new com.csme.shared.dto.StockDtos.StockOperationRequest("ENTRY",
                s.product().id(), s.warehouse().id(), new BigDecimal(qty), null, null, null), 201,
                com.csme.shared.dto.StockDtos.MovementDto.class);
    }

    private BigDecimal stockOf(Setup s) throws Exception {
        return call(GET(ApiRoutes.PRODUCTS), s.t().token(), null, 200, new TypeReference<List<ProductDto>>() { }).getFirst().stock();
    }
}
