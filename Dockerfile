# =====================================================================================
# Image du serveur CSME ERP (API). Construite par Railway ou tout hébergeur Docker.
#   docker build -t csme-server .
# =====================================================================================
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
COPY csme-shared/pom.xml csme-shared/pom.xml
COPY csme-server/pom.xml csme-server/pom.xml
COPY csme-desktop/pom.xml csme-desktop/pom.xml
RUN mvn -B -q -ntp -pl csme-server -am dependency:go-offline || true
COPY csme-shared csme-shared
COPY csme-server csme-server
RUN mvn -B -ntp -pl csme-server -am package -DskipTests

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 csme
WORKDIR /app
COPY --from=build /src/csme-server/target/csme-server-exec.jar /app/csme-server.jar
USER csme
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/csme-server.jar"]
