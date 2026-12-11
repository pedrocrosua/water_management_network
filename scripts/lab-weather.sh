#!/usr/bin/env bash
set -euo pipefail

usage="Usage: $0"

if [[ $# == 1 && ( "$1" == --help || "$1" == -h ) ]]; then
    printf '%s\n' "$usage"
    printf 'Run the Weather Control Office (WM_W) in this terminal.\n'
    printf 'It reads weather-office/weather.txt every 4 s: the OpenWeather API key, the API_Central\n'
    printf 'token and the city of each station. API_Central address is read from lab.env.\n'
    exit 0
fi
if [[ $# != 0 ]]; then
    printf '%s\n' "$usage" >&2
    exit 1
fi

project_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$project_dir"

# El fichero con la API key y el token se queda en este PC y no se sube: la primera vez se
# crea a partir del ejemplo, solo legible por este usuario, y hay que rellenarlo.
weather_file="$project_dir/weather-office/weather.txt"
if [[ ! -f "$weather_file" ]]; then
    mkdir -p "$project_dir/weather-office"
    cp "$project_dir/wm-weather/weather.example.txt" "$weather_file"
    chmod 600 "$weather_file"
    printf 'Created %s from the example.\n' "$weather_file"
    printf 'Write in it your OpenWeather API key and the API_Central token, then run this script again.\n'
    exit 1
fi

compose=(docker compose -p wm-weather -f "$project_dir/docker-compose.lab-weather.yml")
if [[ -f "$project_dir/lab.env" ]]; then
    compose+=(--env-file "$project_dir/lab.env")
fi

container="WM_W"
if docker container inspect "$container" >/dev/null 2>&1; then
    printf '%s already exists. If it is not running in another terminal, remove it with:\n' "$container" >&2
    printf '  docker rm -f %s\n' "$container" >&2
    exit 1
fi

# Cerrar la terminal tiene que parar la aplicación igual que Ctrl+C:
# sin esto, su contenedor seguiría ejecutándose en segundo plano.
stop_container() {
    docker rm -f "$container" >/dev/null 2>&1 || true
}
trap stop_container EXIT
trap 'exit 129' HUP

"${compose[@]}" build weather
"${compose[@]}" run --rm --no-deps --name "$container" weather
