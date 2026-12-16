# Packages a jar built beforehand with Maven, so the image needs no build tools.
FROM eclipse-temurin:21-jre-alpine

RUN addgroup -S app && adduser -S -G app app
USER app
WORKDIR /app

COPY target/transactionhub-engine.jar app.jar

EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=60", "-jar", "app.jar"]
