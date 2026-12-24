package io.nexus.inventory.application.usecase;

import static io.nexus.inventory.domain.exception.InventoryException.Reason.INSUFFICIENT_STOCK;
import static io.nexus.inventory.domain.exception.InventoryException.Reason.RESERVATION_CONFLICT;
import static io.nexus.inventory.domain.exception.InventoryException.Reason.RESERVATION_NOT_FOUND;
import static io.nexus.inventory.domain.exception.InventoryException.Reason.STOCK_ALREADY_EXISTS;
import static io.nexus.inventory.domain.exception.InventoryException.Reason.STOCK_NOT_FOUND;
import static io.nexus.inventory.domain.model.Reservation.Status.CONFIRMED;
import static io.nexus.inventory.domain.model.Reservation.Status.RELEASED;
import static io.nexus.inventory.domain.model.Reservation.Status.RESERVED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.nexus.inventory.application.port.out.InventoryStore;
import io.nexus.inventory.domain.exception.InventoryException;
import io.nexus.inventory.domain.model.Reservation;
import io.nexus.inventory.domain.model.Stock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class InventoryServiceTest {

  @Mock
  InventoryStore store;

  @Mock
  InventoryStore.Session session;

  @InjectMocks
  InventoryService inventoryService;

  @BeforeEach
  void stubTransaction() {
    when(store.inTransaction(any())).thenAnswer(invocation -> {
      Function<InventoryStore.Session, ?> work = invocation.getArgument(0);
      return work.apply(session);
    });
  }

  @Test
  void registersNewStockWithZeroReserved() {
    // Arrange
    UUID productId = UUID.randomUUID();
    when(session.insertStock(new Stock(productId, 15, 0))).thenReturn(true);

    // Act
    Stock result = inventoryService.register(productId, 15);

    // Assert
    assertEquals(new Stock(productId, 15, 0), result);
    verify(session).insertStock(new Stock(productId, 15, 0));
  }

  @Test
  void rejectsRegisteringDuplicateStock() {
    // Arrange
    UUID productId = UUID.randomUUID();
    when(session.insertStock(any(Stock.class))).thenReturn(false);

    // Act
    InventoryException ex = assertThrows(
        InventoryException.class, () -> inventoryService.register(productId, 10));

    // Assert
    assertEquals(STOCK_ALREADY_EXISTS, ex.reason());
  }

  @Test
  void returnsStockWhenFoundAndThrowsWhenMissing() {
    // Arrange
    UUID existingId = UUID.randomUUID();
    UUID missingId = UUID.randomUUID();
    Stock existing = new Stock(existingId, 8, 2);
    when(session.findStock(existingId, false)).thenReturn(Optional.of(existing));
    when(session.findStock(missingId, false)).thenReturn(Optional.empty());

    // Act
    Stock found = inventoryService.getStock(existingId);
    InventoryException missing = assertThrows(
        InventoryException.class, () -> inventoryService.getStock(missingId));

    // Assert
    assertEquals(existing, found);
    assertEquals(STOCK_NOT_FOUND, missing.reason());
  }

  @Test
  void adjustsLockedStockAndPersistsUpdate() {
    // Arrange
    UUID productId = UUID.randomUUID();
    Stock current = new Stock(productId, 10, 1);
    when(session.findStock(productId, true)).thenReturn(Optional.of(current));

    // Act
    Stock updated = inventoryService.adjust(productId, -3);

    // Assert
    assertEquals(new Stock(productId, 7, 1), updated);
    verify(session).updateStock(new Stock(productId, 7, 1));
  }

  @Test
  void reservesAllOrderLinesAndPersistsReservationLines() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    UUID productA = UUID.fromString("00000000-0000-0000-0000-000000000001");
    UUID productB = UUID.fromString("00000000-0000-0000-0000-000000000002");
    List<Reservation.Line> lines = List.of(
        new Reservation.Line(productB, 3),
        new Reservation.Line(productA, 2));
    when(session.insertReservation(any(Reservation.class))).thenReturn(true);
    when(session.findStock(productA, true)).thenReturn(Optional.of(new Stock(productA, 5, 0)));
    when(session.findStock(productB, true)).thenReturn(Optional.of(new Stock(productB, 4, 1)));

    // Act
    Reservation reservation = inventoryService.reserve(orderId, lines);

    // Assert
    assertEquals(RESERVED, reservation.status());
    assertEquals(List.of(
        new Reservation.Line(productA, 2),
        new Reservation.Line(productB, 3)), reservation.lines());
    verify(session).updateStock(new Stock(productA, 3, 2));
    verify(session).updateStock(new Stock(productB, 1, 4));
    verify(session).insertReservationLines(reservation);
  }

  @Test
  void returnsExistingReservationOnIdempotentRetryRegardlessOfLineOrder() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    UUID productA = UUID.fromString("00000000-0000-0000-0000-000000000001");
    UUID productB = UUID.fromString("00000000-0000-0000-0000-000000000002");
    Reservation existing = new Reservation(orderId, RESERVED, List.of(
        new Reservation.Line(productA, 2),
        new Reservation.Line(productB, 3)));
    when(session.insertReservation(any(Reservation.class))).thenReturn(false);
    when(session.findReservation(orderId, true)).thenReturn(Optional.of(existing));

    // Act
    Reservation retried = inventoryService.reserve(orderId, List.of(
        new Reservation.Line(productB, 3),
        new Reservation.Line(productA, 2)));

    // Assert
    assertEquals(existing, retried);
    verify(session, never()).updateStock(any());
    verify(session, never()).insertReservationLines(any());
  }

  @Test
  void rejectsRetryWithDifferentReservationLines() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    UUID productId = UUID.randomUUID();
    Reservation existing = new Reservation(orderId, RESERVED,
        List.of(new Reservation.Line(productId, 2)));
    when(session.insertReservation(any(Reservation.class))).thenReturn(false);
    when(session.findReservation(orderId, true)).thenReturn(Optional.of(existing));

    // Act
    InventoryException ex = assertThrows(InventoryException.class,
        () -> inventoryService.reserve(orderId, List.of(new Reservation.Line(productId, 5))));

    // Assert
    assertEquals(RESERVATION_CONFLICT, ex.reason());
    verify(session, never()).updateStock(any());
  }

  @Test
  void failsReservationWithoutPersistingLinesWhenStockIsInsufficient() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    UUID productId = UUID.randomUUID();
    when(session.insertReservation(any(Reservation.class))).thenReturn(true);
    when(session.findStock(productId, true)).thenReturn(Optional.of(new Stock(productId, 1, 0)));

    // Act
    InventoryException ex = assertThrows(InventoryException.class,
        () -> inventoryService.reserve(orderId, List.of(new Reservation.Line(productId, 2))));

    // Assert
    assertEquals(INSUFFICIENT_STOCK, ex.reason());
    verify(session, never()).insertReservationLines(any());
  }

  @Test
  void returnsReservationOrThrowsNotFound() {
    // Arrange
    UUID existingId = UUID.randomUUID();
    UUID missingId = UUID.randomUUID();
    Reservation existing = new Reservation(existingId, RESERVED,
        List.of(new Reservation.Line(UUID.randomUUID(), 1)));
    when(session.findReservation(existingId, false)).thenReturn(Optional.of(existing));
    when(session.findReservation(missingId, false)).thenReturn(Optional.empty());

    // Act
    Reservation found = inventoryService.getReservation(existingId);
    InventoryException missing = assertThrows(
        InventoryException.class, () -> inventoryService.getReservation(missingId));

    // Assert
    assertEquals(existing, found);
    assertEquals(RESERVATION_NOT_FOUND, missing.reason());
  }

  @Test
  void confirmsReservedOrderAndConsumesReservedStock() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    UUID productId = UUID.randomUUID();
    Reservation reserved = new Reservation(orderId, RESERVED,
        List.of(new Reservation.Line(productId, 3)));
    when(session.findReservation(orderId, true)).thenReturn(Optional.of(reserved));
    when(session.findStock(productId, true)).thenReturn(Optional.of(new Stock(productId, 5, 3)));

    // Act
    Reservation confirmed = inventoryService.confirm(orderId);

    // Assert
    assertEquals(CONFIRMED, confirmed.status());
    verify(session).updateStock(new Stock(productId, 5, 0));
    verify(session).updateReservationStatus(confirmed);
  }

  @Test
  void releasesReservedOrderAndReturnsStockToAvailable() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    UUID productId = UUID.randomUUID();
    Reservation reserved = new Reservation(orderId, RESERVED,
        List.of(new Reservation.Line(productId, 3)));
    when(session.findReservation(orderId, true)).thenReturn(Optional.of(reserved));
    when(session.findStock(productId, true)).thenReturn(Optional.of(new Stock(productId, 5, 3)));

    // Act
    Reservation released = inventoryService.release(orderId);

    // Assert
    assertEquals(RELEASED, released.status());
    verify(session).updateStock(new Stock(productId, 8, 0));
    verify(session).updateReservationStatus(released);
  }

  @Test
  void treatsRepeatedConfirmationOrReleaseAsIdempotent() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    Reservation alreadyConfirmed = new Reservation(orderId, CONFIRMED,
        List.of(new Reservation.Line(UUID.randomUUID(), 1)));
    when(session.findReservation(orderId, true)).thenReturn(Optional.of(alreadyConfirmed));

    // Act
    Reservation result = inventoryService.confirm(orderId);

    // Assert
    assertEquals(alreadyConfirmed, result);
    verify(session, never()).updateStock(any());
    verify(session, never()).updateReservationStatus(any());
  }

  @Test
  void rejectsConflictingSettlementTransition() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    Reservation alreadyConfirmed = new Reservation(orderId, CONFIRMED,
        List.of(new Reservation.Line(UUID.randomUUID(), 1)));
    when(session.findReservation(orderId, true)).thenReturn(Optional.of(alreadyConfirmed));

    // Act
    InventoryException ex = assertThrows(
        InventoryException.class, () -> inventoryService.release(orderId));

    // Assert
    assertEquals(RESERVATION_CONFLICT, ex.reason());
    verify(session, never()).updateStock(any());
    verify(session, never()).updateReservationStatus(any());
  }
}
