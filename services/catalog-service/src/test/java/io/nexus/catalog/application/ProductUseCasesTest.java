package io.nexus.catalog.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.nexus.catalog.application.port.in.ProductPage;
import io.nexus.catalog.application.port.in.ProductSearch;
import io.nexus.catalog.application.port.out.ProductRepository;
import io.nexus.catalog.application.usecase.CreateProductService;
import io.nexus.catalog.application.usecase.GetProductByIdService;
import io.nexus.catalog.application.usecase.ListActiveProductsService;
import io.nexus.catalog.application.usecase.UpdateProductByIdService;
import io.nexus.catalog.domain.model.Product;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ProductUseCasesTest {

  @Mock
  ProductRepository productRepository;

  @InjectMocks
  CreateProductService createProductService;
  @InjectMocks
  GetProductByIdService getProductByIdService;
  @InjectMocks
  ListActiveProductsService listActiveProductsService;
  @InjectMocks
  UpdateProductByIdService updateProductByIdService;

  @Test
  void createsAnActiveProductAndSavesIt() {
    // Arrange
    when(productRepository.save(any(Product.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    // Act
    Product created = createProductService.createProduct(
        "Coffee", "Ground coffee", new BigDecimal("8.50"));

    // Assert
    assertNotNull(created.id());
    assertTrue(created.active());
    assertEquals("Coffee", created.name());
    assertEquals("Ground coffee", created.description());
    assertEquals(new BigDecimal("8.50"), created.price());
    verify(productRepository).save(created);
  }

  @Test
  void returnsProductWhenItsIdExists() {
    // Arrange
    Product existing = sampleProduct();
    when(productRepository.findById(existing.id())).thenReturn(Optional.of(existing));

    // Act
    Optional<Product> result = getProductByIdService.getProductById(existing.id());

    // Assert
    assertEquals(Optional.of(existing), result);
    verify(productRepository).findById(existing.id());
  }

  @Test
  void returnsEmptyWhenProductIdDoesNotExist() {
    // Arrange
    UUID id = UUID.randomUUID();
    when(productRepository.findById(id)).thenReturn(Optional.empty());

    // Act
    Optional<Product> result = getProductByIdService.getProductById(id);

    // Assert
    assertTrue(result.isEmpty());
    verify(productRepository).findById(id);
  }

  @Test
  void listsProductsFromTheActiveProductQuery() {
    // Arrange
    List<Product> activeProducts = List.of(sampleProduct());
    when(productRepository.findActiveProducts()).thenReturn(activeProducts);

    // Act
    List<Product> result = listActiveProductsService.listActiveProducts();

    // Assert
    assertEquals(activeProducts, result);
    verify(productRepository).findActiveProducts();
  }

  @Test
  void listsPaginatedActiveProductsWithComputedOffset() {
    // Arrange
    ProductSearch search = new ProductSearch(
        2, 10, "  coffee ", new BigDecimal("5.00"), new BigDecimal("20.00"));
    ProductPage expected = new ProductPage(List.of(sampleProduct()), 21L, true);
    when(productRepository.findActiveProducts(
        "coffee", new BigDecimal("5.00"), new BigDecimal("20.00"), 20, 10))
        .thenReturn(expected);

    // Act
    ProductPage result = listActiveProductsService.listActiveProducts(search);

    // Assert
    assertEquals(expected, result);
    verify(productRepository).findActiveProducts(
        "coffee", new BigDecimal("5.00"), new BigDecimal("20.00"), 20, 10);
  }

  @Test
  void updatesExistingProductAndReturnsUpdatedValue() {
    // Arrange
    UUID id = UUID.randomUUID();
    Product expected = new Product(id, "Espresso", "Dark roast", new BigDecimal("14.00"), false);
    when(productRepository.update(expected)).thenReturn(true);

    // Act
    Optional<Product> result = updateProductByIdService.updateProductById(
        id, "  Espresso ", "Dark roast", new BigDecimal("14"), false);

    // Assert
    assertEquals(Optional.of(expected), result);
    verify(productRepository).update(expected);
  }

  @Test
  void returnsEmptyWhenUpdatingMissingProduct() {
    // Arrange
    UUID id = UUID.randomUUID();
    Product expected = new Product(id, "Espresso", "Dark roast", new BigDecimal("14.00"), true);
    when(productRepository.update(expected)).thenReturn(false);

    // Act
    Optional<Product> result = updateProductByIdService.updateProductById(
        id, "Espresso", "Dark roast", new BigDecimal("14.00"), true);

    // Assert
    assertTrue(result.isEmpty());
    verify(productRepository).update(expected);
  }

  private static Product sampleProduct() {
    return new Product(
        UUID.randomUUID(), "Coffee", "Ground coffee", new BigDecimal("8.50"), true);
  }
}
