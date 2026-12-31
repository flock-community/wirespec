FROM maven:3.9-eclipse-temurin-21 AS maven

# GraalVM with native-image and the C toolchain it needs. A native app of Spring Boot 4 needs GraalVM 25 or newer.
FROM bellsoft/liberica-native-image-kit-container:jdk-25-nik-25-glibc AS build

COPY --from=maven /usr/share/maven /usr/share/maven
WORKDIR /example
COPY . .
RUN --mount=type=cache,target=/root/.m2/repository,sharing=locked \
    --mount=type=bind,from=wirespec,source=/m2,target=/root/.m2/repository/community/flock/wirespec,rw \
    /usr/share/maven/bin/mvn --batch-mode -Pnative verify native:compile-no-fork

FROM debian:13-slim

COPY --from=build /example/target/maven-spring-native /app

EXPOSE 8080
CMD ["/app"]
