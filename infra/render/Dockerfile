# syntax=docker/dockerfile:1
# The free Render setup: one service that is both the API and the web app, so there is one
# address, one wake-up after the service sleeps, and no cross-site cookies.
# Built from the repository root:  docker build -f infra/render/Dockerfile .

FROM node:22-alpine AS web
WORKDIR /src
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/ ./
RUN npm run build

FROM maven:3.9-eclipse-temurin-21 AS api
WORKDIR /src
COPY backend/ ./
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q -pl api -am package -DskipTests \
 && cp api/target/api-*.jar /app.jar

FROM eclipse-temurin:21-jre-alpine
# Pull in security fixes released after the base image was built.
RUN apk upgrade --no-cache \
 && addgroup -S app && adduser -S app -G app
USER app
COPY --from=api /app.jar /app/app.jar
COPY --from=web /src/dist /app/web
# Render's free plan: 512 MB of memory and a tenth of a CPU. A smaller heap leaves room for
# the JVM's own memory; the serial collector and the quick compiler suit one slow CPU.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=55 -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -Xss512k -XX:ReservedCodeCacheSize=48m -XX:ActiveProcessorCount=1" \
    WEB_STATIC_DIR=/app/web \
    SERVER_TOMCAT_THREADS_MAX=20 \
    SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE=3
# Neon's free database sleeps after 5 idle minutes and has 100 compute-hours a month, less
# than a month of running non-stop. So let it sleep when nobody is using the app: close idle
# connections after a minute, and clear expired sessions once a day instead of every minute.
# (Health checks must use /actuator/health/liveness, which doesn't touch the database.)
ENV SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE=0 \
    SPRING_DATASOURCE_HIKARI_IDLE_TIMEOUT=60000 \
    SPRING_SESSION_JDBC_CLEANUP_CRON="0 0 3 * * *"
EXPOSE 10000
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
