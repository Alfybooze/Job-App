# --- Build stage: compile the Spring Boot jar with the Maven wrapper ---
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src

# Download dependencies first so they are cached between builds when only code changes.
COPY app/mvnw app/pom.xml ./
COPY app/.mvn .mvn
RUN chmod +x mvnw && ./mvnw -B -q dependency:go-offline

COPY app/src src
RUN ./mvnw -B -q package -DskipTests && cp target/*.jar app.jar

# --- Run stage: just the JRE and the jar ---
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --uid 1001 spring
COPY --from=build /src/app.jar app.jar
USER spring

# Render sets PORT; the app reads it via server.port in application.yaml.
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75"
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
