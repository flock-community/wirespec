ARG JAVA_VERSION=21

FROM maven:3.9-eclipse-temurin-${JAVA_VERSION} AS build

WORKDIR /example
COPY . .
RUN --mount=type=cache,target=/root/.m2/repository,sharing=locked \
    --mount=type=bind,from=wirespec,source=/m2,target=/root/.m2/repository/community/flock/wirespec,rw \
    mvn --batch-mode verify

# For an example without an app: shows the results of the tests that ran in the build
FROM build AS tests

CMD ["sh", "-c", "find . -path '*/surefire-reports/*.txt' -exec cat {} +"]

FROM eclipse-temurin:${JAVA_VERSION}-jre AS app

ARG MODULE=.
COPY --from=build /example/${MODULE}/target/*.jar /app.jar

EXPOSE 8080
CMD ["java", "-jar", "/app.jar"]
