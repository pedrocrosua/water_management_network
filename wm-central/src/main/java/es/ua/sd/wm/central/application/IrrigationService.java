package es.ua.sd.wm.central.application;

import es.ua.sd.wm.central.application.port.out.IrrigationProgressPublisher;
import es.ua.sd.wm.central.application.port.out.IrrigationRepository;
import es.ua.sd.wm.central.application.port.out.OngoingIrrigationRepository;
import es.ua.sd.wm.central.application.port.out.OperatorNotifier;
import es.ua.sd.wm.central.application.port.out.OperatorRepository;
import es.ua.sd.wm.central.application.port.out.StationCommandSender;
import es.ua.sd.wm.central.domain.AuditAction;
import es.ua.sd.wm.central.domain.IrrigationRecord;
import es.ua.sd.wm.central.domain.OngoingIrrigation;
import es.ua.sd.wm.central.domain.Operator;
import es.ua.sd.wm.central.domain.Station;
import es.ua.sd.wm.common.event.CommandAck;
import es.ua.sd.wm.common.event.CommandType;
import es.ua.sd.wm.common.event.IrrigationEnded;
import es.ua.sd.wm.common.event.IrrigationRequest;
import es.ua.sd.wm.common.event.NotificationType;
import es.ua.sd.wm.common.event.OperatorNotification;
import es.ua.sd.wm.common.event.StationCommand;
import es.ua.sd.wm.common.event.Telemetry;
import es.ua.sd.wm.common.model.EndReason;
import es.ua.sd.wm.common.model.IrrigationSource;
import es.ua.sd.wm.common.model.StationState;
import es.ua.sd.wm.common.web.ClientAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Decide si se autoriza una petición de riego y sigue cada riego hasta que termina.
 *
 * <p>Pasos: validar la petición, pedir al Engine que abra la válvula (START) y esperar su
 * respuesta. La estación solo pasa a IRRIGATING cuando el Engine confirma. Si no responde a
 * tiempo, se deniega, para que la estación no se quede esperando.
 *
 * <p>Durante el riego, la telemetría va al panel y a WM_FO. Cuando el Engine avisa del final, la estación
 * vuelve a estar disponible, el riego se guarda y el operario recibe un resumen. Si aparece una
 * fuga, WM_Central corta el riego sin esperar al Engine.
 *
 * <p>Hilos: llaman a esta clase los listeners de Kafka, el temporizador y los Monitores (cuando
 * avisan de una fuga). Los métodos que usan los mapas son synchronized, o solo se llaman desde uno
 * que lo es: se ejecutan de uno en uno, así que ninguno ve un riego a medio cambiar.
 */
public class IrrigationService {

    private static final Logger log = LoggerFactory.getLogger(IrrigationService.class);

    private final StationRegistry registry;
    private final OperatorRepository operators;
    private final StationCommandSender commands;
    private final OperatorNotifier notifier;
    private final List<IrrigationProgressPublisher> progressPublishers;
    private final IrrigationRepository history;
    private final OngoingIrrigationRepository ongoingRepository;
    private final AuditLog audit;
    private final Duration answerTimeout;
    // Peticiones enviadas a una estación que esperan su respuesta; una por estación.
    private final Map<String, IrrigationRequest> waitingByStation = new HashMap<>();
    // Riegos en curso; uno por estación.
    private final Map<String, OngoingIrrigation> ongoingByStation = new HashMap<>();
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();

    /**
     * @param progressPublishers quienes muestran el progreso de cada riego: el panel y WM_FO
     */
    public IrrigationService(StationRegistry registry, OperatorRepository operators,
                             StationCommandSender commands, OperatorNotifier notifier,
                             List<IrrigationProgressPublisher> progressPublishers, IrrigationRepository history,
                             OngoingIrrigationRepository ongoingRepository, AuditLog audit,
                             Duration answerTimeout) {
        this.registry = registry;
        this.operators = operators;
        this.commands = commands;
        this.notifier = notifier;
        this.progressPublishers = progressPublishers;
        this.history = history;
        this.ongoingRepository = ongoingRepository;
        this.audit = audit;
        this.answerTimeout = answerTimeout;
        recoverOngoingIrrigations();
    }

