package iuh.fit.fashionwebsite.service.product;

import iuh.fit.fashionwebsite.dto.ProductSizeRange;
import iuh.fit.fashionwebsite.dto.request.ProductFilterRequest;
import iuh.fit.fashionwebsite.dto.request.ProductUpdateRequest;
import iuh.fit.fashionwebsite.dto.response.ProductResponse;
import iuh.fit.fashionwebsite.entity.*;
import iuh.fit.fashionwebsite.mapper.ProductMapperImpl;
import iuh.fit.fashionwebsite.mapper.CategoryMapperImpl;
import iuh.fit.fashionwebsite.service.category.CategoryService;
import iuh.fit.fashionwebsite.service.category.CategoryServiceImpl;
import iuh.fit.fashionwebsite.dto.request.CategoryCreationRequest;
import iuh.fit.fashionwebsite.dto.request.CategoryUpdateRequest;
import iuh.fit.fashionwebsite.repository.CategoryRepository;
import iuh.fit.fashionwebsite.repository.ProductRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import java.math.BigDecimal;
import java.util.List;

import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:catalog;MODE=MariaDB;DB_CLOSE_DELAY=-1",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
}, showSql = false)
@Import({ProductAssetUpdateService.class, ProductPricingService.class, ProductServiceImpl.class, ProductMapperImpl.class, CategoryServiceImpl.class, CategoryMapperImpl.class})
class ProductFilterIntegrationTest {
    @Autowired EntityManager em;
    @Autowired ProductService service;
    @Autowired ProductRepository products;
    @Autowired CategoryRepository categories;
    @Autowired CategoryService categoryService;
    @MockitoBean private iuh.fit.fashionwebsite.service.ai.UserUnderstandingService userUnderstandingService;
    @MockitoBean private iuh.fit.fashionwebsite.service.ai.ProductCatalogCache productCatalogCache;
    Category parent;
    Category child;
    Product shirt;

    @Test
    void newProductsUseCreatedAtWindowAndExcludeInactiveOrFutureProducts() {
        var recent = product("Recent", "recent", 100000, child, true);
        var old = product("Old", "old", 100000, child, true);
        var future = product("Future", "future", 100000, child, true);
        var now = java.time.LocalDateTime.now();
        em.createNativeQuery("UPDATE products SET created_at=:date WHERE id=:id")
                .setParameter("date",now.minusDays(45)).setParameter("id",recent.getId()).executeUpdate();
        em.createNativeQuery("UPDATE products SET created_at=:date WHERE id=:id")
                .setParameter("date",now.minusDays(61)).setParameter("id",old.getId()).executeUpdate();
        em.createNativeQuery("UPDATE products SET created_at=:date WHERE id=:id")
                .setParameter("date",now.plusDays(1)).setParameter("id",future.getId()).executeUpdate();
        em.clear();
        var result=service.getNew(new ProductFilterRequest(),60);
        assertEquals(2,result.size());
        assertEquals(List.of(shirt.getId(),recent.getId()),result.stream().map(ProductResponse::getId).toList());
        assertTrue(result.getFirst().getIsNew());
        assertTrue(service.getById(recent.getId()).getIsNew());
        assertFalse(service.getById(old.getId()).getIsNew());
        assertFalse(service.getById(future.getId()).getIsNew());
        assertThrows(iuh.fit.fashionwebsite.exception.AppException.class,()->service.getNew(new ProductFilterRequest(),0));
        assertThrows(iuh.fit.fashionwebsite.exception.AppException.class,()->service.getNew(new ProductFilterRequest(),366));
    }

    @Test
    void categoryDeleteKeepsRowAndSlugAndCannotBeReactivatedThroughUpdate() {
        Category empty=categories.save(Category.builder().name("Archive").slug("archive-category").isActive(true).build());
        Long id=empty.getId(); categoryService.delete(id); em.flush(); em.clear();
        assertTrue(categories.findById(id).isEmpty());
        assertEquals(1L,((Number)em.createNativeQuery("SELECT COUNT(*) FROM categories WHERE id=:id AND deleted_at IS NOT NULL AND is_active=false")
                .setParameter("id",id).getSingleResult()).longValue());
        CategoryCreationRequest duplicate=CategoryCreationRequest.builder().name("Another").slug("archive-category").build();
        assertThrows(iuh.fit.fashionwebsite.exception.AppException.class,()->categoryService.create(duplicate));
        var request=new CategoryUpdateRequest(); request.setIsActive(true);
        assertThrows(iuh.fit.fashionwebsite.exception.AppException.class,()->categoryService.update(id,request));
    }

