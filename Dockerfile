# Build stage: compile the Spring Boot app with Maven on Java 21.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml ./
COPY src src
RUN mvn -B -DskipTests package

# Runtime stage: run the packaged JAR as a non-root user.
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN groupadd --gid 10001 appuser \
	&& useradd --uid 10001 --gid appuser --create-home appuser \
	&& mkdir -p /app/data \
	&& chown -R appuser:appuser /app
COPY --from=build --chown=appuser:appuser /app/target/ai-0.0.1-SNAPSHOT.jar app.jar
COPY --chown=appuser:appuser docker-entrypoint.sh /usr/local/bin/docker-entrypoint.sh
RUN chmod +x /usr/local/bin/docker-entrypoint.sh
USER root
EXPOSE 8080
ENTRYPOINT ["/usr/local/bin/docker-entrypoint.sh"]
