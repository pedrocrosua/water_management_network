package es.ua.sd.wm.weather.infrastructure.console;

import es.ua.sd.wm.weather.application.WeatherFile;
import es.ua.sd.wm.weather.application.WeatherOffice;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintStream;

/** Menú de texto de la oficina del clima: ver el tiempo y cambiar ciudades o la API key sin reiniciar. */
public class WeatherConsole {

    private final WeatherOffice office;
    private final WeatherFile file;
    private final BufferedReader input;
    private final PrintStream output;

    public WeatherConsole(WeatherOffice office, WeatherFile file, BufferedReader input, PrintStream output) {
        this.office = office;
        this.file = file;
        this.input = input;
        this.output = output;
    }

    /** Lee opciones hasta que se acaba la entrada. */
    public void run() {
        printMenu();
        String option;
        while ((option = readLine()) != null) {
            switch (option.trim()) {
                case "1" -> showWeather();
                case "2" -> changeCity();
                case "3" -> changeApiKey();
                case "" -> printMenu();
                default -> print("Unknown option: " + option);
            }
        }
    }

    private void printMenu() {
        print("WM_W - Weather Control Office (checks OpenWeather every 4 s, file " + file + ")");
        print("  1. Show the weather of every station");
        print("  2. Change the city of a station");
        print("  3. Change the OpenWeather API key");
    }

    private void showWeather() {
        for (String line : office.status()) {
            print("  " + line);
        }
    }

    private void changeCity() {
        print("Station id (for example WS-01):");
        String stationId = readLine();
        print("City and country code (for example Teruel,ES):");
        String city = readLine();
        if (stationId == null || city == null) {
            return;
        }
        try {
            file.changeCity(stationId.trim(), city.trim());
            print("Saved " + stationId.trim() + "=" + city.trim() + ": it applies in the next check (4 s at most)");
        } catch (IllegalArgumentException invalid) {
            print(invalid.getMessage());
        } catch (IOException cannotWrite) {
            print("Cannot write " + file + ": " + cannotWrite.getMessage());
        }
    }

    private void changeApiKey() {
        print("New OpenWeather API key:");
        String apiKey = readLine();
        if (apiKey == null) {
            return;
        }
        try {
            file.changeApiKey(apiKey.trim());
            print("Saved: the new key is used in the next check (4 s at most)");
        } catch (IllegalArgumentException invalid) {
            print(invalid.getMessage());
        } catch (IOException cannotWrite) {
            print("Cannot write " + file + ": " + cannotWrite.getMessage());
        }
    }

    private String readLine() {
        try {
            return input.readLine();
        } catch (IOException closed) {
            return null;
        }
    }

    private void print(String text) {
        output.println(text);
    }
}
