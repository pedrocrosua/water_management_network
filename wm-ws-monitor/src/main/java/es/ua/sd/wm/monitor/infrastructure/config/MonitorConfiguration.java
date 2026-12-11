package es.ua.sd.wm.monitor.infrastructure.config;

import es.ua.sd.wm.monitor.application.StationMonitor;
import es.ua.sd.wm.monitor.application.StationRegistration;
import es.ua.sd.wm.monitor.application.port.out.CredentialStore;
import es.ua.sd.wm.monitor.domain.StationIdentity;
import es.ua.sd.wm.monitor.infrastructure.central.SocketCentralConnection;
import es.ua.sd.wm.monitor.infrastructure.console.MonitorConsole;
import es.ua.sd.wm.monitor.infrastructure.credentials.FileCredentialStore;
import es.ua.sd.wm.monitor.infrastructure.engine.EngineSocketServer;
import es.ua.sd.wm.monitor.infrastructure.registry.HttpRegistryClient;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Construye el Monitor a partir de los argumentos y lo arranca. */
@Configuration
class MonitorConfiguration {

    // Cada cuánto se envía HEALTH a Central y PING al Engine.
    private static final Duration HEALTH_INTERVAL = Duration.ofSeconds(1);
    private static final Duration PING_INTERVAL = Duration.ofSeconds(1);
    // Espera antes de volver a conectar con Central.
    private static final Duration RETRY_DELAY = Duration.ofSeconds(3);

    @Bean
    StationIdentity stationIdentity(@Value("${station.id}") String stationId,
                                    @Value("${station.location}") String location) {
        return new StationIdentity(stationId, location);
    }

    @Bean
    CredentialStore credentialStore(@Value("${credentials.file}") String credentialsFile) {
        return new FileCredentialStore(Path.of(credentialsFile));
    }

    /** Escucha al Engine de la estación. Arranca en startMonitor, cuando ya existe el Monitor. */
    @Bean(destroyMethod = "stop")
    EngineSocketServer engineSocketServer(@Value("${engine.port}") int enginePort, StationIdentity station) {
        return new EngineSocketServer(enginePort, station, PING_INTERVAL);
    }

    /** stop() cierra la conexión con WM_Central al apagar la aplicación. */
    @Bean(destroyMethod = "stop")
    StationMonitor stationMonitor(StationIdentity station, CredentialStore credentials, EngineSocketServer engine,
                                  @Value("${central.host}") String centralHost,
                                  @Value("${central.port}") int centralPort,
                                  @Value("${station.ip}") String stationIp) {
        return new StationMonitor(station, new SocketCentralConnection(centralHost, centralPort, stationIp),
                credentials, engine, HEALTH_INTERVAL, RETRY_DELAY);
    }

    @Bean
    StationRegistration stationRegistration(StationIdentity station, CredentialStore credentials,
                                            StationMonitor monitor, @Value("${registry.url}") String registryUrl) {
        return new StationRegistration(station, new HttpRegistryClient(registryUrl), credentials, monitor);
    }

    /**
     * Arranca el servidor del Engine y el menú, que va en su propio hilo. El Monitor se ejecuta
     * en el hilo principal, que mantiene viva la aplicación.
     */
    @Bean
    ApplicationRunner startMonitor(EngineSocketServer engine, StationMonitor monitor,
                                   StationRegistration registration) {
        return arguments -> {
            engine.start(monitor);
            MonitorConsole console = new MonitorConsole(registration, monitor,
                    new BufferedReader(new InputStreamReader(System.in)), System.out);
            Thread.ofPlatform().daemon().name("monitor-console").start(console::run);
            monitor.run();
        };
    }
}
