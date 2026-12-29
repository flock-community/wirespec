# Builds Wirespec from this repository. The examples take what they need from the result:
# the Maven artifacts, the npm library, the CLI and the Rust crate.
FROM eclipse-temurin:21-jdk AS build

WORKDIR /wirespec
COPY . .
RUN --mount=type=cache,target=/root/.gradle/caches \
    --mount=type=cache,target=/root/.gradle/wrapper \
    ./gradlew --no-daemon --no-configuration-cache \
        publishToMavenLocal \
        :src:plugin:npm:jsNodeProductionLibraryDistribution \
        :src:plugin:cli:jvmJar

FROM scratch

COPY --from=build /root/.m2/repository/community/flock/wirespec /m2
COPY --from=build /wirespec/src/plugin/npm/build/dist/js/productionLibrary /npm
COPY --from=build /wirespec/src/plugin/cli/build/libs/cli-jvm-0.0.0-SNAPSHOT.jar /cli.jar
COPY --from=build /wirespec/src/integration/rust-serde/crate /rust-serde