    /**
     * Si WM_Central se cayó con riegos en marcha, los recupera de SQLite: su telemetría y su final
     * siguen llegando por Kafka, y así no se pierde ningún riego.
     */
    private void recoverOngoingIrrigations() {
        for (OngoingIrrigation irrigation : ongoingRepository.findAll()) {
            ongoingByStation.put(irrigation.request().stationId(), irrigation);
            log.info("Recovered request {} in progress in {}", irrigation.request().requestId(),
                    irrigation.request().stationId());
        }
    }

    public synchronized void request(IrrigationRequest request) {
        String stationId = request.stationId();
        log.info("Irrigation request {} for {} ({} s)", request.requestId(), stationId, request.limitSeconds());
        audit.record(actorOf(request), ipOf(request), AuditAction.IRRIGATION_REQUESTED,
                stationId + ", " + request.limitSeconds() + " s (petición " + request.requestId() + ")");
        tell(request, NotificationType.RECEIVED,
                "Request received for " + stationId + " (" + request.limitSeconds() + " s)");
        tell(request, NotificationType.VALIDATING, "Checking the station and the operator");

        Optional<String> reasonToDeny = findReasonToDeny(request);
        if (reasonToDeny.isPresent()) {
            deny(request, reasonToDeny.get());
            return;
        }
        if (waitingByStation.containsKey(stationId)) {
            deny(request, stationId + " is already handling another request");
            return;
        }

        waitingByStation.put(stationId, request);
        commands.send(startCommand(request));
        tell(request, NotificationType.AUTHORIZATION_REQUESTED, "Waiting for " + stationId + " to open its valve");
        // El temporizador no se cancela: si la respuesta ya llegó, giveUpWaiting no encuentra la petición.
        timer.schedule(() -> giveUpWaiting(request), answerTimeout.toMillis(), TimeUnit.MILLISECONDS);
    }

    /** Respuesta del Engine a una orden. De momento solo importan las de START. */
    public synchronized void commandAnswered(CommandAck answer) {
        if (answer.command() != CommandType.START) {
            return;
        }
        IrrigationRequest request = findWaiting(answer.stationId(), answer.requestId());
        if (request == null) {
            closeValveIfOpenedLate(answer);
            return;
        }
        waitingByStation.remove(answer.stationId());
        if (!answer.accepted()) {
            deny(request, answer.reason());
            return;
        }

        // Nunca está vacío: las estaciones no se borran del registro.
        Station station = registry.startIrrigation(answer.stationId()).orElseThrow();
        if (station.state() != StationState.IRRIGATING) {
            // Algo pasó mientras se esperaba (por ejemplo, una fuga): hay que volver a cerrar la válvula.
            commands.send(stopCommand(answer.requestId(), answer.stationId(), null));
            deny(request, answer.stationId() + " is no longer available (" + station.state() + ")");
            return;
        }
        // Empieza con 0 litros en 0 segundos; la telemetría lo irá actualizando.
        OngoingIrrigation irrigation = new OngoingIrrigation(request, Instant.now(), 0, 0);
        ongoingByStation.put(answer.stationId(), irrigation);
        ongoingRepository.save(irrigation); // por si WM_Central se cae antes de que termine
        log.info("{} is irrigating for request {}", answer.stationId(), answer.requestId());
        audit.record(answer.stationId(), null, AuditAction.IRRIGATION_STARTED,
                "Petición " + request.requestId() + " de " + actorOf(request) + ", " + request.limitSeconds() + " s");
        tell(request, NotificationType.AUTHORIZED, answer.stationId() + " is irrigating");
    }

    /** Un segundo de riego. Se ignora la telemetría de un riego que WM_Central no conoce. */
    public synchronized void telemetryReceived(Telemetry telemetry) {
        OngoingIrrigation irrigation = findOngoing(telemetry.stationId(), telemetry.requestId());
        if (irrigation == null) {
            return;
        }
        // Se apunta lo que lleva regado: si una fuga corta el riego, es lo que se guarda.
        ongoingByStation.put(telemetry.stationId(), irrigation.withProgress(telemetry));
        for (IrrigationProgressPublisher publisher : progressPublishers) {
            publisher.publish(telemetry);
        }
    }

    /** Los riegos en marcha ahora mismo (para API_Central). */
    public synchronized List<OngoingIrrigation> ongoingIrrigations() {
        return List.copyOf(ongoingByStation.values());
    }

