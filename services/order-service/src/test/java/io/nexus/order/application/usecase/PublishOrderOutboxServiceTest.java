package io.nexus.order.application.usecase;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.nexus.order.application.port.out.OrderEventPublisher;
import io.nexus.order.application.port.out.OrderOutboxStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PublishOrderOutboxServiceTest {

  @Mock
  OrderOutboxStore outboxStore;

  @Mock
  OrderEventPublisher eventPublisher;

  @InjectMocks
  PublishOrderOutboxService service;

  @Test
  void returnsTrueWhenNextOutboxEventIsPublished() {
    // Arrange
    when(outboxStore.publishNext(eventPublisher)).thenReturn(true);

    // Act
    boolean published = service.publishNext();

    // Assert
    assertTrue(published);
    verify(outboxStore).publishNext(eventPublisher);
  }

  @Test
  void returnsFalseWhenNoOutboxEventsArePending() {
    // Arrange
    when(outboxStore.publishNext(eventPublisher)).thenReturn(false);

    // Act
    boolean published = service.publishNext();

    // Assert
    assertFalse(published);
    verify(outboxStore).publishNext(eventPublisher);
  }
}
