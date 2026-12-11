CREATE TABLE IF NOT EXISTS operators (
    id     TEXT PRIMARY KEY,
    name   TEXT    NOT NULL,
    active INTEGER NOT NULL DEFAULT 1
);

-- last_seen_at aún no se usa.
CREATE TABLE IF NOT EXISTS stations (
    id             TEXT PRIMARY KEY,
    location       TEXT    NOT NULL,
    state          TEXT    NOT NULL,
    out_of_service INTEGER NOT NULL DEFAULT 0,
    last_seen_at   TEXT
);

CREATE TABLE IF NOT EXISTS irrigations (
    id            INTEGER PRIMARY KEY AUTOINCREMENT,
    station_id    TEXT NOT NULL REFERENCES stations (id),
    operator_id   TEXT REFERENCES operators (id),
    source        TEXT NOT NULL,
    started_at    TEXT NOT NULL,
    ended_at      TEXT,
    limit_seconds INTEGER,
    total_litres  REAL,
    end_reason    TEXT
);

-- Riegos en marcha: si WM_Central se cae, al volver sabe cuáles seguían regando.
-- La fila se borra cuando el riego termina y pasa a irrigations.
CREATE TABLE IF NOT EXISTS ongoing_irrigations (
    request_id    TEXT PRIMARY KEY,
    station_id    TEXT    NOT NULL REFERENCES stations (id),
    operator_id   TEXT REFERENCES operators (id),
    source        TEXT    NOT NULL,
    limit_seconds INTEGER NOT NULL,
    started_at    TEXT    NOT NULL
);

-- Credenciales de las estaciones dadas de alta en WM_Registry (Release 2). Sin fila = no registrada.
CREATE TABLE IF NOT EXISTS station_credentials (
    station_id    TEXT PRIMARY KEY,
    auth_key      TEXT NOT NULL, -- AES-256 en Base64: con ella la WS demuestra quién es
    registered_at TEXT NOT NULL
);

-- Clave de cifrado de cada estación (Release 2): se crea al autenticarse y se reutiliza hasta que
-- se revoca con «Restaurar clave» o la estación se da de baja.
CREATE TABLE IF NOT EXISTS station_keys (
    station_id     TEXT PRIMARY KEY,
    encryption_key TEXT NOT NULL, -- AES-256 en Base64
    created_at     TEXT NOT NULL
);

-- Auditoría (Release 2): un evento de seguridad o de operación por fila.
CREATE TABLE IF NOT EXISTS audit_log (
    id     INTEGER PRIMARY KEY AUTOINCREMENT,
    ts     TEXT NOT NULL, -- cuándo: fecha y hora ISO-8601 en UTC
    actor  TEXT NOT NULL, -- quién: WS-01, FO-001, WM_W, panel de WM_Central...
    ip     TEXT,          -- desde dónde, si se conoce
    action TEXT NOT NULL, -- qué: AUTH_OK, LEAK, KEY_REVOKED...
    detail TEXT           -- parámetros o descripción
);
