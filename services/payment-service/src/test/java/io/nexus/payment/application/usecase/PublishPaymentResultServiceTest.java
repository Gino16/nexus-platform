package io.nexus.payment.application.usecase;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.nexus.payment.application.port.out.AuthorizationRepository;
import io.nexus.payment.application.port.out.PaymentResultPublisher;
import io.nexus.payment.domain.model.Authorization;
import io.nexus.payment.domain.model.Authorization.Outcome;
import java.math.BigDecimal;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PublishPaymentResultServiceTest {

  @Mock
  AuthorizationRepository repository;

  @Mock
  PaymentResultPublisher publisher;

  @InjectMocks
  PublishPaymentResultService service;

  @Test
  void publishesPendingAuthorizationThroughPublisherAndReturnsTrue() {
    // Arrange
    Authorization authorization = new Authorization(
        UUID.randomUUID(), new BigDecimal("25.00"), "PEN", Outcome.APPROVED);
    when(repository.publishNext(any())).thenAnswer(invocation -> {
      Consumer<Authorization> consumer = invocation.getArgument(0);
      consumer.accept(authorization);
      return true;
    });

    // Act
    boolean published = service.publishNext();

    // Assert
    assertTrue(published);
    verify(publisher).publish(authorization);
  }

  @Test
  void returnsFalseWhenNoPendingAuthorizationExists() {
    // Arrange
    when(repository.publishNext(any())).thenReturn(false);

    // Act
    boolean published = service.publishNext();

    // Assert
    assertFalse(published);
  }
}
