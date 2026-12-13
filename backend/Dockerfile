# Build stage
FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /app

COPY pom.xml .
COPY libs ./libs
COPY src ./src

RUN mvn -B clean package -DskipTests

# Runtime stage (glibc-based JRE 17 for full ImageIO JPEG/PNG support)
FROM eclipse-temurin:17-jre
WORKDIR /app

COPY --from=build /app/target/xanh-sm-backend-0.1.0-SNAPSHOT.jar /app/app.jar

EXPOSE 8090

ENTRYPOINT ["java", "-Xmx384m", "-Djava.awt.headless=true", "-jar", "/app/app.jar"]
