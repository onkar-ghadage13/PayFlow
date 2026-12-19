FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /workspace
COPY payment-service/pom.xml payment-service/pom.xml
RUN mvn -f payment-service/pom.xml dependency:go-offline
COPY payment-service/src payment-service/src
RUN mvn -f payment-service/pom.xml -DskipTests package
FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /workspace/payment-service/target/payment-service-0.1.0.jar app.jar
EXPOSE 8086
ENTRYPOINT ["java","-jar","/app/app.jar"]
