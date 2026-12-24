package io.nexus.payment.infrastructure.config;

import io.nexus.payment.application.port.in.AuthorizePaymentUseCase;
import io.nexus.payment.application.port.in.PublishPaymentResultUseCase;
import io.nexus.payment.application.port.out.AuthorizationRepository;
import io.nexus.payment.application.port.out.PaymentResultPublisher;
import io.nexus.payment.application.usecase.AuthorizePaymentService;
import io.nexus.payment.application.usecase.PublishPaymentResultService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;

@ApplicationScoped
public class PaymentConfiguration {

  @Produces
  @ApplicationScoped
  AuthorizePaymentUseCase authorizePaymentUseCase(AuthorizationRepository repository) {
    return new AuthorizePaymentService(repository);
  }

  @Produces
  @ApplicationScoped
  PublishPaymentResultUseCase publishPaymentResultUseCase(AuthorizationRepository repository,
      PaymentResultPublisher publisher) {
    return new PublishPaymentResultService(repository, publisher);
  }
}