    @BeforeEach
    void setup() {
        parent = categories.save(Category.builder().name("Nam").isActive(true).build());
        child = categories.save(Category.builder().name("Áo polo").isActive(true).parentCategory(parent).build());
        shirt = product("Polo Cotton", "polo-cotton", 200000, child, true);
        variant(shirt, "M", "Đen", 5, true);
        variant(shirt, "L", "Trắng", 5, true);
        product("Ẩn", "hidden", 100000, child, false);
        em.flush();
    }

    @Test
    void filtersDescendantsAndInclusivePriceAndReturnsImageDto() {
        ProductImage image = ProductImage.builder().product(shirt).imageUrl("https://example.test/shirt.jpg")
                .isMain(true).displayOrder(0).build();
        em.persist(image);
        em.flush();
        em.clear();
        ProductFilterRequest filter = new ProductFilterRequest();
        filter.setCategoryId(parent.getId());
        filter.setMinPrice(new BigDecimal("200000"));
        filter.setMaxPrice(new BigDecimal("200000"));
        var result = service.search(filter);
        assertEquals(1, result.size());
        assertEquals(shirt.getId(), result.getFirst().getId());
        assertEquals("https://example.test/shirt.jpg", result.getFirst().getProductImages().getFirst().getImageUrl());
        assertEquals(2, result.getFirst().getVariants().size());
    }

    @Test
    void persistsAndClearsTheSizeGuideWithoutChangingOlderUpdates() {
        var row = new ProductSizeRange("M", new BigDecimal("166"), new BigDecimal("173"),
                new BigDecimal("61"), new BigDecimal("69"));
        var request = new ProductUpdateRequest();
        request.setSizeGuide(List.of(row));
        service.update(shirt.getId(), request);
        em.flush();
        em.clear();
        assertEquals(List.of(row), service.getById(shirt.getId()).getSizeGuide());
        assertEquals(List.of(row), service.search(new ProductFilterRequest()).getFirst().getSizeGuide());

        service.update(shirt.getId(), new ProductUpdateRequest());
        assertEquals(List.of(row), service.getById(shirt.getId()).getSizeGuide());

        request.setSizeGuide(List.of());
        service.update(shirt.getId(), request);
        em.flush();
        em.clear();
        assertEquals(List.of(), service.getById(shirt.getId()).getSizeGuide());
    }

    @Test
    void sizeAndColorMustMatchSameAvailableVariant() {
        ProductFilterRequest filter = new ProductFilterRequest();
        filter.setSize("M"); filter.setColor("Trắng");
        assertTrue(service.search(filter).isEmpty());
        filter.setColor(" đen ");
        assertEquals(1, service.search(filter).size());
    }

    @Test
    void excludesSoldOutAndInactiveVariantsAndNormalizesDoubleXL() {
        variant(shirt, "S", "Đỏ", 0, true);
        variant(shirt, "XL", "Đỏ", 5, false);
        variant(shirt, "XXL", "Đỏ", 2, true);
        ProductFilterRequest filter = new ProductFilterRequest();
        filter.setSize("S"); assertTrue(service.search(filter).isEmpty());
        filter.setSize("XL"); assertTrue(service.search(filter).isEmpty());
        filter.setSize("2xl"); filter.setColor("Đỏ");
        assertEquals(1, service.search(filter).size());
    }

    @Test
    void combinesKeywordCategoryPriceAndVariantAndDoesNotDuplicateProducts() {
        variant(shirt, "M", "Đen", 2, true);
        ProductFilterRequest filter = new ProductFilterRequest();
        filter.setCategoryId(parent.getId()); filter.setKeyword("cotton");
        filter.setSize("m"); filter.setColor("Đen");
        filter.setMaxPrice(new BigDecimal("200000"));
        assertEquals(1, service.search(filter).size());
        filter.setMaxPrice(new BigDecimal("199999"));
        assertTrue(service.search(filter).isEmpty());
    }

    @Test
    void sortsAndTreatsWildcardAsLiteralAndRejectsInvalidRange() {
        Product other = product("Polo 100% Cotton", "percent", 100000, child, true);
        ProductFilterRequest filter = new ProductFilterRequest();
        filter.setSort("price-asc");
        assertEquals(other.getId(), service.search(filter).getFirst().getId());
        filter.setKeyword("%");
        assertEquals(1, service.search(filter).size());
        filter.setMinPrice(new BigDecimal("10")); filter.setMaxPrice(BigDecimal.ONE);
        assertThrows(iuh.fit.fashionwebsite.exception.AppException.class, () -> service.search(filter));
    }

