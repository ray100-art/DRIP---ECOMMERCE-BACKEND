# Build stage
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q -DskipTests package

# Run stage
FROM eclipse-temurin:17-jre
WORKDIR /app
RUN useradd --system --uid 1001 drip
COPY --from=build /app/target/*.jar app.jar
USER drip
EXPOSE 8080
# Small heap so the API fits in a 512 MB free-tier instance.
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+UseSerialGC"
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
