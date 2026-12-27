package io.nexus.catalog.infrastructure.adapter.out.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.nexus.catalog.domain.model.Product;
import io.nexus.catalog.infrastructure.adapter.out.persistence.PostgresProductRepository;
import io.quarkus.redis.datasource.keys.KeyCommands;
import io.quarkus.redis.datasource.value.ValueCommands;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class CachedProductRepositoryTest {

  private final ObjectMapper objectMapper = new ObjectMapper();

  @Mock
  PostgresProductRepository delegate;

  @Mock
  ValueCommands<String, String> valueCommands;

  @Mock
  KeyCommands<String> keyCommands;

  @Test
  void returnsCachedProductWithoutCallingPostgresOnCacheHit() throws Exception {
    // Arrange
    UUID id = UUID.randomUUID();
    Product expected = sampleProduct(id);
    String key = "catalog:product:" + id;
    String json = objectMapper.writeValueAsString(expected);
    when(valueCommands.get(key)).thenReturn(json);
    CachedProductRepository repository = createRepository(true, Duration.ofSeconds(60));

    // Act
    Optional<Product> result = repository.findById(id);

    // Assert
    assertEquals(Optional.of(expected), result);
    verifyNoInteractions(delegate);
  }

  @Test
  void queriesPostgresAndPopulatesCacheOnCacheMiss() {
    // Arrange
    UUID id = UUID.randomUUID();
    Product expected = sampleProduct(id);
    String key = "catalog:product:" + id;
    when(valueCommands.get(key)).thenReturn(null);
    when(delegate.findById(id)).thenReturn(Optional.of(expected));
    CachedProductRepository repository = createRepository(true, Duration.ofSeconds(60));

    // Act
    Optional<Product> result = repository.findById(id);

    // Assert
    assertEquals(Optional.of(expected), result);
    verify(delegate).findById(id);
    verify(valueCommands).setex(eq(key), eq(60L), anyString());
  }

  @Test
  void invalidatesCacheWhenProductIsUpdated() {
    // Arrange
    UUID id = UUID.randomUUID();
    Product updated = new Product(id, "Espresso", "Dark roast", new BigDecimal("19.90"), true);
    String key = "catalog:product:" + id;
    when(delegate.update(updated)).thenReturn(true);
    CachedProductRepository repository = createRepository(true, Duration.ofSeconds(60));

    // Act
    boolean result = repository.update(updated);

    // Assert
    assertTrue(result);
    verify(delegate).update(updated);
    verify(keyCommands).del(key);
  }

  @Test
  void fallsBackToPostgresWhenRedisThrowsException() {
    // Arrange
    UUID id = UUID.randomUUID();
    Product expected = sampleProduct(id);
    String key = "catalog:product:" + id;
    when(valueCommands.get(key)).thenThrow(new RuntimeException("Redis unavailable"));
    when(delegate.findById(id)).thenReturn(Optional.of(expected));
    CachedProductRepository repository = createRepository(true, Duration.ofSeconds(60));

    // Act
    Optional<Product> result = repository.findById(id);

    // Assert
    assertEquals(Optional.of(expected), result);
    verify(delegate).findById(id);
  }

  @Test
  void bypassesRedisWhenCacheIsDisabled() {
    // Arrange
    UUID id = UUID.randomUUID();
    Product expected = sampleProduct(id);
    when(delegate.findById(id)).thenReturn(Optional.of(expected));
    CachedProductRepository repository = createRepository(false, Duration.ofSeconds(60));

    // Act
    Optional<Product> result = repository.findById(id);

    // Assert
    assertEquals(Optional.of(expected), result);
    verify(delegate).findById(id);
    verify(valueCommands, never()).get(anyString());
    verifyNoInteractions(keyCommands);
  }

  private CachedProductRepository createRepository(boolean enabled, Duration ttl) {
    return new CachedProductRepository(
        delegate, valueCommands, keyCommands, objectMapper, enabled, ttl);
  }

  private static Product sampleProduct(UUID id) {
    return new Product(id, "Coffee", "Ground coffee", new BigDecimal("12.50"), true);
  }
}
