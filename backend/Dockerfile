FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
COPY src ./src
# The cache mount keeps downloaded libraries between builds, so an interrupted download resumes instead of restarting.
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp package -DskipTests \
    -Daether.connector.http.retryHandler.count=5 -Daether.connector.requestTimeout=30000

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 mediq
WORKDIR /app
COPY --from=build /src/target/mediq-backend-*.jar app.jar
USER mediq
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
