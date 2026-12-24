package io.nexus.inventory.domain.model;

import static io.nexus.inventory.domain.exception.InventoryException.Reason.INSUFFICIENT_STOCK;
import static io.nexus.inventory.domain.exception.InventoryException.Reason.INVALID_REQUEST;
import static io.nexus.inventory.domain.exception.InventoryException.Reason.STOCK_LIMIT_EXCEEDED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.nexus.inventory.domain.exception.InventoryException;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class StockTest {

  @Test
  void rejectsNullProductIdOrNegativeQuantities() {
    // Arrange
    UUID productId = UUID.randomUUID();

    // Act & Assert
    InventoryException nullId = assertThrows(
        InventoryException.class, () -> new Stock(null, 10, 0));
    InventoryException negativeAvailable = assertThrows(
        InventoryException.class, () -> new Stock(productId, -1, 0));
    InventoryException negativeReserved = assertThrows(
        InventoryException.class, () -> new Stock(productId, 0, -1));

    assertEquals(INVALID_REQUEST, nullId.reason());
    assertEquals(INVALID_REQUEST, negativeAvailable.reason());
    assertEquals(INVALID_REQUEST, negativeReserved.reason());
  }

  @Test
  void rejectsStockExceedingIntegerLimit() {
    // Arrange
    UUID productId = UUID.randomUUID();

    // Act
    InventoryException ex = assertThrows(
        InventoryException.class, () -> new Stock(productId, Integer.MAX_VALUE, 1));

    // Assert
    assertEquals(STOCK_LIMIT_EXCEEDED, ex.reason());
  }

  @Test
  void adjustsAvailableStockWithPositiveAndNegativeDeltas() {
    // Arrange
    Stock stock = new Stock(UUID.randomUUID(), 10, 3);

    // Act
    Stock increased = stock.adjust(5);
    Stock decreased = increased.adjust(-4);

    // Assert
    assertEquals(15, increased.available());
    assertEquals(3, increased.reserved());
    assertEquals(11, decreased.available());
    assertEquals(3, decreased.reserved());
  }

  @Test
  void rejectsZeroDeltaInsufficientStockAndLimitOverflowOnAdjust() {
    // Arrange
    Stock stock = new Stock(UUID.randomUUID(), 5, 2);

    // Act
    InventoryException zeroDelta = assertThrows(InventoryException.class, () -> stock.adjust(0));
    InventoryException insufficient = assertThrows(InventoryException.class, () -> stock.adjust(-6));
    InventoryException overflow = assertThrows(
        InventoryException.class, () -> stock.adjust(Integer.MAX_VALUE));

    // Assert
    assertEquals(INVALID_REQUEST, zeroDelta.reason());
    assertEquals(INSUFFICIENT_STOCK, insufficient.reason());
    assertEquals(STOCK_LIMIT_EXCEEDED, overflow.reason());
  }

  @Test
  void reservesUnitsFromAvailableToReserved() {
    // Arrange
    Stock stock = new Stock(UUID.randomUUID(), 10, 2);

    // Act
    Stock reserved = stock.reserve(4);

    // Assert
    assertEquals(6, reserved.available());
    assertEquals(6, reserved.reserved());
  }

  @Test
  void rejectsReservationExceedingAvailableStock() {
    // Arrange
    Stock stock = new Stock(UUID.randomUUID(), 3, 2);

    // Act
    InventoryException ex = assertThrows(InventoryException.class, () -> stock.reserve(4));

    // Assert
    assertEquals(INSUFFICIENT_STOCK, ex.reason());
  }

  @Test
  void settlesReservedUnitsForReleaseAndConfirmation() {
    // Arrange
    Stock stock = new Stock(UUID.randomUUID(), 6, 4);

    // Act
    Stock released = stock.settle(3, true);
    Stock confirmed = stock.settle(3, false);

    // Assert
    assertEquals(9, released.available());
    assertEquals(1, released.reserved());
    assertEquals(6, confirmed.available());
    assertEquals(1, confirmed.reserved());
  }

  @Test
  void rejectsSettlementExceedingReservedStock() {
    // Arrange
    Stock stock = new Stock(UUID.randomUUID(), 6, 2);

    // Act & Assert
    assertThrows(IllegalStateException.class, () -> stock.settle(3, false));
  }
}
