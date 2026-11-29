# Imagen de produccion de operations-service (ADR-008). Construir: docker build -t fumiga/operations-service .
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /src
COPY . .
RUN --mount=type=cache,target=/root/.m2 mvn -B -q package -DskipTests

FROM eclipse-temurin:17-jre
# Usuario sin privilegios; /data guarda los archivos subidos (fotos, planos) en un volumen
RUN useradd -r -u 10001 app && mkdir -p /data/files && chown -R app /data
COPY --from=build /src/operations-app/target/operations-app-0.1.0.jar /app.jar
USER app
ENV TZ=America/Bogota FUMIGA_STORAGE_DIR=/data/files
EXPOSE 8093
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-Duser.timezone=America/Bogota", "-jar", "/app.jar"]
