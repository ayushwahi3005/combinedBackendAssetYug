FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B clean package -Dmaven.test.skip=true

FROM eclipse-temurin:17-jre-alpine
COPY --from=build /src/target/assetyug.jar /assetyug.jar
EXPOSE 8080
ENTRYPOINT ["java","-jar","/assetyug.jar"]
