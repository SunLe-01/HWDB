FROM eclipse-temurin:21-jdk-noble AS build

WORKDIR /workspace
COPY .mvn .mvn
COPY mvnw pom.xml ./
COPY libs/config-security/pom.xml libs/config-security/pom.xml
COPY contracts/java/pom.xml contracts/java/pom.xml
COPY apps/server/pom.xml apps/server/pom.xml
COPY apps/query-proxy/pom.xml apps/query-proxy/pom.xml
RUN chmod +x mvnw && ./mvnw -q -pl apps/server -am dependency:go-offline

COPY libs/config-security/src libs/config-security/src
COPY contracts/jsonschema contracts/jsonschema
COPY contracts/java/src contracts/java/src
COPY apps/server/src apps/server/src
RUN ./mvnw -q -pl apps/server -am -DskipTests package

FROM eclipse-temurin:21-jre-noble

RUN apt-get update \
    && apt-get install --no-install-recommends --yes curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system --gid 10001 huaweidb \
    && useradd --system --uid 10001 --gid huaweidb --home-dir /app huaweidb
WORKDIR /app
COPY --from=build --chown=huaweidb:huaweidb \
    /workspace/apps/server/target/huaweidb-server-*.jar app.jar

USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
