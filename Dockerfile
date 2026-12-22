# Build stage: compile the Spring Boot app with the Maven wrapper.
FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY .mvn .mvn
COPY mvnw pom.xml ./
COPY src src
RUN chmod +x mvnw
RUN ./mvnw -B -DskipTests package

# Runtime stage: run the packaged JAR as a non-root user.
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN groupadd --gid 10001 appuser \
	&& useradd --uid 10001 --gid appuser --create-home appuser \
	&& mkdir -p /app/data \
	&& chown -R appuser:appuser /app
COPY --from=build --chown=appuser:appuser /app/target/ai-0.0.1-SNAPSHOT.jar app.jar
USER appuser
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
