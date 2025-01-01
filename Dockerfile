FROM maven:3.9.9-amazoncorretto-21-debian AS build
COPY src /usr/src/app/src
COPY pom.xml /usr/src/app
RUN mvn -f /usr/src/app/pom.xml clean package

FROM amazoncorretto:21
COPY --from=build /usr/src/app/target/ofn-cache-server-1.0-SNAPSHOT.jar /usr/app/app.jar
EXPOSE 3330
CMD ["java","-jar","/usr/app/app.jar"]