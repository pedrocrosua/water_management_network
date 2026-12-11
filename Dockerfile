# Una sola imagen parametrizada para todas las aplicaciones.
#   docker build --build-arg MODULE=wm-central --build-arg APP_NAME=WM_Central -t wm-central .

# ---------- compilación ----------
FROM maven:3.9.16-eclipse-temurin-21 AS build
WORKDIR /src
# Primero los POM: la capa de dependencias se guarda en caché y solo se rehace si cambia un POM
COPY pom.xml .
COPY wm-common/pom.xml         wm-common/
COPY wm-central/pom.xml        wm-central/
COPY wm-ws-engine/pom.xml      wm-ws-engine/
COPY wm-ws-monitor/pom.xml     wm-ws-monitor/
COPY wm-field-operator/pom.xml wm-field-operator/
COPY wm-registry/pom.xml       wm-registry/
COPY wm-api-central/pom.xml    wm-api-central/
COPY wm-weather/pom.xml        wm-weather/
COPY wm-front/pom.xml          wm-front/
ARG MODULE
RUN mvn -B -q -pl ${MODULE} -am dependency:go-offline -DexcludeGroupIds=es.ua.sd.wm
COPY . .
RUN mvn -B -pl ${MODULE} -am package -DskipTests

# ---------- ejecución ----------
FROM eclipse-temurin:21-jre
ARG MODULE
ARG APP_NAME
WORKDIR /app
COPY --from=build /src/${MODULE}/target/${APP_NAME}.jar /app/${APP_NAME}.jar
ENV APP_NAME=${APP_NAME}
# exec: java pasa a ser el PID 1 y recibe el SIGTERM de "docker stop"
ENTRYPOINT ["sh", "-c", "exec java -jar /app/${APP_NAME}.jar \"$@\"", "--"]
