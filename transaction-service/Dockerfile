FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /workspace
COPY transaction-service/pom.xml transaction-service/pom.xml
RUN mvn -f transaction-service/pom.xml dependency:go-offline
COPY transaction-service/src transaction-service/src
RUN mvn -f transaction-service/pom.xml -DskipTests package
FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /workspace/transaction-service/target/transaction-service-0.1.0.jar app.jar
EXPOSE 8085
ENTRYPOINT ["java","-jar","/app/app.jar"]
