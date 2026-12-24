package io.nexus.inventory.domain.model;

import static io.nexus.inventory.domain.exception.InventoryException.Reason.INVALID_REQUEST;
import static io.nexus.inventory.domain.model.Reservation.Status.RESERVED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.nexus.inventory.domain.exception.InventoryException;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class ReservationTest {

  @Test
  void sortsLinesDeterministicallyByProductId() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    UUID smallerId = UUID.fromString("00000000-0000-0000-0000-000000000001");
    UUID largerId = UUID.fromString("00000000-0000-0000-0000-000000000002");
    List<Reservation.Line> lines = List.of(
        new Reservation.Line(largerId, 2),
        new Reservation.Line(smallerId, 5));

    // Act
    Reservation reservation = new Reservation(orderId, RESERVED, lines);

    // Assert
    assertEquals(List.of(
        new Reservation.Line(smallerId, 5),
        new Reservation.Line(largerId, 2)), reservation.lines());
  }

  @Test
  void rejectsInvalidLineValues() {
    // Arrange
    UUID productId = UUID.randomUUID();

    // Act & Assert
    InventoryException nullProduct = assertThrows(
        InventoryException.class, () -> new Reservation.Line(null, 1));
    InventoryException nonPositiveQty = assertThrows(
        InventoryException.class, () -> new Reservation.Line(productId, 0));

    assertEquals(INVALID_REQUEST, nullProduct.reason());
    assertEquals(INVALID_REQUEST, nonPositiveQty.reason());
  }

  @Test
  void rejectsNullOrderIdEmptyOrTooManyLines() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    Reservation.Line line = new Reservation.Line(UUID.randomUUID(), 1);
    List<Reservation.Line> tooManyLines = IntStream.range(0, 101)
        .mapToObj(i -> new Reservation.Line(UUID.randomUUID(), 1))
        .toList();

    // Act & Assert
    InventoryException nullOrder = assertThrows(
        InventoryException.class, () -> new Reservation(null, RESERVED, List.of(line)));
    InventoryException emptyLines = assertThrows(
        InventoryException.class, () -> new Reservation(orderId, RESERVED, List.of()));
    InventoryException overLimit = assertThrows(
        InventoryException.class, () -> new Reservation(orderId, RESERVED, tooManyLines));

    assertEquals(INVALID_REQUEST, nullOrder.reason());
    assertEquals(INVALID_REQUEST, emptyLines.reason());
    assertEquals(INVALID_REQUEST, overLimit.reason());
  }

  @Test
  void rejectsDuplicateProductsInReservation() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    UUID productId = UUID.randomUUID();
    List<Reservation.Line> duplicateLines = List.of(
        new Reservation.Line(productId, 1),
        new Reservation.Line(productId, 2));

    // Act
    InventoryException ex = assertThrows(
        InventoryException.class, () -> new Reservation(orderId, RESERVED, duplicateLines));

    // Assert
    assertEquals(INVALID_REQUEST, ex.reason());
  }
}
