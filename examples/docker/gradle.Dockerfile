ARG JAVA_VERSION=21

FROM gradle:9.7.1-jdk${JAVA_VERSION} AS build

# The task that builds the app, and the directory it writes the app to
ARG APP_TASK
ARG APP_DIR

WORKDIR /example
COPY . .
RUN --mount=type=cache,target=/home/gradle/.gradle/caches \
    --mount=type=bind,from=wirespec,source=/m2,target=/root/.m2/repository/community/flock/wirespec,rw \
    gradle --no-daemon check ${APP_TASK} && mv ${APP_DIR} /app

FROM eclipse-temurin:${JAVA_VERSION}-jre

COPY --from=build /app /app

EXPOSE 8080
