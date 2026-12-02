package com.csme.shared.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Catalogue : catégories et produits. */
public final class CatalogDtos {

    private CatalogDtos() {
    }

    public record CategoryDto(UUID id, String name, long productCount) {
    }

    public record SaveCategoryRequest(String name) {
    }

    /** {@code stock} : quantité totale tous entrepôts confondus. */
    public record ProductDto(UUID id, String sku, String barcode, String name, String description, UUID categoryId,
                             String categoryName, String brand, String unit, BigDecimal purchasePrice, BigDecimal salePrice,
                             BigDecimal taxRate, BigDecimal minStock, boolean trackStock, boolean active, BigDecimal stock,
                             Instant createdAt) {

        public boolean lowStock() {
            return trackStock && stock != null && minStock != null && stock.compareTo(minStock) <= 0;
        }
    }

    /** Référence (SKU) facultative : attribuée automatiquement (ART-0001…) si vide. */
    public record SaveProductRequest(String sku, String barcode, String name, String description, UUID categoryId,
                                     String brand, String unit, BigDecimal purchasePrice, BigDecimal salePrice,
                                     BigDecimal taxRate, BigDecimal minStock, Boolean trackStock) {
    }

    public record ProductRef(UUID id, String sku, String name, String unit) {
    }
}
