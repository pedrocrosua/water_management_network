package es.ua.sd.wm.central.application;

import es.ua.sd.wm.central.application.port.out.OperatorRepository;
import es.ua.sd.wm.central.domain.Operator;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/** Operarios en memoria en lugar de la tabla de SQLite. */
class InMemoryOperators implements OperatorRepository {

    private final Map<String, Operator> operators = new TreeMap<>();

    void add(Operator operator) {
        operators.put(operator.id(), operator);
    }

    @Override
    public Optional<Operator> find(String operatorId) {
        return Optional.ofNullable(operators.get(operatorId));
    }

    @Override
    public List<Operator> findAll() {
        return new ArrayList<>(operators.values());
    }
}
