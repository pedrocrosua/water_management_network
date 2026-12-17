// Página pública del estado de la red: pide los datos a API_Central cada 2 segundos.
// Todo se escribe con textContent (nunca innerHTML): ningún dato puede inyectar HTML en la página.

const API_CENTRAL_URL = window.API_CENTRAL_URL; // lo define /config.js
const REFRESH_MILLISECONDS = 2000;

const STATE_LABELS = {
    AVAILABLE: 'Disponible',
    IRRIGATING: 'Regando',
    LEAK: 'Fuga',
    OUT_OF_SERVICE: 'Fuera de Servicio',
    DISCONNECTED: 'Desconectada',
};

const REASON_LABELS = {
    KEY_REVOKED: 'clave revocada',
    BLOCKED: 'bloqueada',
    WEATHER: 'alerta meteorológica',
};

// Acciones de la auditoría que son errores o intentos rechazados: se ven en rojo.
const ERROR_ACTIONS = ['AUTH_FAILED', 'DECRYPT_FAILED', 'ACCESS_DENIED', 'IRRIGATION_DENIED', 'LEAK', 'ERROR'];

const connectionText = document.getElementById('connection');
const content = document.getElementById('content');

// API_Central ha contestado con un error (por ejemplo 503: WM_Central no está disponible).
class ApiCentralError extends Error {
}

async function getJson(path) {
    const response = await fetch(API_CENTRAL_URL + path);
    if (!response.ok) {
        let message = 'API_Central ha respondido ' + response.status;
        try {
            const body = await response.json();
            if (body.error) {
                message = body.error;
            }
        } catch (notJson) {
            // se queda el mensaje con el código
        }
        throw new ApiCentralError(message);
    }
    return response.json();
}

async function refresh() {
    try {
        const [stations, irrigations, weather, operators, events] = await Promise.all([
            getJson('/api/stations'),
            getJson('/api/irrigations'),
            getJson('/api/weather'),
            getJson('/api/operators'),
            getJson('/api/events?limit=30'),
        ]);
        showStations(stations);
        showIrrigations(irrigations);
        showWeather(weather, stations);
        showOperators(operators);
        showEvents(events);
        connectionText.textContent = 'Conectado a API_Central · actualizado a las '
            + new Date().toLocaleTimeString('es-ES');
        connectionText.className = 'connection';
        content.classList.remove('stale');
    } catch (error) {
        // fetch lanza TypeError si API_Central no contesta; ApiCentralError si contesta con un error.
        connectionText.textContent = error instanceof ApiCentralError
            ? error.message + ' (se muestran los últimos datos recibidos)'
            : 'API_Central no disponible: se reintenta cada 2 s (se muestran los últimos datos recibidos)';
        connectionText.className = 'connection error';
        content.classList.add('stale');
    }
}

// Una tarjeta por estación, del color de su estado, con su registro, su autenticación y su clave.
function showStations(stations) {
    const cards = [];
    for (const station of stations) {
        const card = document.createElement('article');
        card.className = 'station ' + station.state; // la clase CSS da el color
        card.append(
            textElement('h3', station.id),
            textElement('p', station.location),
            textElement('p', stateLabel(station), 'state-label'),
            textElement('p', 'Registro: ' + (station.registered ? 'registrada en WM_Registry' : 'sin registrar')),
            textElement('p', 'Credenciales: ' + credentialsText(station)),
            textElement('p', 'Autenticación: ' + (station.state === 'DISCONNECTED' ? 'desconectada' : 'autenticada')),
            textElement('p', 'Clave: ' + keyText(station)));
        if (station.weatherAlert) {
            card.append(textElement('p', 'Alerta del clima: no se riega'));
        }
        cards.push(card);
    }
    replaceContent(document.getElementById('stations'), cards, 'Todavía no hay estaciones registradas');
}

function stateLabel(station) {
    const label = STATE_LABELS[station.state] ?? station.state;
    const reason = REASON_LABELS[station.outOfServiceReason];
    return reason ? label + ' (' + reason + ')' : label;
}

// Solo la huella de la clave: la clave nunca sale de WM_Central.
function keyText(station) {
    if (station.keyRevoked) {
        return 'revocada';
    }
    return station.keyFingerprint ? 'huella ' + station.keyFingerprint : 'sin clave';
}

function showIrrigations(irrigations) {
    const rows = [];
    for (const irrigation of irrigations) {
        rows.push(row([
            irrigation.stationId,
            requestedBy(irrigation),
            irrigation.source,
            irrigation.litres.toFixed(1) + ' L',
            irrigation.seconds + ' de ' + irrigation.limitSeconds + ' s',
        ]));
    }
    replaceContent(document.getElementById('irrigations'), rows, 'No hay riegos en curso', 5);
}

