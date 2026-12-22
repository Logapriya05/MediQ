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
COPY --from=build /src/target/mediq-backend-*.jar /tmp/app.jar
# Unpack the jar, then start the app once (no database needed) to record its classes in a CDS archive.
# Later starts load that archive instead of parsing every class, which matters on a 0.1 CPU free host.
RUN java -Djarmode=tools -jar /tmp/app.jar extract --destination /app \
    && java -XX:ArchiveClassesAtExit=/app/app.jsa -XX:+UseSerialGC -Xlog:cds=off -Xlog:cds+dynamic=off \
        -Dspring.context.exit=onRefresh \
        -Dspring.flyway.enabled=false \
        -Dspring.jpa.hibernate.ddl-auto=none \
        -Dspring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect \
        -Dspring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false \
        -jar /app/app.jar \
    && rm /tmp/app.jar
# One JSON object per log line (Elastic Common Schema), so a log tool can filter by field.
ENV LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs
USER mediq
EXPOSE 8080
ENTRYPOINT ["java", "-XX:SharedArchiveFile=/app/app.jsa", "-jar", "/app/app.jar"]
