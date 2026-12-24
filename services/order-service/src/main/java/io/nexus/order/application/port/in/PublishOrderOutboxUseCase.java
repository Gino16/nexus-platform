package io.nexus.order.application.port.in;

public interface PublishOrderOutboxUseCase {

  boolean publishNext();
}
