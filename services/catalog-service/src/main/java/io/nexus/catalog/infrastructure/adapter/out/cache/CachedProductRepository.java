package io.nexus.catalog.infrastructure.adapter.out.cache;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.nexus.catalog.application.model.ProductPage;
import io.nexus.catalog.application.port.out.ProductRepository;
import io.nexus.catalog.domain.model.Product;
import io.nexus.catalog.infrastructure.adapter.out.persistence.PostgresProductRepository;
import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.redis.datasource.keys.KeyCommands;
import io.quarkus.redis.datasource.value.ValueCommands;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@ApplicationScoped
public class CachedProductRepository implements ProductRepository {

  private static final Logger LOG = LoggerFactory.getLogger(CachedProductRepository.class);
  private static final String KEY_PREFIX = "catalog:product:";

  private final PostgresProductRepository delegate;
  private final ValueCommands<String, String> valueCommands;
  private final KeyCommands<String> keyCommands;
  private final ObjectMapper objectMapper;
  private final boolean cacheEnabled;
  private final long ttlSeconds;

  @Inject
  public CachedProductRepository(
      PostgresProductRepository delegate,
      RedisDataSource redisDataSource,
      ObjectMapper objectMapper,
      @ConfigProperty(name = "nexus.cache.enabled", defaultValue = "true") boolean cacheEnabled,
      @ConfigProperty(name = "nexus.cache.product-ttl", defaultValue = "60s") Duration ttl) {
    this(
        delegate,
        redisDataSource.value(String.class),
        redisDataSource.key(),
        objectMapper,
        cacheEnabled,
        ttl);
  }

  CachedProductRepository(
      PostgresProductRepository delegate,
      ValueCommands<String, String> valueCommands,
      KeyCommands<String> keyCommands,
      ObjectMapper objectMapper,
      boolean cacheEnabled,
      Duration ttl) {
    this.delegate = delegate;
    this.valueCommands = valueCommands;
    this.keyCommands = keyCommands;
    this.objectMapper = objectMapper;
    this.cacheEnabled = cacheEnabled;
    this.ttlSeconds = Math.max(1L, ttl.toSeconds());
  }

  @Override
  public Product save(Product product) {
    Product saved = delegate.save(product);
    if (cacheEnabled) {
      putQuietly(saved);
    }
    return saved;
  }

  @Override
  public Optional<Product> findById(UUID id) {
    if (!cacheEnabled) {
      return delegate.findById(id);
    }
    Optional<Product> cached = getQuietly(id);
    if (cached.isPresent()) {
      LOG.debug("Product cache hit: productId={}", id);
      return cached;
    }
    LOG.debug("Product cache miss: productId={}", id);
    Optional<Product> found = delegate.findById(id);
    found.ifPresent(this::putQuietly);
    return found;
  }

  @Override
  public List<Product> findActiveProducts() {
    return delegate.findActiveProducts();
  }

  @Override
  public ProductPage findActiveProducts(String name, BigDecimal minPrice, BigDecimal maxPrice,
      int offset, int limit) {
    return delegate.findActiveProducts(name, minPrice, maxPrice, offset, limit);
  }

  @Override
  public boolean update(Product product) {
    boolean updated = delegate.update(product);
    if (updated && cacheEnabled) {
      evictQuietly(product.id());
    }
    return updated;
  }

  private Optional<Product> getQuietly(UUID id) {
    try {
      String payload = valueCommands.get(cacheKey(id));
      if (payload == null || payload.isBlank()) {
        return Optional.empty();
      }
      CachedProduct cached = objectMapper.readValue(payload, CachedProduct.class);
      return Optional.of(new Product(
          cached.id(), cached.name(), cached.description(), cached.price(), cached.active()));
    } catch (RuntimeException | JsonProcessingException exception) {
      LOG.warn("Redis read failed for productId={}; falling back to PostgreSQL", id, exception);
      return Optional.empty();
    }
  }

  private void putQuietly(Product product) {
    try {
      CachedProduct entry = new CachedProduct(
          product.id(), product.name(), product.description(), product.price(), product.active());
      valueCommands.setex(cacheKey(product.id()), ttlSeconds, objectMapper.writeValueAsString(entry));
    } catch (RuntimeException | JsonProcessingException exception) {
      LOG.warn("Redis write failed for productId={}; continuing without cache", product.id(), exception);
    }
  }

  private void evictQuietly(UUID id) {
    try {
      keyCommands.del(cacheKey(id));
      LOG.debug("Evicted product from cache: productId={}", id);
    } catch (RuntimeException exception) {
      LOG.warn("Redis eviction failed for productId={}", id, exception);
    }
  }

  private static String cacheKey(UUID id) {
    return KEY_PREFIX + id;
  }

  private record CachedProduct(UUID id, String name, String description, BigDecimal price,
      boolean active) {}
}
