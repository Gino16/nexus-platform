package io.nexus.order.application.usecase;

import static io.nexus.order.domain.exception.OrderFailure.Reason.INVALID_ORDER;
import static io.nexus.order.domain.exception.OrderFailure.Reason.ORDER_CONFLICT;
import static io.nexus.order.domain.exception.OrderFailure.Reason.ORDER_NOT_FOUND;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.nexus.order.application.model.OrderPage;
import io.nexus.order.application.port.in.OrderSearch;
import io.nexus.order.application.port.out.CatalogPort;
import io.nexus.order.application.port.out.InventoryPort;
import io.nexus.order.application.port.out.OrderStore;
import io.nexus.order.domain.exception.OrderFailure;
import io.nexus.order.domain.model.PurchaseOrder;
import io.nexus.order.domain.model.PurchaseOrder.Item;
import io.nexus.order.domain.model.PurchaseOrder.Line;
import io.nexus.order.domain.model.PurchaseOrder.PaymentOutcome;
import io.nexus.order.domain.model.PurchaseOrder.Status;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

  @Mock
  OrderStore store;

  @Mock
  CatalogPort catalog;

  @Mock
  InventoryPort inventory;

  @InjectMocks
  OrderService orderService;

  @Test
  void submitsPendingOrderWithSortedPriceSnapshots() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    UUID customerId = UUID.randomUUID();
    UUID productA = UUID.fromString("00000000-0000-0000-0000-000000000001");
    UUID productB = UUID.fromString("00000000-0000-0000-0000-000000000002");
    when(store.find(orderId)).thenReturn(Optional.empty());
    when(catalog.activePrice(productA)).thenReturn(new BigDecimal("10.00"));
    when(catalog.activePrice(productB)).thenReturn(new BigDecimal("25.50"));
    when(store.insertIfAbsent(any(PurchaseOrder.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    // Act
    PurchaseOrder submitted = orderService.submit(orderId, customerId, APPROVED, List.of(
        new Item(productB, 1),
        new Item(productA, 2)));

    // Assert
    assertEquals(orderId, submitted.id());
    assertEquals(customerId, submitted.customerId());
    assertEquals(PENDING, submitted.status());
    assertFalse(submitted.paymentRequested());
    assertEquals(List.of(
        new Line(new Item(productA, 2), new BigDecimal("10.00")),
        new Line(new Item(productB, 1), new BigDecimal("25.50"))), submitted.lines());
    assertEquals(new BigDecimal("45.50"), submitted.total());
    verify(store).insertIfAbsent(submitted);
  }

  @Test
  void returnsExistingOrderOnIdempotentRetryWithoutQueryingCatalog() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    UUID customerId = UUID.randomUUID();
    UUID productA = UUID.fromString("00000000-0000-0000-0000-000000000001");
    UUID productB = UUID.fromString("00000000-0000-0000-0000-000000000002");
    PurchaseOrder existing = new PurchaseOrder(orderId, customerId, APPROVED,
        OffsetDateTime.now(ZoneOffset.UTC), PROCESSING, null,
        List.of(
            new Line(new Item(productA, 2), new BigDecimal("10.00")),
            new Line(new Item(productB, 1), new BigDecimal("25.50"))),
        false, null);
    when(store.find(orderId)).thenReturn(Optional.of(existing));

    // Act
    PurchaseOrder retried = orderService.submit(orderId, customerId, APPROVED, List.of(
        new Item(productB, 1),
        new Item(productA, 2)));

    // Assert
    assertEquals(existing, retried);
    verify(catalog, never()).activePrice(any());
    verify(store, never()).insertIfAbsent(any());
  }

  @Test
  void rejectsSubmitWhenOrderIdExistsForDifferentRequest() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    UUID customerId = UUID.randomUUID();
    UUID productId = UUID.randomUUID();
    PurchaseOrder existing = new PurchaseOrder(orderId, customerId, APPROVED,
        OffsetDateTime.now(ZoneOffset.UTC), PENDING, null,
        List.of(new Line(new Item(productId, 1), new BigDecimal("10.00"))),
        false, null);
    when(store.find(orderId)).thenReturn(Optional.of(existing));

    // Act
    OrderFailure differentOutcome = assertThrows(OrderFailure.class,
        () -> orderService.submit(orderId, customerId, DECLINED, List.of(new Item(productId, 1))));
    OrderFailure differentCustomer = assertThrows(OrderFailure.class,
        () -> orderService.submit(orderId, UUID.randomUUID(), APPROVED,
            List.of(new Item(productId, 1))));
    OrderFailure differentLines = assertThrows(OrderFailure.class,
        () -> orderService.submit(orderId, customerId, APPROVED, List.of(new Item(productId, 2))));

    // Assert
    assertEquals(ORDER_CONFLICT, differentOutcome.reason());
    assertEquals(ORDER_CONFLICT, differentCustomer.reason());
    assertEquals(ORDER_CONFLICT, differentLines.reason());
  }

  @Test
  void rejectsInvalidOrderSubmissions() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    UUID customerId = UUID.randomUUID();
    UUID productId = UUID.randomUUID();
    List<Item> tooManyItems = IntStream.range(0, 101)
        .mapToObj(i -> new Item(UUID.randomUUID(), 1))
        .toList();

    // Act & Assert
    OrderFailure empty = assertThrows(OrderFailure.class,
        () -> orderService.submit(orderId, customerId, APPROVED, List.of()));
    OrderFailure zeroQuantity = assertThrows(OrderFailure.class,
        () -> orderService.submit(orderId, customerId, APPROVED, List.of(new Item(productId, 0))));
    OrderFailure duplicateProduct = assertThrows(OrderFailure.class,
        () -> orderService.submit(orderId, customerId, APPROVED,
            List.of(new Item(productId, 1), new Item(productId, 2))));
    OrderFailure overLimit = assertThrows(OrderFailure.class,
        () -> orderService.submit(orderId, customerId, APPROVED, tooManyItems));

    assertEquals(INVALID_ORDER, empty.reason());
    assertEquals(INVALID_ORDER, zeroQuantity.reason());
    assertEquals(INVALID_ORDER, duplicateProduct.reason());
    assertEquals(INVALID_ORDER, overLimit.reason());
  }

  @Test
  void getsExistingOrderAndThrowsWhenNotFound() {
    // Arrange
    UUID existingId = UUID.randomUUID();
    UUID missingId = UUID.randomUUID();
    PurchaseOrder order = sampleOrder(existingId, PENDING, false, null);
    when(store.find(existingId)).thenReturn(Optional.of(order));
    when(store.find(missingId)).thenReturn(Optional.empty());

    // Act
    PurchaseOrder found = orderService.get(existingId);
    OrderFailure missing = assertThrows(OrderFailure.class, () -> orderService.get(missingId));

    // Assert
    assertEquals(order, found);
    assertEquals(ORDER_NOT_FOUND, missing.reason());
  }

  @Test
  void processLeavesTerminalOrdersUnchanged() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    PurchaseOrder confirmed = sampleOrder(orderId, CONFIRMED, true, APPROVED);
    AtomicReference<PurchaseOrder> next = stubAdvance(orderId, confirmed);

    // Act
    orderService.process(orderId);

    // Assert
    assertEquals(confirmed, next.get());
    verify(inventory, never()).reserve(any(), any());
    verify(inventory, never()).settle(any(), any(Boolean.class));
  }

  @Test
  void processMovesPendingOrderToProcessing() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    PurchaseOrder pending = sampleOrder(orderId, PENDING, false, null);
    AtomicReference<PurchaseOrder> next = stubAdvance(orderId, pending);

    // Act
    orderService.process(orderId);

    // Assert
    assertEquals(PROCESSING, next.get().status());
    assertNull(next.get().rejectionReason());
    verify(inventory, never()).reserve(any(), any());
  }

  @Test
  void processRequestsPaymentWhenInventoryReservationSucceeds() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    PurchaseOrder processing = sampleOrder(orderId, PROCESSING, false, null);
    List<Item> expectedItems = processing.lines().stream().map(Line::item).toList();
    when(inventory.reserve(orderId, expectedItems)).thenReturn(true);
    AtomicReference<PurchaseOrder> next = stubAdvance(orderId, processing);

    // Act
    orderService.process(orderId);

    // Assert
    assertEquals(PROCESSING, next.get().status());
    assertTrue(next.get().paymentRequested());
    assertNull(next.get().paymentResult());
  }

  @Test
  void processRejectsOrderWhenInventoryIsUnavailable() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    PurchaseOrder processing = sampleOrder(orderId, PROCESSING, false, null);
    List<Item> expectedItems = processing.lines().stream().map(Line::item).toList();
    when(inventory.reserve(orderId, expectedItems)).thenReturn(false);
    AtomicReference<PurchaseOrder> next = stubAdvance(orderId, processing);

    // Act
    orderService.process(orderId);

    // Assert
    assertEquals(REJECTED, next.get().status());
    assertEquals("INVENTORY_UNAVAILABLE", next.get().rejectionReason());
    assertFalse(next.get().paymentRequested());
  }

  @Test
  void processWaitsWhenPaymentIsRequestedWithoutResult() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    PurchaseOrder waiting = sampleOrder(orderId, PROCESSING, true, null);
    AtomicReference<PurchaseOrder> next = stubAdvance(orderId, waiting);

    // Act
    orderService.process(orderId);

    // Assert
    assertEquals(waiting, next.get());
    verify(inventory, never()).settle(any(), any(Boolean.class));
  }

  @Test
  void processConfirmsOrderAndSettlesInventoryWhenPaymentApproved() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    PurchaseOrder paid = sampleOrder(orderId, PROCESSING, true, APPROVED);
    AtomicReference<PurchaseOrder> next = stubAdvance(orderId, paid);

    // Act
    orderService.process(orderId);

    // Assert
    assertEquals(CONFIRMED, next.get().status());
    assertNull(next.get().rejectionReason());
    verify(inventory).settle(orderId, true);
  }

  @Test
  void processRejectsOrderAndReleasesInventoryWhenPaymentDeclined() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    PurchaseOrder declined = sampleOrder(orderId, PROCESSING, true, DECLINED);
    AtomicReference<PurchaseOrder> next = stubAdvance(orderId, declined);

    // Act
    orderService.process(orderId);

    // Assert
    assertEquals(REJECTED, next.get().status());
    assertEquals("PAYMENT_DECLINED", next.get().rejectionReason());
    verify(inventory).settle(orderId, false);
  }

  @Test
  void listsPaginatedOrdersWithComputedOffsetAndFilters() {
    // Arrange
    UUID customerId = UUID.randomUUID();
    OrderSearch search = new OrderSearch(2, 10, customerId, CONFIRMED);
    OrderPage expected = new OrderPage(
        List.of(sampleOrder(UUID.randomUUID(), CONFIRMED, true, APPROVED)), 25L, true);
    when(store.findOrders(customerId, CONFIRMED, 20, 10)).thenReturn(expected);

    // Act
    OrderPage result = orderService.list(search);

    // Assert
    assertEquals(expected, result);
    verify(store).findOrders(customerId, CONFIRMED, 20, 10);
  }

  @Test
  void rejectsInvalidPaginationInOrderSearch() {
    // Arrange & Act
    OrderFailure negativePage = assertThrows(OrderFailure.class,
        () -> new OrderSearch(-1, 20, null, null));
    OrderFailure zeroSize = assertThrows(OrderFailure.class,
        () -> new OrderSearch(0, 0, null, null));
    OrderFailure oversizedPage = assertThrows(OrderFailure.class,
        () -> new OrderSearch(0, 101, null, null));

    // Assert
    assertEquals(INVALID_ORDER, negativePage.reason());
    assertEquals(INVALID_ORDER, zeroSize.reason());
    assertEquals(INVALID_ORDER, oversizedPage.reason());
  }

  @Test
  void recordsPaymentResultThroughOrderAdvance() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    PurchaseOrder waiting = sampleOrder(orderId, PROCESSING, true, null);
    AtomicReference<PurchaseOrder> next = stubAdvance(orderId, waiting);

    // Act
    orderService.recordPayment(orderId, new BigDecimal("30.00"), APPROVED);

    // Assert
    assertEquals(APPROVED, next.get().paymentResult());
  }

  @Test
  void findsPendingOrdersAndDefersFailedOrder() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    when(store.pending()).thenReturn(List.of(orderId));

    // Act
    List<UUID> pending = orderService.findPendingOrders();
    orderService.defer(orderId);

    // Assert
    assertEquals(List.of(orderId), pending);
    verify(store).defer(orderId);
  }

  private AtomicReference<PurchaseOrder> stubAdvance(UUID orderId, PurchaseOrder current) {
    AtomicReference<PurchaseOrder> result = new AtomicReference<>();
    doAnswer(invocation -> {
      UnaryOperator<PurchaseOrder> step = invocation.getArgument(1);
      result.set(step.apply(current));
      return null;
    }).when(store).advance(eq(orderId), any());
    return result;
  }

  private static PurchaseOrder sampleOrder(UUID orderId, Status status, boolean paymentRequested,
      PaymentOutcome paymentResult) {
    return new PurchaseOrder(
        orderId,
        UUID.randomUUID(),
        APPROVED,
        OffsetDateTime.now(ZoneOffset.UTC),
        status,
        null,
        List.of(new Line(new Item(UUID.randomUUID(), 2), new BigDecimal("15.00"))),
        paymentRequested,
        paymentResult);
  }
}
