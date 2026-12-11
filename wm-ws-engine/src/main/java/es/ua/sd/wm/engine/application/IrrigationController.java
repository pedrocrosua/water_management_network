package es.ua.sd.wm.engine.application;

import es.ua.sd.wm.common.event.CommandAck;
import es.ua.sd.wm.common.event.IrrigationEnded;
import es.ua.sd.wm.common.event.StationCommand;
import es.ua.sd.wm.common.event.Telemetry;
import es.ua.sd.wm.common.model.EndReason;
import es.ua.sd.wm.engine.application.port.out.FlowMeter;
import es.ua.sd.wm.engine.application.port.out.IrrigationBackup;
import es.ua.sd.wm.engine.application.port.out.StationEventPublisher;
import es.ua.sd.wm.engine.domain.Irrigation;
import es.ua.sd.wm.engine.domain.LeakSensor;
import es.ua.sd.wm.engine.domain.Valve;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Ejecuta los riegos de la estación: cumple las órdenes de WM_Central, informa del caudal cada
 * segundo y cierra la válvula al llegar al tiempo límite o cuando alguien lo para.
 *
 * <p>Todos los métodos públicos son synchronized: una orden, el reloj y el menú nunca cambian
 * la válvula a la vez.
 */
public class IrrigationController {

    private static final Logger log = LoggerFactory.getLogger(IrrigationController.class);

    private final Valve valve;
    private final LeakSensor sensor;
    private final FlowMeter flowMeter;
    private final StationEventPublisher publisher;
    private final IrrigationBackup backup;

    private Irrigation current;
    // true mientras el Engine no tiene Monitor: la estación está averiada y no admite riegos.
    private boolean outOfOrder;

    public IrrigationController(Valve valve, LeakSensor sensor, FlowMeter flowMeter, StationEventPublisher publisher,
                                IrrigationBackup backup) {
        this.valve = valve;
        this.sensor = sensor;
        this.flowMeter = flowMeter;
        this.publisher = publisher;
        this.backup = backup;
    }

    public synchronized void execute(StationCommand command) {
        log.info("Order received: {} (request {})", command.type(), command.requestId());
        switch (command.type()) {
            case START -> start(command);
            case STOP -> stopByOrder(command);
            case DENIED -> log.warn(">>> WM_Central did not authorize the manual irrigation (request {})",
                    command.requestId());
            // WM_Central no envía otras órdenes al Engine.
            default -> log.warn("{} is not supported", command.type());
        }
    }

    public synchronized boolean isIrrigating() {
        return current != null;
    }

    public synchronized boolean isOutOfOrder() {
        return outOfOrder;
    }

    /** Se cae el Monitor: se cierra la válvula si estaba regando y no se admiten riegos hasta que vuelva. */
    public synchronized void monitorLost() {
        outOfOrder = true;
        log.warn(">>> Averiada: lost the connection with WM_WS_M. No irrigation is accepted until it comes back");
        if (current != null) {
            end(EndReason.DISCONNECTED);
        }
    }

    /**
     * Al recibir la clave del Monitor: si el Engine se cayó durante un riego, envía a WM_Central el
     * estado final que dejó guardado (lo regado hasta el último segundo) y borra la copia. No se hace
     * al arrancar porque sin la clave no se puede cifrar el mensaje.
     */
    public synchronized void recoverInterruptedIrrigation() {
        Optional<Telemetry> saved = backup.load();
        if (saved.isEmpty()) {
            return;
        }
        Telemetry last = saved.get();
        // LEAK: para WM_Central, un Engine caído es una avería de la estación.
        publisher.publish(new IrrigationEnded(last.requestId(), last.stationId(), last.operatorId(),
                last.accumulatedLitres(), last.elapsedSeconds(), EndReason.LEAK));
        log.warn(">>> Recovered request {} interrupted by a failure: {} L in {} s. Final state sent to WM_Central",
                last.requestId(), String.format("%.1f", last.accumulatedLitres()), last.elapsedSeconds());
        backup.delete();
    }

    /** El Monitor vuelve: la estación admite riegos otra vez. */
    public synchronized void monitorBack() {
        if (outOfOrder) {
            outOfOrder = false;
            log.info(">>> WM_WS_M is back: the station accepts irrigations again");
        }
    }

    /** Se llama una vez por segundo. Durante el riego, informa del caudal y comprueba el tiempo límite. */
    public synchronized void tick() {
        if (current == null) {
            return;
        }
        double flow = flowMeter.readLitresPerMinute();
        current.addSecond(flow);
        Telemetry lastSecond = new Telemetry(current.requestId(), current.stationId(), current.operatorId(),
                flow, current.litres(), current.elapsedSeconds());
        publisher.publish(lastSecond);
        backup.save(lastSecond); // si el Engine se cae, lo regado hasta aquí no se pierde
        log.info(">>> Irrigating: {} L/min, {} L in {} s",
                String.format("%.1f", flow), String.format("%.1f", current.litres()), current.elapsedSeconds());

        if (current.limitReached()) {
            end(EndReason.TIME_LIMIT);
        }
    }

    /** WM_Central ha revocado la clave: sin ella no se puede regar, así que se cierra la válvula. */
    public synchronized void keyRevoked() {
        if (current != null) {
            end(EndReason.KEY_REVOKED);
        }
    }

    /** Opción de parar del menú de la estación. Devuelve false si no había nada que parar. */
    public synchronized boolean stopFromStation() {
        if (current == null) {
            return false;
        }
        end(EndReason.MANUAL_STOP);
        return true;
    }

    private void start(StationCommand command) {
        if (outOfOrder) {
            reject(command, "Averiada: WM_WS_M is not running");
        } else if (sensor.isLeaking()) {
            reject(command, "The station has a leak");
        } else if (current != null) {
            reject(command, "The station is already irrigating");
        } else {
            valve.open();
            current = new Irrigation(command.requestId(), command.stationId(), command.operatorId(),
                    command.limitSeconds());
            // Los riegos pedidos desde WM_Central no tienen operario.
            String operator = command.operatorId() != null ? command.operatorId() : "none";
            log.info(">>> Valve OPEN: irrigating for operator {} (limit {} s)", operator, command.limitSeconds());
            accept(command);
        }
    }

    /** WM_Central para el riego; sin motivo, cuenta como parada manual. */
    private void stopByOrder(StationCommand command) {
        if (current != null) {
            end(command.reason() != null ? command.reason() : EndReason.MANUAL_STOP);
        } else {
            valve.close(); // no había riego: se asegura de que la válvula queda cerrada
        }
        accept(command);
    }

    private void end(EndReason reason) {
        valve.close();
        publisher.publish(new IrrigationEnded(current.requestId(), current.stationId(), current.operatorId(),
                current.litres(), current.elapsedSeconds(), reason));
        log.info(">>> Valve CLOSED ({}): {} L in {} s",
                reason, String.format("%.1f", current.litres()), current.elapsedSeconds());
        current = null;
        backup.delete();
    }

    private void accept(StationCommand command) {
        publisher.publish(new CommandAck(command.requestId(), command.stationId(), command.type(), true, null));
    }

    private void reject(StationCommand command, String reason) {
        log.warn("{} rejected: {}", command.type(), reason);
        publisher.publish(new CommandAck(command.requestId(), command.stationId(), command.type(), false, reason));
    }
}
