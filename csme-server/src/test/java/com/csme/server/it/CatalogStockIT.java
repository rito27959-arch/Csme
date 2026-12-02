package com.csme.server.it;

import static org.assertj.core.api.Assertions.assertThat;

import com.csme.shared.api.ApiError;
import com.csme.shared.api.ApiRoutes;
import com.csme.shared.api.PageResponse;
import com.csme.shared.dto.AgencyDtos.AgencyDto;
import com.csme.shared.dto.AgencyDtos.SaveAgencyRequest;
import com.csme.shared.dto.CatalogDtos.CategoryDto;
import com.csme.shared.dto.CatalogDtos.ProductDto;
import com.csme.shared.dto.CatalogDtos.SaveCategoryRequest;
import com.csme.shared.dto.CatalogDtos.SaveProductRequest;
import com.csme.shared.dto.PartnerDtos.CustomerDto;
import com.csme.shared.dto.PartnerDtos.SaveCustomerRequest;
import com.csme.shared.dto.PartnerDtos.SaveSupplierRequest;
import com.csme.shared.dto.PartnerDtos.SupplierDto;
import com.csme.shared.dto.StockDtos.InventoryLine;
import com.csme.shared.dto.StockDtos.InventoryRequest;
import com.csme.shared.dto.StockDtos.InventoryResult;
import com.csme.shared.dto.StockDtos.MovementDto;
import com.csme.shared.dto.StockDtos.SaveWarehouseRequest;
import com.csme.shared.dto.StockDtos.StockLevelDto;
import com.csme.shared.dto.StockDtos.StockOperationRequest;
import com.csme.shared.dto.StockDtos.StockOverview;
import com.csme.shared.dto.StockDtos.TransferRequest;
import com.csme.shared.dto.StockDtos.WarehouseDto;
import com.fasterxml.jackson.core.type.TypeReference;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Clients, fournisseurs, catalogue et stocks : règles métier et isolation. */
class CatalogStockIT extends IntegrationTestBase {

    @Test
    void customersAndSuppliersGetAutomaticCodesAndStayIsolated() throws Exception {
        Tenant a = newTenant("PTA");
        Tenant b = newTenant("PTB");
        CustomerDto first = call(POST(ApiRoutes.CUSTOMERS), a.token(), new SaveCustomerRequest(null, "Boutique Akwa", "COMPANY",
                "+237 6 99 00 00 00", "Achat@Akwa.cm", null, "Douala", null, new BigDecimal("500000"), null), 201, CustomerDto.class);
        CustomerDto second = call(POST(ApiRoutes.CUSTOMERS), a.token(), new SaveCustomerRequest("", "Jean Kamga", "INDIVIDUAL",
                null, null, null, null, null, null, null), 201, CustomerDto.class);
        assertThat(first.code()).isEqualTo("CLI-0001");
        assertThat(second.code()).isEqualTo("CLI-0002");
        assertThat(first.email()).isEqualTo("achat@akwa.cm");

        perform(POST(ApiRoutes.CUSTOMERS), a.token(), new SaveCustomerRequest("CLI-0001", "Doublon", null, null, null, null,
                null, null, null, null), 409);
        ApiError invalid = call(POST(ApiRoutes.CUSTOMERS), a.token(), new SaveCustomerRequest(null, " ", null, null, "x", null,
                null, null, new BigDecimal("-1"), null), 400, ApiError.class);
        assertThat(invalid.fieldErrors()).containsKeys("name", "email", "creditLimit");

        SupplierDto supplier = call(POST(ApiRoutes.SUPPLIERS), a.token(), new SaveSupplierRequest(null, "Brasseries du Cameroun",
                "M. Ngando", null, null, null, "Douala", null, null), 201, SupplierDto.class);
        assertThat(supplier.code()).isEqualTo("FRN-0001");

        List<CustomerDto> seenByB = call(GET(ApiRoutes.CUSTOMERS), b.token(), null, 200, new TypeReference<>() { });
        assertThat(seenByB).isEmpty();
        perform(GET(ApiRoutes.CUSTOMERS + "/" + first.id()), b.token(), null, 404);
        perform(PUT(ApiRoutes.SUPPLIERS + "/" + supplier.id()), b.token(), new SaveSupplierRequest(null, "Piraté", null, null,
                null, null, null, null, null), 404);
        // Le premier client de B reçoit lui aussi CLI-0001 : la numérotation est propre à chaque entreprise.
        CustomerDto bFirst = call(POST(ApiRoutes.CUSTOMERS), b.token(), new SaveCustomerRequest(null, "Client B", null, null,
                null, null, null, null, null, null), 201, CustomerDto.class);
        assertThat(bFirst.code()).isEqualTo("CLI-0001");
    }

