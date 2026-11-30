package iuh.fit.fashionwebsite.service.ai;

import iuh.fit.fashionwebsite.dto.internal.ProductVectorCacheItem;
import iuh.fit.fashionwebsite.dto.internal.ProductVectorCatalogCache;
import iuh.fit.fashionwebsite.dto.internal.UserAiProfileCache;
import iuh.fit.fashionwebsite.dto.response.ProductResponse;
import iuh.fit.fashionwebsite.dto.response.ai.ProductAiMetadataResponse;
import iuh.fit.fashionwebsite.dto.response.ai.RecommendedProductAiResponse;
import iuh.fit.fashionwebsite.dto.response.ai.UserAiProfileResponse;
import iuh.fit.fashionwebsite.dto.response.review.ProductScoreResponse;
import iuh.fit.fashionwebsite.entity.Category;
import iuh.fit.fashionwebsite.entity.Product;
import iuh.fit.fashionwebsite.entity.ProductAiMetadata;
import iuh.fit.fashionwebsite.entity.User;
import iuh.fit.fashionwebsite.entity.UserAiProfile;
import iuh.fit.fashionwebsite.mapper.ProductMapper;
import iuh.fit.fashionwebsite.repository.CartRepository;
import iuh.fit.fashionwebsite.repository.ProductAiMetadataRepository;
import iuh.fit.fashionwebsite.repository.ProductRepository;
import iuh.fit.fashionwebsite.repository.ProductVariantRepository;
import iuh.fit.fashionwebsite.repository.UserAiProfileRepository;
import iuh.fit.fashionwebsite.repository.UserBehaviorRepository;
import iuh.fit.fashionwebsite.repository.UserRepository;
import iuh.fit.fashionwebsite.service.ai.impl.UserUnderstandingServiceImpl;
import iuh.fit.fashionwebsite.service.user.UserBehaviorService;
import iuh.fit.fashionwebsite.util.VectorUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserUnderstandingServiceImplTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private UserBehaviorService userBehaviorService;
    @Mock
    private UserBehaviorRepository userBehaviorRepository;
    @Mock
    private ProductRepository productRepository;
    @Mock
    private ProductVariantRepository productVariantRepository;
    @Mock
    private ProductMapper productMapper;
    @Mock
    private CartRepository cartRepository;
    @Mock
    private UserAiProfileRepository userAiProfileRepository;
    @Mock
    private ProductAiMetadataRepository productAiMetadataRepository;
    @Mock
    private EmbeddingModel embeddingModel;
    @Mock
    private RedisTemplate<String, Object> redisTemplate;
    @Mock
    private ValueOperations<String, Object> valueOperations;

    @InjectMocks
    private UserUnderstandingServiceImpl userUnderstandingService;

    private User user;
    private float[] userVec;
    private float[] closeVec;
    private float[] farVec;
    private Product productClose;
    private Product productFar;
    private ProductAiMetadata metaClose;
    private ProductAiMetadata metaFar;

    @BeforeEach
    void setUp() {
        user = User.builder()
                .id(1L)
                .username("khachhang1")
                .fullname("Nguyen Van A")
                .build();

        userVec = new float[]{1.0f, 0.0f, 0.0f};
        closeVec = new float[]{0.9f, 0.1f, 0.0f};
        farVec = new float[]{0.0f, 1.0f, 0.0f};

        Category category = Category.builder().id(10L).name("Áo thun").build();

        productClose = Product.builder()
                .id(101L)
                .name("Áo thun Minimalist")
                .slug("ao-thun-minimalist")
                .basePrice(BigDecimal.valueOf(300000))
                .category(category)
                .isActive(true)
                .build();

        productFar = Product.builder()
                .id(102L)
                .name("Áo khoác Streetwear")
                .slug("ao-khoac-streetwear")
                .basePrice(BigDecimal.valueOf(500000))
                .category(category)
                .isActive(true)
                .build();

        metaClose = ProductAiMetadata.builder()
                .id(1L)
                .product(productClose)
                .detectedStyle("Minimalist")
                .embeddingVector(VectorUtils.toJson(closeVec))
                .build();

        metaFar = ProductAiMetadata.builder()
                .id(2L)
                .product(productFar)
                .detectedStyle("Streetwear")
                .embeddingVector(VectorUtils.toJson(farVec))
                .build();
    }

    @Test
    void recommendPersonalizedProducts_usesExistingProfileWithoutLockOrSave_whenFreshAndCacheMiss() {
        UserAiProfile freshProfile = UserAiProfile.builder()
                .id(10L)
                .user(user)
                .personaText("Persona fresh")
                .embeddingVector(VectorUtils.toJson(userVec))
                .lastCalculatedAt(LocalDateTime.now())
                .build();

        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("ai:user:profile:1")).thenReturn(null);
        when(valueOperations.get("ai:products:vectors")).thenReturn(null);
        when(userAiProfileRepository.findByUserId(1L)).thenReturn(Optional.of(freshProfile));
        when(productAiMetadataRepository.findAllActiveWithEmbedding()).thenReturn(List.of(metaFar, metaClose));
        when(productRepository.findById(101L)).thenReturn(Optional.of(productClose));
        when(productRepository.findById(102L)).thenReturn(Optional.of(productFar));
        when(productMapper.toResponse(any(Product.class))).thenReturn(ProductResponse.builder()
                .productImages(Collections.emptyList())
                .variants(Collections.emptyList())
                .build());

        List<RecommendedProductAiResponse> recommendations = userUnderstandingService.recommendPersonalizedProducts(1L, 8);

        assertEquals(2, recommendations.size());
        assertEquals(101L, recommendations.get(0).getProductId());
        assertEquals(102L, recommendations.get(1).getProductId());
        verify(userAiProfileRepository, never()).findByUserIdForUpdate(any());
        verify(userAiProfileRepository, never()).save(any());
        verify(valueOperations).set(eq("ai:user:profile:1"), any(UserAiProfileCache.class), any(Duration.class));
        verify(valueOperations).set(eq("ai:products:vectors"), any(ProductVectorCatalogCache.class), any(Duration.class));
    }

    @Test
    void recommendPersonalizedProducts_readsDirectlyFromRedisWithoutAiTablesQueries_whenCacheHit() {
        UserAiProfileCache cachedUser = UserAiProfileCache.builder()
                .userId(1L)
                .personaText("Persona cached")
                .embeddingVector(VectorUtils.toJson(userVec))
                .lastCalculatedAt(LocalDateTime.now())
                .build();

        ProductVectorCatalogCache cachedCatalog = ProductVectorCatalogCache.builder()
                .items(List.of(
                        ProductVectorCacheItem.builder()
                                .productId(102L)
                                .detectedStyle("Streetwear")
                                .embeddingVector(VectorUtils.toJson(farVec))
                                .build(),
                        ProductVectorCacheItem.builder()
                                .productId(101L)
                                .detectedStyle("Minimalist")
                                .embeddingVector(VectorUtils.toJson(closeVec))
                                .build()
                ))
                .build();

        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("ai:user:profile:1")).thenReturn(cachedUser);
        when(valueOperations.get("ai:products:vectors")).thenReturn(cachedCatalog);
        when(productRepository.findById(101L)).thenReturn(Optional.of(productClose));
        when(productMapper.toResponse(productClose)).thenReturn(ProductResponse.builder()
                .productImages(Collections.emptyList())
                .variants(Collections.emptyList())
                .build());

        List<RecommendedProductAiResponse> recommendations = userUnderstandingService.recommendPersonalizedProducts(1L, 1);

        assertEquals(1, recommendations.size());
        assertEquals(101L, recommendations.get(0).getProductId());
        verifyNoInteractions(userAiProfileRepository);
        verifyNoInteractions(productAiMetadataRepository);
        verify(productRepository).findById(101L);
        verify(productRepository, never()).findById(102L);
    }

    @Test
    void getProfile_returnsFromRedisCache_whenCacheHit() {
        UserAiProfileCache cachedUser = UserAiProfileCache.builder()
                .userId(1L)
                .personaText("Persona cached")
                .topStyles("Minimalist (100%)")
                .embeddingVector(VectorUtils.toJson(userVec))
                .lastCalculatedAt(LocalDateTime.now())
                .build();

        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("ai:user:profile:1")).thenReturn(cachedUser);

        UserAiProfileResponse response = userUnderstandingService.getProfile(1L);

        assertEquals(1L, response.getUserId());
        assertEquals("Persona cached", response.getPersonaText());
        assertTrue(response.isHasEmbedding());
        verifyNoInteractions(userAiProfileRepository);
    }

    @Test
    void recommendPersonalizedProducts_refreshesWithPessimisticLock_whenProfileIsStale() {
        UserAiProfile staleProfile = UserAiProfile.builder()
                .id(10L)
                .user(user)
                .personaText("Old persona")
                .topStyles("Minimalist (100%)")
                .topCategories("Áo thun")
                .preferredColors("Đen")
                .preferredSizes("L")
                .minPrice(BigDecimal.valueOf(250000))
                .maxPrice(BigDecimal.valueOf(450000))
                .embeddingVector(VectorUtils.toJson(userVec))
                .lastCalculatedAt(LocalDateTime.now().minusMinutes(10))
                .build();

        when(userAiProfileRepository.findByUserId(1L)).thenReturn(Optional.of(staleProfile));
        when(userAiProfileRepository.findByUserIdForUpdate(1L)).thenReturn(Optional.of(staleProfile));
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(userBehaviorService.topProducts(1L, 10)).thenReturn(List.of(new ProductScoreResponse(101L, 5.0)));
        when(productRepository.findById(101L)).thenReturn(Optional.of(productClose));
        when(productRepository.findById(102L)).thenReturn(Optional.of(productFar));
        when(productAiMetadataRepository.findByProductId(101L)).thenReturn(Optional.of(metaClose));
        when(userBehaviorRepository.findByUserIdAndVariantIdIsNotNull(1L)).thenReturn(Collections.emptyList());
        when(cartRepository.findByUserId(1L)).thenReturn(Optional.empty());
        when(embeddingModel.embed(anyString())).thenReturn(userVec);
        when(userAiProfileRepository.save(any(UserAiProfile.class))).thenAnswer(inv -> inv.getArgument(0));
        when(productAiMetadataRepository.findAllActiveWithEmbedding()).thenReturn(List.of(metaFar, metaClose));
        when(productMapper.toResponse(any(Product.class))).thenReturn(ProductResponse.builder()
                .productImages(Collections.emptyList())
                .variants(Collections.emptyList())
                .build());

        List<RecommendedProductAiResponse> recommendations = userUnderstandingService.recommendPersonalizedProducts(1L, 8);

        assertEquals(2, recommendations.size());
        assertEquals(101L, recommendations.get(0).getProductId());
        verify(userAiProfileRepository, atLeastOnce()).findByUserIdForUpdate(1L);
        verify(userAiProfileRepository, atLeast(2)).save(any(UserAiProfile.class));
    }

    @Test
    void updateUserEmbedding_usesPessimisticLockAndUpdatesRedisCache() {
        UserAiProfile existingProfile = UserAiProfile.builder()
                .id(10L)
                .user(user)
                .personaText("Persona")
                .topStyles("Minimalist (100%)")
                .topCategories("Áo thun")
                .preferredColors("Trắng")
                .preferredSizes("M")
                .minPrice(BigDecimal.valueOf(200000))
                .maxPrice(BigDecimal.valueOf(500000))
                .lastCalculatedAt(LocalDateTime.now())
                .build();

        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(userAiProfileRepository.findByUserIdForUpdate(1L)).thenReturn(Optional.of(existingProfile));
        when(embeddingModel.embed(anyString())).thenReturn(userVec);
        when(userAiProfileRepository.save(any(UserAiProfile.class))).thenAnswer(inv -> inv.getArgument(0));

        UserAiProfileResponse response = userUnderstandingService.updateUserEmbedding(1L);

        assertTrue(response.isHasEmbedding());
        assertEquals(VectorUtils.toJson(userVec), existingProfile.getEmbeddingVector());
        verify(userAiProfileRepository).findByUserIdForUpdate(1L);
        verify(userAiProfileRepository).save(existingProfile);
        verify(valueOperations).set(eq("ai:user:profile:1"), any(UserAiProfileCache.class), any(Duration.class));
    }

    @Test
    void syncProductEmbedding_evictsProductVectorsCacheAfterSave() {
        when(productRepository.findById(101L)).thenReturn(Optional.of(productClose));
        when(productAiMetadataRepository.findByProductId(101L)).thenReturn(Optional.of(metaClose));
        when(embeddingModel.embed(anyString())).thenReturn(closeVec);
        when(productAiMetadataRepository.save(any(ProductAiMetadata.class))).thenAnswer(inv -> inv.getArgument(0));

        ProductAiMetadataResponse response = userUnderstandingService.syncProductEmbedding(101L);

        assertTrue(response.isHasEmbedding());
        verify(redisTemplate).delete("ai:products:vectors");
    }
}
