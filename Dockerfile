# --- Stage 1: build the jar -------------------------------------------------
FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /app

# Copy only what's needed to resolve dependencies first.
# This layer only re-runs when pom.xml changes, not on every code edit.
COPY pom.xml .
COPY .mvn .mvn
COPY mvnw .
RUN ./mvnw dependency:go-offline -B

COPY src ./src
RUN ./mvnw clean package -DskipTests

# --- Stage 2: run it in a minimal JRE image ---------------------------------
FROM eclipse-temurin:21-jre-jammy
RUN apt-get update && apt-get install -y --no-install-recommends ffmpeg curl \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /app

# Don't run as root inside the container
RUN addgroup --system spring && adduser --system --ingroup spring spring

# Create the logs directory owned by the spring user before switching to it
RUN mkdir -p /app/logs /app/uploads && chown spring:spring /app/logs /app/uploads

USER spring:spring

COPY --from=build /app/target/*.jar app.jar

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=8s --start-period=60s --retries=3 \
  CMD curl -sS --max-time 6 -o /dev/null -w '%{http_code}' http://127.0.0.1:8080/ | grep -qx 200

# JAVA_OPTS lets you tune heap size etc. at runtime without rebuilding,
# e.g. JAVA_OPTS="-Xmx512m -Xms256m"
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
