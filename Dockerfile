# ==============================================================================
# Taleb Saidi LMS — Hardened Multi-Stage Non-Root Backend Dockerfile (OPS-001)
# Reference: final.pdf pp. 106-107 (Pinned base images, JRE runtime, UID 10001,
# container-aware JVM memory bounds, liveness healthcheck, zero embedded secrets)
# ==============================================================================

# ---------- Stage 1: Build Stage (Pinned Temurin JDK 21) ----------
FROM eclipse-temurin:21.0.5_11-jdk-jammy AS build
WORKDIR /src

COPY pom.xml .
COPY .mvn .mvn
COPY mvnw .
RUN chmod +x mvnw && ./mvnw -q -B dependency:go-offline

COPY src src
RUN ./mvnw -q -B -DskipTests package && cp target/*.jar /app.jar

# ---------- Stage 2: Minimal Non-Root Runtime Stage (Pinned Temurin JRE 21) ----------
FROM eclipse-temurin:21.0.5_11-jre-jammy AS runtime

LABEL org.opencontainers.image.title="Taleb Saidi LMS Backend" \
      org.opencontainers.image.description="Modular Monolith LMS API for Upper Egypt Secondary Education" \
      org.opencontainers.image.vendor="Taleb Saidi"

RUN groupadd --system --gid 10001 appgroup \
    && useradd --system --uid 10001 --gid 10001 --no-create-home --shell /usr/sbin/nologin appuser \
    && mkdir -p /app/data/attachments /app/data/media /app/data/temp-code-exports /app/logs \
    && chown -R 10001:10001 /app \
    && chmod 0750 /app /app/data /app/data/attachments /app/data/media /app/data/temp-code-exports /app/logs

WORKDIR /app
COPY --from=build --chown=10001:10001 /app.jar /app/app.jar

USER 10001:10001
EXPOSE 8080

ENV JAVA_OPTS="-XX:MaxRAMPercentage=70.0 -XX:+ExitOnOutOfMemoryError -Dfile.encoding=UTF-8 -Duser.timezone=UTC"

HEALTHCHECK --interval=15s --timeout=3s --start-period=40s --retries=3 \
    CMD ["sh", "-c", "curl -fsS http://localhost:8080/actuator/health/liveness || exit 1"]

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
