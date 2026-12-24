package io.nexus.payment.infrastructure.adapter.out.persistence;

import io.nexus.payment.application.port.out.AuthorizationRepository;
import io.nexus.payment.domain.model.Authorization;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

@ApplicationScoped
public class PostgresAuthorizationRepository implements AuthorizationRepository {

  private static final Logger LOG = LoggerFactory.getLogger(PostgresAuthorizationRepository.class);

  private final AuthorizationPanacheRepository panacheRepository;

  @Inject
  public PostgresAuthorizationRepository(AuthorizationPanacheRepository panacheRepository) {
    this.panacheRepository = panacheRepository;
  }

  @Override
  @Transactional
  public void saveIfConsistent(Authorization authorization) {
    int inserted = panacheRepository.insertIfAbsent(
        authorization.orderId(),
        authorization.amount(),
        authorization.currency(),
        authorization.outcome().name());

    if (inserted == 0) {
      Authorization existing = AuthorizationPersistenceMapper.toDomain(
          panacheRepository.findById(authorization.orderId()));
      if (!existing.equals(authorization)) {
        throw new IllegalArgumentException(
            "Conflicting authorization for order " + authorization.orderId());
      }
      LOG.info("Reused existing payment authorization (idempotent retry): outcome={}",
          authorization.outcome());
    } else {
      LOG.info("Persisted new payment authorization: outcome={}, amount={} {}",
          authorization.outcome(), authorization.amount(), authorization.currency());
    }
  }

  @Override
  @Transactional
  public boolean publishNext(Consumer<Authorization> publisher) {
    var next = panacheRepository.findNextUnpublishedForUpdate();
    if (next.isEmpty()) {
      return false;
    }
    var entity = next.get();
    try (var ignored = MDC.putCloseable("orderId", entity.orderId.toString())) {
      publisher.accept(AuthorizationPersistenceMapper.toDomain(entity));
      entity.published = true;
      LOG.info("Marked payment authorization as published");
    }
    return true;
  }
}
