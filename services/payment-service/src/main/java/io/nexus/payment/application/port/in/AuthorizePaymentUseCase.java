package io.nexus.payment.application.port.in;

import io.nexus.payment.domain.model.Authorization.Outcome;
import java.math.BigDecimal;
import java.util.UUID;

public interface AuthorizePaymentUseCase {

  void authorize(UUID orderId, BigDecimal amount, String currency, Outcome requestedOutcome);
}
