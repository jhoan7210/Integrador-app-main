# ── Etapa 1: build ───────────────────────────────────────────
FROM eclipse-temurin:17-jdk AS build
WORKDIR /app
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B dependency:go-offline
COPY src ./src
RUN ./mvnw -B clean package -DskipTests

# ── Etapa 2: runtime (imagen liviana) ────────────────────────
FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/target/espera-digital-0.0.1-SNAPSHOT.jar app.jar

# Render/Railway inyectan PORT; Spring Boot lo toma con server.port=${PORT:8080}
ENV PORT=8080
EXPOSE 8080

ENTRYPOINT ["java", "-jar", "app.jar"]
