FROM amazoncorretto:21 AS base

FROM base AS build
WORKDIR /opt
RUN curl --fail --silent --show-error --location --retry 3 --output maven.zip \
    https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/3.9.15/apache-maven-3.9.15-bin.zip \
    && echo "251c676eb88684d6dd86c666817979d256a335c31ad34ab0e1df17eeca1cd504a6c890e906a46d04e51cc7a4fb02f33a75971ef750558034e0a81c257be02267  maven.zip" | sha512sum -c - \
    && jar xf maven.zip \
    && chmod +x apache-maven-3.9.15/bin/mvn

COPY src /usr/src/app/src
COPY pom.xml /usr/src/app
RUN /opt/apache-maven-3.9.15/bin/mvn -B -f /usr/src/app/pom.xml clean package

FROM base
WORKDIR /usr/app
COPY --from=build /usr/src/app/target/ofn-cache-server-1.0-SNAPSHOT.jar /usr/app/app.jar
ENV OFN_LISTEN_ALL_INTERFACES=true
USER 10001:10001
EXPOSE 3330
CMD ["java","-jar","/usr/app/app.jar"]