// Quién pidió el riego: un operario, WM_Central o la propia estación (riego manual).
function requestedBy(irrigation) {
    if (irrigation.operatorId) {
        return irrigation.operatorId;
    }
    return irrigation.source === 'STATION' ? 'la propia estación' : 'WM_Central';
}

// La última lectura de WM_W de cada estación; la alerta es la que tiene WM_Central.
function showWeather(readings, stations) {
    const alertById = {};
    for (const station of stations) {
        alertById[station.id] = station.weatherAlert;
    }
    const rows = [];
    for (const reading of readings) {
        const inAlert = alertById[reading.stationId] === true;
        rows.push(row([
            reading.stationId,
            reading.city,
            reading.message,
            inAlert ? 'SÍ: no se riega' : 'no',
            secondsSince(reading.readAt),
        ], inAlert ? 'alert' : (reading.temperature === null ? 'error' : '')));
    }
    replaceContent(document.getElementById('weather'), rows, 'WM_W todavía no ha enviado ninguna lectura', 5);
}

function showOperators(operators) {
    const rows = [];
    for (const operator of operators) {
        rows.push(row([operator.id, operator.name, operator.active ? 'Activo' : 'Inactivo']));
    }
    replaceContent(document.getElementById('operators'), rows, 'No hay operarios', 3);
}

// Los últimos eventos de la auditoría de WM_Central: errores en rojo y avisos de WM_W en naranja.
function showEvents(events) {
    const rows = [];
    for (const event of events) {
        let cssClass = '';
        if (ERROR_ACTIONS.includes(event.action)) {
            cssClass = 'error';
        } else if (event.actor === 'WM_W') {
            cssClass = 'alert';
        }
        rows.push(row([
            timeText(event.timestamp),
            event.actor,
            event.ip,
            event.action,
            event.detail,
        ], cssClass));
    }
    replaceContent(document.getElementById('events'), rows, 'Todavía no hay eventos', 5);
}

// Las horas llegan en ISO-8601 desde Java, a veces con más de 3 decimales: se recortan a milisegundos.
function parseTime(isoTime) {
    return new Date(String(isoTime).replace(/(\.\d{3})\d+/, '$1'));
}

/** Hasta cuándo valen las credenciales de WM_Registry (WM_Central las hace caducar). */
function credentialsText(station) {
    if (!station.credentialsExpireAt) {
        return 'sin credenciales';
    }
    const expiresAt = parseTime(station.credentialsExpireAt);
    if (expiresAt <= new Date()) {
        return 'caducadas: hay que darse de baja y de alta otra vez';
    }
    return 'válidas hasta el ' + expiresAt.toLocaleString('es-ES');
}

function timeText(isoTime) {
    const date = parseTime(isoTime);
    return isNaN(date) ? isoTime : date.toLocaleTimeString('es-ES');
}

function secondsSince(isoTime) {
    const date = parseTime(isoTime);
    if (isNaN(date)) {
        return '-';
    }
    // Los relojes del navegador y del servidor pueden no coincidir del todo: nunca "hace -1 s".
    const seconds = Math.max(Math.round((Date.now() - date) / 1000), 0);
    return 'hace ' + seconds + ' s';
}

function row(values, cssClass) {
    const tableRow = document.createElement('tr');
    if (cssClass) {
        tableRow.className = cssClass;
    }
    for (const value of values) {
        tableRow.append(textElement('td', value ?? '-'));
    }
    return tableRow;
}

// Cambia el contenido de una vez; si no hay nada, deja un aviso (en una tabla, en una fila).
function replaceContent(container, elements, emptyText, columns) {
    if (elements.length > 0) {
        container.replaceChildren(...elements);
        return;
    }
    if (columns) {
        const cell = textElement('td', emptyText, 'empty');
        cell.colSpan = columns;
        const emptyRow = document.createElement('tr');
        emptyRow.append(cell);
        container.replaceChildren(emptyRow);
    } else {
        container.replaceChildren(textElement('p', emptyText, 'empty'));
    }
}

function textElement(tag, text, cssClass) {
    const element = document.createElement(tag);
    element.textContent = text;
    if (cssClass) {
        element.className = cssClass;
    }
    return element;
}

// Una petición cada 2 s, sin solaparse: la siguiente se programa cuando termina la anterior.
async function refreshForever() {
    await refresh();
    setTimeout(refreshForever, REFRESH_MILLISECONDS);
}

refreshForever();