    /** El Engine cerró la válvula: se libera la estación, se guarda el riego y se avisa al operario. */
    public synchronized void irrigationEnded(IrrigationEnded ended) {
        OngoingIrrigation irrigation = findOngoing(ended.stationId(), ended.requestId());
        if (irrigation == null) {
            // Por ejemplo, el final que envía un Engine al recuperarse, cuando la avería ya cortó el riego.
            log.info("{} sent the end of request {} ({}), which was already closed here",
                    ended.stationId(), ended.requestId(), ended.reason());
            return;
        }
        ongoingByStation.remove(ended.stationId());
        registry.endIrrigation(ended.stationId());
        saveAndNotify(irrigation, ended);
    }

    /**
     * El Monitor avisa de una fuga: la estación pasa a LEAK y, si estaba regando, el riego se
     * corta. No se espera al Engine, porque puede estar caído: se guarda lo que llevaba regado.
     */
    public synchronized void leakReported(String stationId) {
        registry.reportLeak(stationId);
        cutOngoingIrrigation(stationId, EndReason.LEAK);
    }

    /**
     * El Monitor de la estación se conecta. Si WM_Central se reinició con un riego en marcha en
     * esa estación, la estación sigue regando.
     */
    public synchronized Station monitorConnected(String stationId) {
        Station station = registry.connect(stationId);
        if (ongoingByStation.containsKey(stationId)) {
            station = registry.startIrrigation(stationId).orElseThrow();
        }
        return station;
    }

    /**
     * Se cae el Monitor de la estación: pasa a DISCONNECTED y, si estaba regando, el riego se
     * corta igual que con una fuga.
     */
    public synchronized void monitorDisconnected(String stationId) {
        registry.disconnect(stationId);
        cutOngoingIrrigation(stationId, EndReason.DISCONNECTED);
    }

    /** WM_Central bloquea la estación (CU-10): pasa a naranja y, si estaba regando, el riego se corta. */
    public synchronized void stationBlocked(String stationId) {
        registry.block(stationId);
        cutOngoingIrrigation(stationId, EndReason.BLOCKED);
    }

    /** «Restaurar clave»: la estación pasa a naranja y, si estaba regando, el riego se corta. */
    public synchronized void keyRevoked(String stationId) {
        registry.revokeKey(stationId);
        cutOngoingIrrigation(stationId, EndReason.KEY_REVOKED);
    }

    /** Para el temporizador al apagar WM_Central. */
    public void stop() {
        timer.shutdownNow();
    }

    private Optional<String> findReasonToDeny(IrrigationRequest request) {
        Optional<Station> station = registry.find(request.stationId());
        if (station.isEmpty()) {
            return Optional.of("Unknown station " + request.stationId());
        }
        if (request.operatorId() != null) {
            Optional<Operator> operator = operators.find(request.operatorId());
            if (operator.isEmpty()) {
                return Optional.of("Unknown operator " + request.operatorId());
            }
            if (!operator.get().active()) {
                return Optional.of("Operator " + request.operatorId() + " is not active");
            }
        }
        StationState state = station.get().state();
        if (state != StationState.AVAILABLE) {
            return Optional.of(request.stationId() + " is not available (" + state + ")");
        }
        return Optional.empty();
    }

    /** La estación no respondió a tiempo. Solo deniega si la petición sigue esperando. */
    private synchronized void giveUpWaiting(IrrigationRequest request) {
        if (findWaiting(request.stationId(), request.requestId()) != null) {
            waitingByStation.remove(request.stationId());
            deny(request, request.stationId() + " did not answer");
        }
    }

    /** Devuelve la petición que espera esa respuesta, o null si no la hay. */
    private IrrigationRequest findWaiting(String stationId, String requestId) {
        IrrigationRequest waiting = waitingByStation.get(stationId);
        if (waiting == null || !waiting.requestId().equals(requestId)) {
            return null;
        }
        return waiting;
    }

    /** Si el Engine abrió la válvula para una petición ya denegada, se le ordena cerrarla. */
    private void closeValveIfOpenedLate(CommandAck answer) {
        if (answer.accepted()) {
            log.warn("{} accepted request {} too late; sending STOP", answer.stationId(), answer.requestId());
            commands.send(stopCommand(answer.requestId(), answer.stationId(), null));
        }
    }

