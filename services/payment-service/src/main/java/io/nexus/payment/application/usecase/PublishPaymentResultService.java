package io.nexus.payment.application.usecase;

import io.nexus.payment.application.port.in.PublishPaymentResultUseCase;
import io.nexus.payment.application.port.out.AuthorizationRepository;
import io.nexus.payment.application.port.out.PaymentResultPublisher;

public class PublishPaymentResultService implements PublishPaymentResultUseCase {

  private final AuthorizationRepository repository;
  private final PaymentResultPublisher publisher;

  public PublishPaymentResultService(AuthorizationRepository repository,
      PaymentResultPublisher publisher) {
    this.repository = repository;
    this.publisher = publisher;
  }

  @Override
  public boolean publishNext() {
    return repository.publishNext(publisher::publish);
  }
}