    @Test
    void hidesInactiveCategoriesAndSoftDeletedProducts() {
        child.setIsActive(false); categories.save(child);
        assertTrue(service.search(new ProductFilterRequest()).isEmpty());
        child.setIsActive(true); categories.save(child);
        service.delete(shirt.getId()); em.flush(); em.clear();
        assertTrue(service.search(new ProductFilterRequest()).isEmpty());
    }

    @Test
    void pagesCombinedFiltersAndReturnsTotalsWithoutDuplicateRows() {
        product("Other cotton", "other-cotton", 180000, child, true);
        var filter = new ProductFilterRequest();
        filter.setCategoryId(parent.getId()); filter.setKeyword("cotton"); filter.setSort("price-asc");
        var first = service.searchPage(filter, 0, 1);
        var second = service.searchPage(filter, 1, 1);
        assertEquals(2, first.getTotalElements());
        assertEquals(2, first.getTotalPages());
        assertEquals(1, first.getContent().size());
        assertNotEquals(first.getContent().getFirst().getId(), second.getContent().getFirst().getId());
        assertThrows(iuh.fit.fashionwebsite.exception.AppException.class, () -> service.searchPage(filter, -1, 10));
        assertThrows(iuh.fit.fashionwebsite.exception.AppException.class, () -> service.searchPage(filter, 0, 101));
    }

    @Test
    void createsVariantsAndImagesInDatabaseAndReturnsThemInDetail() {
        var request = new iuh.fit.fashionwebsite.dto.request.ProductCreationRequest();
        request.setName("New shirt"); request.setSlug("new-shirt"); request.setCategoryId(child.getId());
        request.setBasePrice(new BigDecimal("250000"));
        var variant = new iuh.fit.fashionwebsite.dto.request.ProductCreationRequest.VariantInput();
        variant.setColor("Black"); variant.setSize("m"); variant.setPrice(new BigDecimal("260000")); variant.setStockQuantity(7);
        request.setVariants(java.util.List.of(variant));
        var image = new iuh.fit.fashionwebsite.dto.request.ProductCreationRequest.ImageInput();
        image.setImageUrl("https://example.test/new.jpg"); image.setVariantIndex(0);
        request.setImages(java.util.List.of(image));
        var created = service.create(request);
        em.flush(); em.clear();
        var detail = service.getById(created.getId());
        assertEquals("M", detail.getVariants().getFirst().getSize());
        assertEquals(7, detail.getVariants().getFirst().getStockQuantity());
        assertEquals(detail.getVariants().getFirst().getId(), detail.getProductImages().getFirst().getVariantId());
        assertTrue(detail.getProductImages().getFirst().getIsMain());
    }

    @Test
    void onlyActiveInDateProductOffersReachProductResponse() {
        var now = java.time.LocalDateTime.now();
        var active = offer(10, null, true, now.minusDays(1), now.plusDays(1));
        offer(90, null, true, now.minusDays(2), now.minusDays(1));
        offer(95, null, false, now.minusDays(1), now.plusDays(1));
        offer(99, null, true, now.plusDays(1), now.plusDays(2));
        em.flush(); em.clear();
        var result = service.getById(shirt.getId());
        assertEquals(active.getId(), result.getBestOffer().getId());
        assertEquals(0, new BigDecimal("180000").compareTo(result.getDiscountedPrice()));
        active = em.find(SpecialOffer.class, active.getId()); active.setIsActive(false);
        em.flush(); em.clear();
        assertNull(service.getById(shirt.getId()).getBestOffer());
    }

    private SpecialOffer offer(Integer percent, BigDecimal amount, boolean active,
                               java.time.LocalDateTime start, java.time.LocalDateTime end) {
        var offer = SpecialOffer.builder().title("Test offer").offerType("PRODUCT").discountPercent(percent)
                .discountAmount(amount).isActive(active).startDate(start).endDate(end).build();
        em.persist(offer);
        em.persist(SpecialOfferProduct.builder().specialOffer(offer).product(shirt).build());
        return offer;
    }

