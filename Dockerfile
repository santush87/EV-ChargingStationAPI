FROM eclipse-temurin:25-jdk-noble AS build
WORKDIR /app
COPY gradlew build.gradle settings.gradle ./
COPY gradle/wrapper/ gradle/wrapper/
COPY src/main/ src/main/
RUN ./gradlew --no-daemon --max-workers=2 bootJar

FROM eclipse-temurin:25-jre-noble
WORKDIR /app
COPY --from=build /app/build/libs/EV-ChargingStationAPI.jar app.jar
USER 10001
ENTRYPOINT ["java", "-jar", "app.jar"]
