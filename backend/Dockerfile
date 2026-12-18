# syntax=docker/dockerfile:1
# Builds one backend service. Usage:
#   docker build -f backend/Dockerfile --build-arg MODULE=api backend
#   docker build -f backend/Dockerfile --build-arg MODULE=worker backend
FROM maven:3.10.0-eclipse-temurin-27 AS build
ARG MODULE
WORKDIR /src
COPY . .
# The cache mount keeps ~/.m2 between builds, so code changes don't re-download dependencies.
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q -pl ${MODULE} -am package -DskipTests \
 && cp ${MODULE}/target/${MODULE}-*.jar /app.jar

FROM eclipse-temurin:21-jre-alpine
# Pull in security fixes released after the base image was built.
RUN apk upgrade --no-cache \
 && addgroup -S app && adduser -S app -G app
USER app
COPY --from=build /app.jar /app/app.jar
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
