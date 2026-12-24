package io.nexus.payment.application.usecase;

import io.nexus.payment.application.port.in.AuthorizePaymentUseCase;
import io.nexus.payment.application.port.out.AuthorizationRepository;
import io.nexus.payment.domain.model.Authorization;
import io.nexus.payment.domain.model.Authorization.Outcome;
import java.math.BigDecimal;
import java.util.UUID;

public class AuthorizePaymentService implements AuthorizePaymentUseCase {

  private final AuthorizationRepository repository;

  public AuthorizePaymentService(AuthorizationRepository repository) {
    this.repository = repository;
  }

  @Override
  public void authorize(UUID orderId, BigDecimal amount, String currency, Outcome requestedOutcome) {
    repository.saveIfConsistent(new Authorization(orderId, amount, currency, requestedOutcome));
  }
}