    @Test
    void updatesImagesAndVariantsWithoutReplacingExistingSkuOrDeletingRetiredVariant() {
        em.flush(); em.clear();
        var managed = products.findById(shirt.getId()).orElseThrow();
        var oldVariants = managed.getVariants();
        assertEquals(2, oldVariants.size());
        var keep = oldVariants.getFirst(); var retireId = oldVariants.getLast().getId();
        String oldSku = keep.getSku();
        var oldImage = ProductImage.builder().product(managed).imageUrl("https://example.test/old.jpg")
                .isMain(true).displayOrder(0).productVariant(keep).build();
        em.persist(oldImage); managed.getImages().add(oldImage); em.flush();
        var request = new ProductUpdateRequest();
        var row = new ProductUpdateRequest.VariantInput();
        row.setId(keep.getId()); row.setColor(keep.getColor()); row.setSize(keep.getSize());
        row.setPrice(new BigDecimal("225000")); row.setStockQuantity(9); row.setIsActive(true);
        row.setPackageWeight(350);
        var added = new ProductUpdateRequest.VariantInput();
        added.setColor("Purple"); added.setSize("2XL"); added.setPrice(new BigDecimal("250000")); added.setStockQuantity(3);
        request.setVariants(java.util.List.of(row, added));
        var replacement = new ProductUpdateRequest.ImageInput();
        replacement.setId(oldImage.getId()); replacement.setImageUrl("https://example.test/replaced.jpg"); replacement.setVariantIndex(0);
        var newImage = new ProductUpdateRequest.ImageInput();
        newImage.setImageUrl("https://example.test/purple.jpg"); newImage.setVariantIndex(1);
        request.setImages(java.util.List.of(newImage, replacement));
        service.update(shirt.getId(), request); em.flush(); em.clear();
        var saved = products.findById(shirt.getId()).orElseThrow();
        var existing = saved.getVariants().stream().filter(v -> v.getId().equals(keep.getId())).findFirst().orElseThrow();
        assertEquals(oldSku, existing.getSku()); assertEquals(9, existing.getStockQuantity());
        assertEquals(350, existing.getPackageWeight());
        assertFalse(em.find(ProductVariant.class, retireId).getIsActive());
        assertEquals(3, saved.getVariants().size());
        assertEquals("https://example.test/purple.jpg", saved.getImages().getFirst().getImageUrl());
        assertEquals("XXL", saved.getImages().getFirst().getProductVariant().getSize());
        assertTrue(saved.getImages().getFirst().getIsMain());
        assertEquals("https://example.test/replaced.jpg", em.find(ProductImage.class, oldImage.getId()).getImageUrl());
        assertFalse(em.find(ProductImage.class, oldImage.getId()).getIsMain());
        var detail = service.getById(shirt.getId());
        assertEquals(350, detail.getVariants().stream().filter(v -> v.getId().equals(keep.getId())).findFirst().orElseThrow().getPackageWeight());
    }

    @Test
    void replacingImageListDeletesRemovedDatabaseImages() {
        var managed = products.findById(shirt.getId()).orElseThrow();
        var old = ProductImage.builder().product(managed).imageUrl("https://example.test/remove.jpg").isMain(true).displayOrder(0).build();
        em.persist(old); managed.getImages().add(old); em.flush();
        Long oldId = old.getId();
        var request = new ProductUpdateRequest(); var next = new ProductUpdateRequest.ImageInput();
        next.setImageUrl("https://example.test/next.jpg"); request.setImages(java.util.List.of(next));
        service.update(shirt.getId(), request); em.flush(); em.clear();
        assertNull(em.find(ProductImage.class, oldId));
        assertEquals("https://example.test/next.jpg", service.getById(shirt.getId()).getProductImages().getFirst().getImageUrl());
    }

    @Test
    void rejectsCrossProductVariantAndImageIdsAndDuplicateSizeAliases() {
        var request = new ProductUpdateRequest(); var row = new ProductUpdateRequest.VariantInput();
        row.setId(999999L); row.setColor("Black"); row.setSize("M"); row.setPrice(BigDecimal.TEN); row.setStockQuantity(1);
        request.setVariants(java.util.List.of(row));
        assertThrows(iuh.fit.fashionwebsite.exception.AppException.class, () -> service.update(shirt.getId(), request));
        request.setVariants(null); var image = new ProductUpdateRequest.ImageInput();
        image.setId(999999L); image.setImageUrl("https://example.test/wrong.jpg"); request.setImages(java.util.List.of(image));
        assertThrows(iuh.fit.fashionwebsite.exception.AppException.class, () -> service.update(shirt.getId(), request));
    }

    @Test
    void managerOptionsComeFromPersistedVariants() {
        var options = service.getOptions();
        assertTrue(options.get("colors").contains("Đen"));
        assertTrue(options.get("sizes").contains("M"));
    }

    private Product product(String name, String slug, int price, Category category, boolean active) {
        return products.save(Product.builder().name(name).slug(slug).basePrice(BigDecimal.valueOf(price))
                .category(category).isActive(active).build());
    }

    private void variant(Product product, String size, String color, int stock, boolean active) {
        em.persist(ProductVariant.builder().product(product).size(size).color(color)
                .stockQuantity(stock).isActive(active).price(product.getBasePrice()).build());
        em.flush();
    }
}
