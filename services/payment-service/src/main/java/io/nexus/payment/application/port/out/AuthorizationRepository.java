package io.nexus.payment.application.port.out;

import io.nexus.payment.domain.model.Authorization;
import java.util.function.Consumer;

public interface AuthorizationRepository {

  void saveIfConsistent(Authorization authorization);

  boolean publishNext(Consumer<Authorization> publisher);
}
