FROM maven:3.9.9-amazoncorretto-23-debian
ENV VOCABULARY_HOME=/usr/app/voc
ARG GIT_REPO
ARG GIT_BRANCH
RUN apt update && apt -q install -y git
RUN git clone --depth 1 -b ${GIT_BRANCH} ${GIT_REPO} ${VOCABULARY_HOME}
ENV LANG=C.UTF-8
ENV LC_ALL=C.UTF-8
COPY voc ${VOCABULARY_HOME}
COPY src /usr/src/app/src
COPY pom.xml /usr/src/app
RUN mvn -q -f /usr/src/app/pom.xml clean package
RUN cp /usr/src/app/target/ofn-cache-server-1.0-SNAPSHOT.jar /usr/app/app.jar
EXPOSE 3330
CMD ["java","-jar","/usr/app/app.jar"]
#CMD ["tail", "-f", "/dev/null"]