# Build stage
FROM maven:3.9.9-eclipse-temurin-21-alpine AS build

WORKDIR /build

COPY pom.xml .
COPY src ./src

RUN mvn -q -DskipTests package assembly:single

# Runtime stage
FROM eclipse-temurin:21-jdk-alpine

WORKDIR /app

COPY --from=build /build/target/algorithm-1.0-SNAPSHOT-jar-with-dependencies.jar app.jar

RUN apk add --no-cache libgudev

# OpenTelemetry Java agent for the worker (observability, opt-in). It is only attached when
# JAVA_TOOL_OPTIONS contains -javaagent:/otel/opentelemetry-javaagent.jar (docker-compose.yml does it
# for the "algorithm-worker" service with `npm run start:observability`). Same version as the back-end.
ARG OTEL_JAVAAGENT_VERSION=2.34.0
ADD https://repo1.maven.org/maven2/io/opentelemetry/javaagent/opentelemetry-javaagent/${OTEL_JAVAAGENT_VERSION}/opentelemetry-javaagent-${OTEL_JAVAAGENT_VERSION}.jar /otel/opentelemetry-javaagent.jar
RUN chmod 444 /otel/opentelemetry-javaagent.jar

# Health endpoints of the worker (/health/live, /health/ready); internal to the Compose network.
EXPOSE 8090

ENTRYPOINT ["java", "-Djava.security.egd=file:/dev/./urandom", "-jar", "/app/app.jar"]
