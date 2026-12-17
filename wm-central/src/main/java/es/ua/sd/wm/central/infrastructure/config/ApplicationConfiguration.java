package es.ua.sd.wm.central.infrastructure.config;

import es.ua.sd.wm.central.application.AuditLog;
import es.ua.sd.wm.central.application.CentralOrders;
import es.ua.sd.wm.central.application.IrrigationService;
import es.ua.sd.wm.central.application.StationAuthenticator;
import es.ua.sd.wm.central.application.StationRegistrations;
import es.ua.sd.wm.central.application.StationRegistry;
import es.ua.sd.wm.central.application.WeatherAlerts;
import es.ua.sd.wm.central.application.port.out.AuditRepository;
import es.ua.sd.wm.central.application.port.out.CredentialRepository;
import es.ua.sd.wm.central.application.port.out.StationConnections;
import es.ua.sd.wm.central.application.port.out.StationKeyRepository;
import es.ua.sd.wm.central.application.port.out.IrrigationProgressPublisher;
import es.ua.sd.wm.central.application.port.out.IrrigationRepository;
import es.ua.sd.wm.central.application.port.out.OngoingIrrigationRepository;
import es.ua.sd.wm.central.application.port.out.OperatorNotifier;
import es.ua.sd.wm.central.application.port.out.OperatorRepository;
import es.ua.sd.wm.central.application.port.out.StationChangePublisher;
import es.ua.sd.wm.central.application.port.out.StationCommandSender;
import es.ua.sd.wm.central.application.port.out.StationRepository;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Crea los servicios de la capa de aplicación. Esas clases no llevan anotaciones de Spring:
 * así la lógica no depende del framework.
 */
@Configuration
class ApplicationConfiguration {

    /** Spring pasa en la lista todos los beans que implementan StationChangePublisher. */
    @Bean
    StationRegistry stationRegistry(StationRepository repository, List<StationChangePublisher> changePublishers) {
        return new StationRegistry(repository, changePublishers);
    }

    /**
     * stop() para el temporizador que espera las respuestas de las estaciones. Spring pasa en la
     * lista los dos que muestran el progreso de los riegos: el panel y Kafka (para WM_FO).
     */
    @Bean(destroyMethod = "stop")
    IrrigationService irrigationService(StationRegistry registry, OperatorRepository operators,
                                        StationCommandSender commands, OperatorNotifier notifier,
                                        List<IrrigationProgressPublisher> progressPublishers,
                                        IrrigationRepository history, OngoingIrrigationRepository ongoingIrrigations,
                                        AuditLog audit,
                                        @Value("${irrigation.answer-timeout-seconds}") long answerTimeoutSeconds) {
        return new IrrigationService(registry, operators, commands, notifier, progressPublishers, history,
                ongoingIrrigations, audit, Duration.ofSeconds(answerTimeoutSeconds));
    }

    @Bean
    AuditLog auditLog(AuditRepository repository) {
        return new AuditLog(repository);
    }

    @Bean
    StationRegistrations stationRegistrations(CredentialRepository credentials, StationKeyRepository keys,
                                              StationConnections connections, StationRegistry registry,
                                              AuditLog audit) {
        return new StationRegistrations(credentials, keys, connections, registry, audit);
    }

    @Bean
    StationAuthenticator stationAuthenticator(CredentialRepository credentials, StationKeyRepository keys,
                                              StationConnections connections, AuditLog audit,
                                              @Value("${station.credentials-validity-hours}") long validityHours) {
        return new StationAuthenticator(credentials, keys, connections, audit, Clock.systemUTC(),
                Duration.ofHours(validityHours));
    }

    @Bean
    WeatherAlerts weatherAlerts(StationRegistry registry, AuditLog audit) {
        return new WeatherAlerts(registry, audit);
    }

    @Bean
    CentralOrders centralOrders(StationRegistry registry, IrrigationService irrigations,
                                StationAuthenticator authenticator) {
        return new CentralOrders(registry, irrigations, authenticator);
    }
}
