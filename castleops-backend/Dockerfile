FROM maven:3.10.0-eclipse-temurin-21 AS build
WORKDIR /workspace

COPY pom.xml ./
RUN for attempt in 1 2 3; do \
      if mvn -B -ntp dependency:go-offline; then exit 0; fi; \
      if [ "$attempt" -lt 3 ]; then sleep "$((attempt * 10))"; fi; \
    done; \
    exit 1

COPY src/ src/
RUN mvn -B -ntp -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app

COPY --from=build /workspace/target/*.jar /app/app.jar

USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]