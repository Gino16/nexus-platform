package io.nexus.order.domain.model;

import static io.nexus.order.domain.model.PurchaseOrder.PaymentOutcome.APPROVED;
import static io.nexus.order.domain.model.PurchaseOrder.PaymentOutcome.DECLINED;
import static io.nexus.order.domain.model.PurchaseOrder.Status.CONFIRMED;
import static io.nexus.order.domain.model.PurchaseOrder.Status.PENDING;
import static io.nexus.order.domain.model.PurchaseOrder.Status.PROCESSING;
import static io.nexus.order.domain.model.PurchaseOrder.Status.REJECTED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.nexus.order.domain.model.PurchaseOrder.Item;
import io.nexus.order.domain.model.PurchaseOrder.Line;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PurchaseOrderTest {

  @Test
  void computesTotalAcrossMultipleOrderLines() {
    // Arrange
    PurchaseOrder order = new PurchaseOrder(
        UUID.randomUUID(),
        UUID.randomUUID(),
        APPROVED,
        OffsetDateTime.now(ZoneOffset.UTC),
        PENDING,
        null,
        List.of(
            new Line(new Item(UUID.randomUUID(), 2), new BigDecimal("12.50")),
            new Line(new Item(UUID.randomUUID(), 3), new BigDecimal("5.25"))),
        false,
        null);

    // Act
    BigDecimal total = order.total();

    // Assert
    assertEquals(new BigDecimal("40.75"), total);
  }

  @Test
  void identifiesTerminalStatusesCorrectly() {
    // Arrange
    PurchaseOrder pending = sampleOrder(PENDING);
    PurchaseOrder processing = sampleOrder(PROCESSING);
    PurchaseOrder confirmed = sampleOrder(CONFIRMED);
    PurchaseOrder rejected = sampleOrder(REJECTED);

    // Act & Assert
    assertFalse(pending.terminal());
    assertFalse(processing.terminal());
    assertTrue(confirmed.terminal());
    assertTrue(rejected.terminal());
  }

  @Test
  void transitionsStatusAndRejectionReasonWithoutMutatingOtherFields() {
    // Arrange
    PurchaseOrder order = sampleOrder(PROCESSING);

    // Act
    PurchaseOrder rejected = order.transition(REJECTED, "PAYMENT_DECLINED");

    // Assert
    assertEquals(REJECTED, rejected.status());
    assertEquals("PAYMENT_DECLINED", rejected.rejectionReason());
    assertEquals(order.id(), rejected.id());
    assertEquals(order.customerId(), rejected.customerId());
    assertEquals(order.lines(), rejected.lines());
  }

  @Test
  void marksPaymentAsRequestedWithClearedResult() {
    // Arrange
    PurchaseOrder order = sampleOrder(PROCESSING);

    // Act
    PurchaseOrder requested = order.requestPayment();

    // Assert
    assertTrue(requested.paymentRequested());
    assertNull(requested.paymentResult());
    assertEquals(PROCESSING, requested.status());
  }

  @Test
  void recordsPaymentResultWhenRequestedAndAmountMatches() {
    // Arrange
    PurchaseOrder requested = sampleOrder(PROCESSING).requestPayment();

    // Act
    PurchaseOrder recorded = requested.recordPayment(new BigDecimal("10.00"), APPROVED);
    PurchaseOrder idempotent = recorded.recordPayment(new BigDecimal("10.0"), APPROVED);

    // Assert
    assertEquals(APPROVED, recorded.paymentResult());
    assertEquals(APPROVED, idempotent.paymentResult());
  }

  @Test
  void rejectsPaymentResultWhenNotRequestedAmountMismatchesOrOutcomeConflicts() {
    // Arrange
    PurchaseOrder notRequested = sampleOrder(PROCESSING);
    PurchaseOrder requested = notRequested.requestPayment();
    PurchaseOrder approved = requested.recordPayment(new BigDecimal("10.00"), APPROVED);

    // Act & Assert
    assertThrows(IllegalArgumentException.class,
        () -> notRequested.recordPayment(new BigDecimal("10.00"), APPROVED));
    assertThrows(IllegalArgumentException.class,
        () -> requested.recordPayment(new BigDecimal("9.99"), APPROVED));
    assertThrows(IllegalArgumentException.class,
        () -> requested.recordPayment(new BigDecimal("10.00"), null));
    assertThrows(IllegalArgumentException.class,
        () -> approved.recordPayment(new BigDecimal("10.00"), DECLINED));
  }

  private static PurchaseOrder sampleOrder(PurchaseOrder.Status status) {
    return new PurchaseOrder(
        UUID.randomUUID(),
        UUID.randomUUID(),
        APPROVED,
        OffsetDateTime.now(ZoneOffset.UTC),
        status,
        null,
        List.of(new Line(new Item(UUID.randomUUID(), 1), new BigDecimal("10.00"))),
        false,
        null);
  }
}
