package com.csme.server.api;

import com.csme.server.application.CatalogService;
import com.csme.server.infrastructure.security.RequiresPermission;
import com.csme.shared.api.ApiRoutes;
import com.csme.shared.dto.CatalogDtos.CategoryDto;
import com.csme.shared.dto.CatalogDtos.ProductDto;
import com.csme.shared.dto.CatalogDtos.SaveCategoryRequest;
import com.csme.shared.dto.CatalogDtos.SaveProductRequest;
import com.csme.shared.dto.CompanyDtos.SetActiveRequest;
import com.csme.shared.security.Action;
import com.csme.shared.security.ErpModule;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CatalogController {

    private final CatalogService catalog;

    public CatalogController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @RequiresPermission(module = ErpModule.PRODUCTS, action = Action.VIEW)
    @GetMapping(ApiRoutes.CATEGORIES)
    public List<CategoryDto> categories() {
        return catalog.categories();
    }

    @RequiresPermission(module = ErpModule.PRODUCTS, action = Action.CREATE)
    @PostMapping(ApiRoutes.CATEGORIES)
    @ResponseStatus(HttpStatus.CREATED)
    public CategoryDto createCategory(@RequestBody SaveCategoryRequest request) {
        return catalog.createCategory(request);
    }

    @RequiresPermission(module = ErpModule.PRODUCTS, action = Action.UPDATE)
    @PutMapping(ApiRoutes.CATEGORIES + "/{id}")
    public CategoryDto renameCategory(@PathVariable UUID id, @RequestBody SaveCategoryRequest request) {
        return catalog.renameCategory(id, request);
    }

    @RequiresPermission(module = ErpModule.PRODUCTS, action = Action.DELETE)
    @DeleteMapping(ApiRoutes.CATEGORIES + "/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteCategory(@PathVariable UUID id) {
        catalog.deleteCategory(id);
    }

    @RequiresPermission(module = ErpModule.PRODUCTS, action = Action.VIEW)
    @GetMapping(ApiRoutes.PRODUCTS)
    public List<ProductDto> products() {
        return catalog.products();
    }

    @RequiresPermission(module = ErpModule.PRODUCTS, action = Action.CREATE)
    @PostMapping(ApiRoutes.PRODUCTS)
    @ResponseStatus(HttpStatus.CREATED)
    public ProductDto createProduct(@RequestBody SaveProductRequest request) {
        return catalog.createProduct(request);
    }

    @RequiresPermission(module = ErpModule.PRODUCTS, action = Action.UPDATE)
    @PutMapping(ApiRoutes.PRODUCTS + "/{id}")
    public ProductDto updateProduct(@PathVariable UUID id, @RequestBody SaveProductRequest request) {
        return catalog.updateProduct(id, request);
    }

    @RequiresPermission(module = ErpModule.PRODUCTS, action = Action.UPDATE)
    @PatchMapping(ApiRoutes.PRODUCTS + "/{id}/active")
    public ProductDto setProductActive(@PathVariable UUID id, @RequestBody SetActiveRequest request) {
        return catalog.setProductActive(id, request != null && request.active());
    }
}