    /** Devuelve el riego en curso de esa petición, o null si no lo hay. */
    private OngoingIrrigation findOngoing(String stationId, String requestId) {
        OngoingIrrigation irrigation = ongoingByStation.get(stationId);
        if (irrigation == null || !irrigation.request().requestId().equals(requestId)) {
            return null;
        }
        return irrigation;
    }

    /**
     * Si la estación está regando, ordena al Engine cerrar la válvula, guarda lo que llevaba
     * regado y avisa al operario. No espera al Engine, porque puede estar caído.
     */
    private void cutOngoingIrrigation(String stationId, EndReason reason) {
        OngoingIrrigation irrigation = ongoingByStation.remove(stationId);
        if (irrigation == null) {
            return; // no estaba regando
        }
        IrrigationRequest request = irrigation.request();
        log.warn("Stopping request {} in {} ({})", request.requestId(), stationId, reason);
        commands.send(stopCommand(request.requestId(), stationId, reason));
        IrrigationEnded ended = new IrrigationEnded(request.requestId(), stationId, request.operatorId(),
                irrigation.litres(), irrigation.seconds(), reason);
        saveAndNotify(irrigation, ended);
    }

    /** Guarda el riego terminado y envía el resumen al operario. */
    private void saveAndNotify(OngoingIrrigation irrigation, IrrigationEnded ended) {
        IrrigationRequest request = irrigation.request();
        history.save(new IrrigationRecord(ended.stationId(), request.operatorId(), request.source(),
                irrigation.startedAt(), Instant.now(), request.limitSeconds(), ended.totalLitres(), ended.reason()));
        ongoingRepository.delete(request.requestId()); // ya está en el historial
        // Locale.ROOT: los decimales siempre con punto (12.5 L), sea cual sea el idioma del sistema.
        String message = String.format(Locale.ROOT, "%s finished (%s): %.1f L in %d s",
                ended.stationId(), ended.reason(), ended.totalLitres(), ended.durationSeconds());
        log.info(message);
        audit.record(ended.stationId(), null, AuditAction.IRRIGATION_ENDED, message);
        tell(request, NotificationType.IRRIGATION_ENDED, message, ended);
    }

    private static StationCommand startCommand(IrrigationRequest request) {
        // El último campo (motivo de parada) solo se usa en STOP.
        return new StationCommand(request.requestId(), CommandType.START, request.stationId(),
                request.operatorId(), request.limitSeconds(), null);
    }

    /** STOP no lleva operario ni tiempo límite. Sin motivo (null), el Engine lo cuenta como parada manual. */
    private static StationCommand stopCommand(String requestId, String stationId, EndReason reason) {
        return new StationCommand(requestId, CommandType.STOP, stationId, null, null, reason);
    }

    private void deny(IrrigationRequest request, String reason) {
        log.info("Request {} denied: {}", request.requestId(), reason);
        audit.record(actorOf(request), ipOf(request), AuditAction.IRRIGATION_DENIED,
                reason + " (petición " + request.requestId() + ")");
        tell(request, NotificationType.DENIED, reason);
        if (request.source() == IrrigationSource.STATION) {
            // Se pidió desde el menú de la estación: no hay operario, así que se le contesta a ella.
            commands.send(new StationCommand(request.requestId(), CommandType.DENIED, request.stationId(),
                    null, null, null));
        }
    }

    private void tell(IrrigationRequest request, NotificationType type, String message) {
        tell(request, type, message, null);
    }

    /** Quién pide el riego, para la auditoría: el operario o, en el riego manual, la estación. */
    private static String actorOf(IrrigationRequest request) {
        return request.operatorId() != null ? request.operatorId() : request.stationId();
    }

    /** La IP que declara quien pide el riego; solo se guarda si tiene forma de IP. */
    private static String ipOf(IrrigationRequest request) {
        return ClientAddress.looksLikeIp(request.sourceIp()) ? request.sourceIp() : null;
    }

    /** Avisa al operario de la petición. Si la petición no viene de un operario, no se avisa a nadie. */
    private void tell(IrrigationRequest request, NotificationType type, String message, IrrigationEnded summary) {
        if (request.operatorId() != null) {
            notifier.notify(new OperatorNotification(request.requestId(), request.operatorId(),
                    request.stationId(), type, message, summary));
        }
    }
}
