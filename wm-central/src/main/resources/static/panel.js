// Muestra cada estación como una tarjeta de color y la mantiene al día con el flujo en directo del servidor.
// Debajo, los últimos eventos y errores de la auditoría.

const STATE_LABELS = {
    AVAILABLE: 'Disponible',
    IRRIGATING: 'Regando',
    LEAK: 'Fuga',
    OUT_OF_SERVICE: 'Fuera de Servicio',
    DISCONNECTED: 'Desconectada',
};

const stationsContainer = document.getElementById('stations');
const connectionText = document.getElementById('connection');
const secondsInput = document.getElementById('seconds');
const orderResult = document.getElementById('order-result');

// Prefijo en el id del HTML: el id de una estación nunca coincide con otro elemento de la página.
function cardId(stationId) {
    return 'station-' + stationId;
}

function showStation(station) {
    let card = document.getElementById(cardId(station.id));
    if (!card) {
        card = document.createElement('article');
        card.id = cardId(station.id);
        stationsContainer.appendChild(card);
    }

    card.dataset.state = station.state;
    card.className = 'station ' + station.state; // la clase CSS da el color
    // textContent (no innerHTML): los datos de una estación nunca pueden inyectar HTML.
    // replaceChildren borra también la línea de progreso; vuelve con la siguiente telemetría.
    card.replaceChildren(
        textElement('h2', station.id),
        textElement('p', station.location),
        textElement('p', stateLabel(station), 'state-label'));
    if (station.unreadableMessages) {
        // Central no puede descifrar sus mensajes: su clave no coincide con la de la estación.
        card.append(textElement('p', 'Imposible conectar con ' + station.id + '. Mensajes no comprensibles',
            'unreadable'));
    }
    card.append(orderButtons(station));
}

// El estado y, si está en naranja, el motivo.
function stateLabel(station) {
    let label = STATE_LABELS[station.state];
    if (station.state === 'OUT_OF_SERVICE' && station.keyRevoked) {
        label += ' (clave revocada)';
    } else if (station.state === 'OUT_OF_SERVICE' && station.outOfService) {
        label += ' (bloqueada)';
    } else if (station.state === 'OUT_OF_SERVICE' && station.weatherAlert) {
        label += ' (alerta meteorológica)';
    }
    return label;
}

// Botones de cada tarjeta. Solo se pueden pulsar los que tienen sentido en el estado actual.
function orderButtons(station) {
    const buttons = document.createElement('div');
    buttons.className = 'buttons';
    buttons.append(
        orderButton('Regar', 'irrigate', station.id, station.state !== 'AVAILABLE'),
        orderButton('Bloquear', 'block', station.id, station.outOfService),
        orderButton('Activar', 'activate', station.id, !station.outOfService),
        orderButton('Restaurar clave', 'revoke-key', station.id, false));
    return buttons;
}

function orderButton(text, order, stationId, disabled) {
    const button = textElement('button', text);
    button.type = 'button';
    button.disabled = disabled;
    button.addEventListener('click', () => sendOrder(order, stationId));
    return button;
}

// Envía una orden a Central (CU-10 y CU-11). Sin estación, la orden es para todas.
async function sendOrder(order, stationId) {
    const params = new URLSearchParams();
    if (stationId) {
        params.set('stationId', stationId);
    }
    if (order === 'irrigate') {
        const seconds = Number(secondsInput.value);
        if (!Number.isInteger(seconds) || seconds < 1) { // Central solo acepta segundos enteros
            orderResult.textContent = 'Indica los segundos de riego (1 o más)';
            return;
        }
        params.set('seconds', seconds); // el número ya convertido: "30.0" se envía como 30
    }
    try {
        const response = await fetch('/api/orders/' + order + '?' + params, { method: 'POST' });
        orderResult.textContent = await response.text();
    } catch (error) {
        orderResult.textContent = 'Imposible conectar con WM_Central';
    }
}

// Mientras una estación riega, su tarjeta muestra quién lo pidió, el caudal, el agua y el tiempo.
function showTelemetry(telemetry) {
    const card = document.getElementById(cardId(telemetry.stationId));
    if (!card || card.dataset.state !== 'IRRIGATING') {
        return;
    }
    const text = 'Operario ' + (telemetry.operatorId ?? '-') + ' · '
        + telemetry.flowLitresPerMinute.toFixed(1) + ' L/min · '
        + telemetry.accumulatedLitres.toFixed(1) + ' L · '
        + telemetry.elapsedSeconds + ' s';
    let progress = card.querySelector('.progress');
    if (!progress) {
        progress = textElement('p', '', 'progress');
        card.insertBefore(progress, card.querySelector('.buttons')); // encima de los botones
    }
    progress.textContent = text;
}

function textElement(tag, text, cssClass) {
    const element = document.createElement(tag);
    element.textContent = text;
    if (cssClass) {
        element.className = cssClass;
    }
    return element;
}

// Acciones de la auditoría que son errores o intentos rechazados: se ven en rojo.
const ERROR_ACTIONS = ['AUTH_FAILED', 'DECRYPT_FAILED', 'ACCESS_DENIED', 'IRRIGATION_DENIED', 'LEAK', 'ERROR'];
const EVENTS_TO_SHOW = 30;
const REFRESH_MILLIS = 2000;

// Los últimos eventos de la auditoría, como en el Front: errores en rojo y avisos de WM_W en naranja.
function showEvents(events) {
    const rows = [];
    for (const event of events) {
        let cssClass = '';
        if (ERROR_ACTIONS.includes(event.action)) {
            cssClass = 'error';
        } else if (event.actor === 'WM_W') {
            cssClass = 'alert';
        }
        const row = document.createElement('tr');
        row.className = cssClass;
        for (const value of [timeText(event.timestamp), event.actor, event.ip, event.action, event.detail]) {
            row.append(textElement('td', value ?? '-'));
        }
        rows.push(row);
    }
    if (rows.length === 0) {
        const cell = textElement('td', 'Todavía no hay eventos', 'empty');
        cell.colSpan = 5;
        const emptyRow = document.createElement('tr');
        emptyRow.append(cell);
        rows.push(emptyRow);
    }
    document.getElementById('events').replaceChildren(...rows);
}

// Java envía la hora en ISO-8601, a veces con más de 3 decimales: se recortan a milisegundos.
function timeText(isoTime) {
    const date = new Date(String(isoTime).replace(/(\.\d{3})\d+/, '$1'));
    return isNaN(date) ? isoTime : date.toLocaleTimeString('es-ES');
}

// Cada 2 s pide los últimos eventos; la siguiente petición sale cuando termina la anterior.
async function refreshEventsForever() {
    try {
        const response = await fetch('/api/events?limit=' + EVENTS_TO_SHOW);
        if (response.ok) {
            showEvents(await response.json());
        }
    } catch (error) {
        // Sin conexión con Central: ya lo avisa la línea de conexión de arriba.
    }
    setTimeout(refreshEventsForever, REFRESH_MILLIS);
}

document.getElementById('irrigate-all').addEventListener('click', () => sendOrder('irrigate'));
document.getElementById('block-all').addEventListener('click', () => sendOrder('block'));
document.getElementById('activate-all').addEventListener('click', () => sendOrder('activate'));

const stream = new EventSource('/api/stations/stream');

stream.addEventListener('station', event => showStation(JSON.parse(event.data)));
stream.addEventListener('telemetry', event => showTelemetry(JSON.parse(event.data)));
stream.onopen = () => { connectionText.textContent = 'Conectado a Central'; };
stream.onerror = () => { connectionText.textContent = 'Sin conexión con Central, reintentando…'; };

refreshEventsForever();
