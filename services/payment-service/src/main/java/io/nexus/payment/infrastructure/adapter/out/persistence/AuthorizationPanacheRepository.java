package io.nexus.payment.infrastructure.adapter.out.persistence;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
public class AuthorizationPanacheRepository implements PanacheRepositoryBase<AuthorizationEntity, UUID> {

  int insertIfAbsent(UUID orderId, BigDecimal amount, String currency, String outcome) {
    return getEntityManager().createNativeQuery("""
        INSERT INTO payment_authorizations (order_id, amount, currency, outcome)
        VALUES (:id, :amount, :currency, :outcome)
        ON CONFLICT (order_id) DO NOTHING
        """)
        .setParameter("id", orderId)
        .setParameter("amount", amount)
        .setParameter("currency", currency)
        .setParameter("outcome", outcome)
        .executeUpdate();
  }

  Optional<AuthorizationEntity> findNextUnpublishedForUpdate() {
    var next = getEntityManager().createNativeQuery("""
        SELECT * FROM payment_authorizations WHERE published = FALSE
        ORDER BY authorized_at, order_id LIMIT 1 FOR UPDATE SKIP LOCKED
        """, AuthorizationEntity.class).getResultList();
    if (next.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of((AuthorizationEntity) next.getFirst());
  }
}
