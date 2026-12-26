package io.nexus.order.infrastructure.adapter.out.persistence;

import io.nexus.order.application.model.OrderPage;
import io.nexus.order.application.port.out.OrderEventPublisher;
import io.nexus.order.application.port.out.OrderOutboxStore;
import io.nexus.order.application.port.out.OrderStore;
import io.nexus.order.domain.model.PurchaseOrder;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

@ApplicationScoped
public class PostgresOrderStore implements OrderStore, OrderOutboxStore {

  private static final Logger LOG = LoggerFactory.getLogger(PostgresOrderStore.class);

  private final OrderPanacheRepository repository;

  @Inject
  public PostgresOrderStore(OrderPanacheRepository repository) {
    this.repository = repository;
  }

  @Override
  @Transactional
  public Optional<PurchaseOrder> find(UUID id) {
    return repository.findByIdOptional(id).map(OrderPersistenceMapper::toDomain);
  }

  @Override
  @Transactional
  public OrderPage findOrders(UUID customerId, PurchaseOrder.Status status, int offset, int limit) {
    var query = repository.findOrders(customerId, status == null ? null : status.name());
    long totalRecords = query.count();
    List<PurchaseOrder> orders = query.range(offset, offset + limit - 1).list().stream()
        .map(OrderPersistenceMapper::toDomain)
        .toList();
    return new OrderPage(orders, totalRecords, totalRecords > (long) offset + limit);
  }

  @Override
  @Transactional
  public PurchaseOrder insertIfAbsent(PurchaseOrder order) {
    int inserted = repository.insertIfAbsent(
        order.id(), order.customerId(), order.paymentOutcome().name(), order.createdAt());
    OrderEntity entity = repository.findById(order.id());
    if (inserted == 1) {
      order.lines().forEach(line -> entity.lines.add(OrderPersistenceMapper.toEntityLine(line)));
      return order;
    }
    return OrderPersistenceMapper.toDomain(entity);
  }

  @Override
  @Transactional
  public List<UUID> pending() {
    return repository.findPendingIds(OffsetDateTime.now());
  }

  @Override
  @Transactional
  public void advance(UUID id, UnaryOperator<PurchaseOrder> step) {
    var entity = repository.findById(id, LockModeType.PESSIMISTIC_WRITE);
    if (entity == null) {
      throw new IllegalArgumentException("Order not found: " + id);
    }
    var previous = OrderPersistenceMapper.toDomain(entity);
    var next = step.apply(previous);
    entity.status = next.status().name();
    entity.rejectionReason = next.rejectionReason();
    entity.paymentRequested = next.paymentRequested();
    entity.paymentResult = next.paymentResult() == null ? null : next.paymentResult().name();

    if (previous.status() != next.status() || previous.paymentRequested() != next.paymentRequested()) {
      LOG.info("Order state advanced: {} -> {}, paymentRequested={}, reason={}",
          previous.status(), next.status(), next.paymentRequested(), next.rejectionReason());
    }
    if (!Objects.equals(previous.paymentResult(), next.paymentResult()) && next.paymentResult() != null) {
      LOG.info("Recorded payment result on order: outcome={}, amount={}",
          next.paymentResult(), next.total());
    }
    if (next.paymentRequested() && !previous.paymentRequested()) {
      enqueue(id, "PaymentRequested");
    }
    if (next.terminal() && !previous.terminal()) {
      enqueue(id, next.status() == PurchaseOrder.Status.CONFIRMED ? "OrderConfirmed" : "OrderRejected");
    }
  }

  @Override
  @Transactional
  public void defer(UUID id) {
    repository.deferNextAttempt(id, OffsetDateTime.now().plusSeconds(5));
  }

  @Override
  @Transactional
  public boolean publishNext(OrderEventPublisher publisher) {
    var next = repository.findNextUnpublishedOutbox();
    if (next.isEmpty()) {
      return false;
    }

    var row = next.get();
    try (var ignored = MDC.putCloseable("orderId", row.orderId().toString())) {
      if ("PaymentRequested".equals(row.eventType())) {
        publisher.publishPaymentRequested(OrderPersistenceMapper.toDomain(repository.findById(row.orderId())));
      } else {
        publisher.publishOrderEvent(row.orderId(), row.eventType(), row.occurredAt());
      }
      repository.markOutboxPublished(row.orderId(), row.eventType());
      LOG.info("Marked outbox event as published: type={}", row.eventType());
    }
    return true;
  }

  private void enqueue(UUID id, String type) {
    repository.enqueueOutbox(id, type);
    LOG.info("Enqueued outbox event: type={}", type);
  }
}
