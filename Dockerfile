FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml .
COPY src ./src
RUN mvn --batch-mode --no-transfer-progress verify

FROM tomcat:10.1-jre17-temurin-noble
RUN groupadd --gid 10001 fpoly \
    && useradd --uid 10001 --gid 10001 --no-create-home fpoly \
    && chown -R 10001:10001 "$CATALINA_HOME/logs" "$CATALINA_HOME/temp" \
        "$CATALINA_HOME/webapps" "$CATALINA_HOME/work"
COPY --from=build --chown=10001:10001 /build/target/CaPheFPOLY.war /usr/local/tomcat/webapps/ROOT.war
USER 10001:10001
ENV JAVA_OPTS="-XX:MaxRAMPercentage=50 -Dfile.encoding=UTF-8"
EXPOSE 8080
