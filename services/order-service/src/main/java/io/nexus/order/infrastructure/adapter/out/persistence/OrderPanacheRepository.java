package io.nexus.order.infrastructure.adapter.out.persistence;

import io.quarkus.hibernate.orm.panache.PanacheQuery;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
public class OrderPanacheRepository implements PanacheRepositoryBase<OrderEntity, UUID> {

  int insertIfAbsent(UUID id, UUID customerId, String paymentOutcome, OffsetDateTime createdAt) {
    return getEntityManager().createNativeQuery("""
        INSERT INTO purchase_orders (id, customer_id, payment_outcome, status, created_at)
        VALUES (:id, :customer, :payment, 'PENDING', :created)
        ON CONFLICT (id) DO NOTHING
        """)
        .setParameter("id", id)
        .setParameter("customer", customerId)
        .setParameter("payment", paymentOutcome)
        .setParameter("created", createdAt)
        .executeUpdate();
  }

  PanacheQuery<OrderEntity> findOrders(UUID customerId, String status) {
    StringBuilder query = new StringBuilder("1 = 1");
    Map<String, Object> parameters = new HashMap<>();
    if (customerId != null) {
      query.append(" and customerId = :customerId");
      parameters.put("customerId", customerId);
    }
    if (status != null) {
      query.append(" and status = :status");
      parameters.put("status", status);
    }
    query.append(" order by createdAt desc, id desc");
    return find(query.toString(), parameters);
  }

  List<UUID> findPendingIds(OffsetDateTime now) {
    return find("""
        status in ('PENDING','PROCESSING') and nextAttempt <= ?1
        and (paymentRequested = false or paymentResult is not null) order by nextAttempt, id
        """, now).page(0, 20).list().stream().map(entity -> entity.id).toList();
  }

  void deferNextAttempt(UUID id, OffsetDateTime nextAttempt) {
    update("nextAttempt = ?1 where id = ?2", nextAttempt, id);
  }

  void enqueueOutbox(UUID orderId, String eventType) {
    getEntityManager().createNativeQuery("""
        INSERT INTO order_outbox (order_id, event_type) VALUES (:id, :event)
        """)
        .setParameter("id", orderId)
        .setParameter("event", eventType)
        .executeUpdate();
  }

  Optional<OutboxRow> findNextUnpublishedOutbox() {
    var rows = getEntityManager().unwrap(org.hibernate.Session.class).createNativeQuery("""
        SELECT order_id, event_type, CAST(EXTRACT(EPOCH FROM created_at) * 1000 AS bigint)
        FROM order_outbox
        WHERE published = FALSE ORDER BY created_at, order_id LIMIT 1 FOR UPDATE SKIP LOCKED
        """, Object[].class).getResultList();
    if (rows.isEmpty()) {
      return Optional.empty();
    }
    var row = rows.getFirst();
    var id = (UUID) row[0];
    var type = (String) row[1];
    var timestamp = java.time.Instant.ofEpochMilli(((Number) row[2]).longValue())
        .atOffset(java.time.ZoneOffset.UTC);
    return Optional.of(new OutboxRow(id, type, timestamp));
  }

  void markOutboxPublished(UUID orderId, String eventType) {
    getEntityManager().createNativeQuery("""
        UPDATE order_outbox SET published = TRUE WHERE order_id = :id AND event_type = :type
        """)
        .setParameter("id", orderId)
        .setParameter("type", eventType)
        .executeUpdate();
  }

  record OutboxRow(UUID orderId, String eventType, OffsetDateTime occurredAt) {}
}
