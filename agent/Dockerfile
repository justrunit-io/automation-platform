# Build context: repository root (see docker-compose.yml)
FROM maven:3.9.9-eclipse-temurin-21-alpine AS build
WORKDIR /build
COPY pom.xml .
COPY server/pom.xml server/pom.xml
COPY agent/pom.xml agent/pom.xml
RUN mvn -pl agent -am dependency:go-offline -B || true
COPY server ./server
COPY agent ./agent
RUN mvn -pl agent -am -DskipTests package -B \
 && cp agent/target/automation-agent-*.jar /build/app.jar

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S app && adduser -S -G app app
COPY --from=build /build/app.jar /app/app.jar
# Job shells inherit this user. Do not run the image as root.
USER app
ENV HOME=/tmp
ENV JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0"
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar /app/app.jar"]
