package io.nexus.payment.application.port.out;

import io.nexus.payment.domain.model.Authorization;

public interface PaymentResultPublisher {

  void publish(Authorization authorization);
}