    @Test
    void stockMovementsTransfersAndInventoryFollowTheRules() throws Exception {
        Tenant a = newTenant("STA");
        Tenant b = newTenant("STB");
        AgencyDto agency = call(POST(ApiRoutes.AGENCIES), a.token(), new SaveAgencyRequest("DLA", "Douala", "Douala", null),
                201, AgencyDto.class);
        WarehouseDto main = call(POST(ApiRoutes.WAREHOUSES), a.token(), new SaveWarehouseRequest("mag", "Magasin central",
                agency.id()), 201, WarehouseDto.class);
        WarehouseDto shop = call(POST(ApiRoutes.WAREHOUSES), a.token(), new SaveWarehouseRequest("BTQ", "Boutique",
                agency.id()), 201, WarehouseDto.class);
        assertThat(main.code()).isEqualTo("MAG");

        CategoryDto drinks = call(POST(ApiRoutes.CATEGORIES), a.token(), new SaveCategoryRequest("Boissons"), 201, CategoryDto.class);
        perform(POST(ApiRoutes.CATEGORIES), a.token(), new SaveCategoryRequest("boissons"), 409);
        ProductDto water = call(POST(ApiRoutes.PRODUCTS), a.token(), new SaveProductRequest(null, "6151100000017", "Eau minérale 1,5 L",
                null, drinks.id(), "Supermont", "bouteille", new BigDecimal("250"), new BigDecimal("400"), new BigDecimal("19.25"),
                new BigDecimal("20"), true), 201, ProductDto.class);
        assertThat(water.sku()).isEqualTo("ART-0001");
        perform(POST(ApiRoutes.PRODUCTS), a.token(), new SaveProductRequest(null, "6151100000017", "Autre", null, null, null,
                null, null, null, null, null, true), 409);

        // Entrée de 100, sortie de 30.
        call(POST(ApiRoutes.STOCK_OPERATIONS), a.token(), new StockOperationRequest("ENTRY", water.id(), main.id(),
                new BigDecimal("100"), new BigDecimal("250"), "BL-001", null), 201, MovementDto.class);
        MovementDto exit = call(POST(ApiRoutes.STOCK_OPERATIONS), a.token(), new StockOperationRequest("EXIT", water.id(), main.id(),
                new BigDecimal("30"), null, null, "Consommation interne"), 201, MovementDto.class);
        assertThat(exit.balance()).isEqualByComparingTo("70");
        assertThat(exit.quantity()).isEqualByComparingTo("-30");

        // Stock négatif refusé par défaut, et rien n'est écrit.
        ApiError insufficient = call(POST(ApiRoutes.STOCK_OPERATIONS), a.token(), new StockOperationRequest("EXIT", water.id(),
                main.id(), new BigDecimal("71"), null, null, null), 422, ApiError.class);
        assertThat(insufficient.code()).isEqualTo("INSUFFICIENT_STOCK");
        // Produit abîmé : motif obligatoire.
        ApiError noReason = call(POST(ApiRoutes.STOCK_OPERATIONS), a.token(), new StockOperationRequest("DAMAGED", water.id(),
                main.id(), BigDecimal.ONE, null, null, null), 400, ApiError.class);
        assertThat(noReason.fieldErrors()).containsKey("reason");

        // Transfert atomique : 50 vers la boutique.
        List<MovementDto> transfer = call(POST(ApiRoutes.STOCK_TRANSFERS), a.token(), new TransferRequest(water.id(), main.id(),
                shop.id(), new BigDecimal("50"), "Réassort"), 201, new TypeReference<>() { });
        assertThat(transfer).hasSize(2);
        assertThat(transfer.get(0).reference()).isEqualTo(transfer.get(1).reference());
        // Transfert impossible (stock insuffisant) : aucun des deux entrepôts ne bouge.
        perform(POST(ApiRoutes.STOCK_TRANSFERS), a.token(), new TransferRequest(water.id(), main.id(), shop.id(),
                new BigDecimal("21"), null), 422);
        List<StockLevelDto> levels = call(GET(ApiRoutes.STOCK_LEVELS), a.token(), null, 200, new TypeReference<>() { });
        assertThat(levels).extracting(StockLevelDto::warehouseName, l -> l.quantity().intValue())
                .containsExactlyInAnyOrder(org.assertj.core.groups.Tuple.tuple("Magasin central", 20),
                        org.assertj.core.groups.Tuple.tuple("Boutique", 50));

        // Inventaire de la boutique : 47 comptés → ajustement de -3.
        InventoryResult inventory = call(POST(ApiRoutes.STOCK_INVENTORIES), a.token(), new InventoryRequest(shop.id(),
                List.of(new InventoryLine(water.id(), new BigDecimal("47"))), "Inventaire mensuel"), 201, InventoryResult.class);
        assertThat(inventory.adjustedLines()).isEqualTo(1);
        assertThat(inventory.valueDifference()).isEqualByComparingTo("-750");

        ProductDto after = call(GET(ApiRoutes.PRODUCTS), a.token(), null, 200, new TypeReference<List<ProductDto>>() { })
                .getFirst();
        assertThat(after.stock()).isEqualByComparingTo("67");
        StockOverview overview = call(GET(ApiRoutes.STOCK_OVERVIEW), a.token(), null, 200, StockOverview.class);
        assertThat(overview.totalValue()).isEqualByComparingTo("16750");
        assertThat(overview.trackedProducts()).isEqualTo(1);

        PageResponse<MovementDto> history = call(GET(ApiRoutes.STOCK_MOVEMENTS + "?productId=" + water.id()), a.token(), null,
                200, new TypeReference<>() { });
        assertThat(history.totalItems()).isEqualTo(5);
        assertThat(history.items().getFirst().kind()).isEqualTo("ADJUSTMENT");
        assertThat(history.items().getFirst().userEmail()).isEqualTo(a.adminEmail());

        // Politique de l'entreprise : le stock négatif peut être autorisé explicitement.
        call(PUT(ApiRoutes.STOCK_POLICY), a.token(), new com.csme.shared.dto.StockDtos.StockPolicy(true), 200,
                com.csme.shared.dto.StockDtos.StockPolicy.class);
        MovementDto negative = call(POST(ApiRoutes.STOCK_OPERATIONS), a.token(), new StockOperationRequest("EXIT", water.id(),
                main.id(), new BigDecimal("25"), null, null, null), 201, MovementDto.class);
        assertThat(negative.balance()).isEqualByComparingTo("-5");
        call(PUT(ApiRoutes.STOCK_POLICY), a.token(), new com.csme.shared.dto.StockDtos.StockPolicy(false), 200,
                com.csme.shared.dto.StockDtos.StockPolicy.class);
        call(POST(ApiRoutes.STOCK_OPERATIONS), a.token(), new StockOperationRequest("ENTRY", water.id(), main.id(),
                new BigDecimal("25"), null, null, null), 201, MovementDto.class);

        // Un entrepôt non vide ne peut pas être fermé.
        perform(PATCH(ApiRoutes.WAREHOUSES + "/" + shop.id() + "/active"), a.token(),
                new com.csme.shared.dto.CompanyDtos.SetActiveRequest(false), 422);

        // Isolation : B ne voit rien et ne peut pas mouvementer le produit de A.
        List<ProductDto> productsOfB = call(GET(ApiRoutes.PRODUCTS), b.token(), null, 200, new TypeReference<>() { });
        assertThat(productsOfB).isEmpty();
        perform(POST(ApiRoutes.STOCK_OPERATIONS), b.token(), new StockOperationRequest("ENTRY", water.id(), main.id(),
                BigDecimal.TEN, null, null, null), 404);
        PageResponse<MovementDto> historyOfB = call(GET(ApiRoutes.STOCK_MOVEMENTS), b.token(), null, 200, new TypeReference<>() { });
        assertThat(historyOfB.totalItems()).isZero();
    }
}
