package io.nexus.payment.application;

import static io.nexus.payment.domain.Authorization.Outcome.APPROVED;
import static io.nexus.payment.domain.Authorization.Outcome.DECLINED;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import io.nexus.payment.domain.Authorization;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AuthorizePaymentTest {

  @Mock
  AuthorizePayment.Store store;

  @InjectMocks
  AuthorizePayment authorizePayment;

  @Test
  void savesNormalizedApprovedAuthorization() {
    // Arrange
    UUID orderId = UUID.randomUUID();

    // Act
    authorizePayment.authorize(orderId, new BigDecimal("49.5"), "PEN", APPROVED);

    // Assert
    verify(store).saveIfConsistent(
        new Authorization(orderId, new BigDecimal("49.50"), "PEN", APPROVED));
  }

  @Test
  void savesNormalizedDeclinedAuthorization() {
    // Arrange
    UUID orderId = UUID.randomUUID();

    // Act
    authorizePayment.authorize(orderId, new BigDecimal("0"), "PEN", DECLINED);

    // Assert
    verify(store).saveIfConsistent(
        new Authorization(orderId, new BigDecimal("0.00"), "PEN", DECLINED));
  }

  @Test
  void rejectsInvalidRequestWithoutCallingStore() {
    // Arrange
    UUID orderId = UUID.randomUUID();

    // Act & Assert
    assertThrows(IllegalArgumentException.class,
        () -> authorizePayment.authorize(orderId, new BigDecimal("10.00"), "USD", APPROVED));
    verify(store, never()).saveIfConsistent(any());
  }
}
