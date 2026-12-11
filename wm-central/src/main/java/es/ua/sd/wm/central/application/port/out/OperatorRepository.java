package es.ua.sd.wm.central.application.port.out;

import es.ua.sd.wm.central.domain.Operator;
import java.util.List;
import java.util.Optional;

/** Dónde se guardan los operarios registrados. */
public interface OperatorRepository {

    Optional<Operator> find(String operatorId);

    /** Todos los operarios, ordenados por id (para API_Central). */
    List<Operator> findAll();
}
