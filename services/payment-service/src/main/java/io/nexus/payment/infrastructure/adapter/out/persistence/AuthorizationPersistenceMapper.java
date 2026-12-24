package io.nexus.payment.infrastructure.adapter.out.persistence;

import io.nexus.payment.domain.model.Authorization;

final class AuthorizationPersistenceMapper {

  private AuthorizationPersistenceMapper() {}

  static Authorization toDomain(AuthorizationEntity entity) {
    return new Authorization(
        entity.orderId,
        entity.amount,
        entity.currency,
        Authorization.Outcome.valueOf(entity.outcome));
  }
}
