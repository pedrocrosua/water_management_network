package es.ua.sd.wm.monitor.infrastructure.console;

import es.ua.sd.wm.monitor.application.StationMonitor;
import es.ua.sd.wm.monitor.application.StationRegistration;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintStream;

/** Menú del Monitor en la terminal: alta, baja, autenticación y estado de la estación. */
public class MonitorConsole {

    private final StationRegistration registration;
    private final StationMonitor monitor;
    private final BufferedReader input;
    private final PrintStream output;

    public MonitorConsole(StationRegistration registration, StationMonitor monitor, BufferedReader input,
                          PrintStream output) {
        this.registration = registration;
        this.monitor = monitor;
        this.input = input;
        this.output = output;
    }

    /** Lee opciones hasta que se acaba la entrada (por ejemplo, si se arranca sin terminal). */
    public void run() {
        printMenu();
        String option;
        while ((option = readLine()) != null) {
            try {
                switch (option.trim()) {
                    case "1" -> output.println(">>> " + registration.signUp());
                    case "2" -> output.println(">>> " + registration.signOff());
                    case "3" -> output.println(">>> " + monitor.authenticate());
                    case "4" -> output.println(monitor.status());
                    case "" -> printMenu();
                    default -> output.println("Unknown option: " + option);
                }
            } catch (RuntimeException failed) {
                // Por ejemplo, un fichero de credenciales que no se puede escribir: el menú sigue.
                output.println(">>> Error: " + failed.getMessage());
            }
        }
    }

    private void printMenu() {
        output.println("=== WM_WS_M ===");
        output.println("1 + Enter: sign up in WM_Registry");
        output.println("2 + Enter: sign off from WM_Registry");
        output.println("3 + Enter: authenticate in WM_Central");
        output.println("4 + Enter: show the status");
    }

    private String readLine() {
        try {
            return input.readLine();
        } catch (IOException closed) {
            return null;
        }
    }
}
