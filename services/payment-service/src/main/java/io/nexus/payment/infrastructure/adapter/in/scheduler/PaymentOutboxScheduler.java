package io.nexus.payment.infrastructure.adapter.in.scheduler;

import io.nexus.payment.application.port.in.PublishPaymentResultUseCase;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@ApplicationScoped
public class PaymentOutboxScheduler {

  private static final Logger LOG = LoggerFactory.getLogger(PaymentOutboxScheduler.class);

  private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
  private final PublishPaymentResultUseCase publishPaymentResult;

  @Inject
  public PaymentOutboxScheduler(PublishPaymentResultUseCase publishPaymentResult) {
    this.publishPaymentResult = publishPaymentResult;
  }

  void start(@Observes StartupEvent event) {
    worker.scheduleWithFixedDelay(this::publishPending, 0, 1, TimeUnit.SECONDS);
  }

  void stop(@Observes ShutdownEvent event) {
    worker.shutdownNow();
  }

  private void publishPending() {
    try {
      for (int sent = 0; sent < 20; sent++) {
        if (!publishPaymentResult.publishNext()) {
          return;
        }
      }
    } catch (RuntimeException exception) {
      LOG.warn("Payment result publication failed and will be retried", exception);
    }
  }
}
