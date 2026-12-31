# Wirespec examples

Each directory is a self-contained example project showing Wirespec with a particular build tool or
integration (Maven, Gradle, npm, Cargo, sbt).

## Build, test and run

The examples need nothing on your machine but Docker, with Compose 2.24 or newer. Java, Maven, Gradle, Node, Rust, sbt
and Wirespec itself, which is built from this repository, are all in the images. From this directory:

```shell
docker compose build maven-spring-compile         # build and test one example
docker compose up maven-spring-compile            # run its app
docker compose --profile tests build              # build and test all examples
docker compose up --wait                          # run all apps, and wait until they accept connections
docker compose down                               # stop them
```

`make example`, from the repository root, builds and tests all examples and checks that every app starts.

Some examples build, test and run on Java 17, the lowest version Wirespec supports, and others on Java 21. The version
is in [`compose.yaml`](compose.yaml), and in the build file of the example.

| Example                                                            | Runs on           | App                     |
|--------------------------------------------------------------------|-------------------|-------------------------|
| [gradle-kotest](gradle-kotest)                                     | Java 21           | <http://localhost:8081> |
| [gradle-ktor](gradle-ktor)                                         | Java 17           | <http://localhost:8082> |
| [maven-preprocessor](maven-preprocessor)                           | Java 17           | only tests              |
| [maven-spring-avro](maven-spring-avro)                             | Java 17           | only tests              |
| [maven-spring-boot-4-integration](maven-spring-boot-4-integration) | Java 21           | <http://localhost:8083> |
| [maven-spring-compile](maven-spring-compile)                       | Java 21           | <http://localhost:8084> |
| [maven-spring-convert](maven-spring-convert)                       | Java 17           | <http://localhost:8085> |
| [maven-spring-custom](maven-spring-custom)                         | Java 17           | <http://localhost:8086> |
| [maven-spring-integration](maven-spring-integration)               | Java 21           | <http://localhost:8087> |
| [maven-spring-kotlin](maven-spring-kotlin)                         | Java 21           | <http://localhost:8088> |
| [maven-spring-native](maven-spring-native)                         | GraalVM 25 native | <http://localhost:8089> |
| [maven-wiremock](maven-wiremock)                                   | Java 17           | only tests              |
| [npm-typescript](npm-typescript)                                   | Node 22           | only tests              |
| [rust-petstore](rust-petstore)                                     | Rust              | <http://localhost:8090> |
| [scala-zio](scala-zio)                                             | Java 17           | <http://localhost:8091> |

The tests run while the image is built, so a failing test fails the build. `maven-spring-avro` is the exception: its
tests start Kafka with Testcontainers, which a Docker build can't. Run them with:

```shell
docker compose run --rm maven-spring-avro
```

The Dockerfiles are in [`docker`](docker), one per build tool. To add an example, add it to `compose.yaml`, to the table
above and to the `example-test` job of the [CI workflow](../.github/workflows/build.yml).

## Work on an example with local tools

To format the examples, or to build them outside Docker, use the Gradle tasks below. They need a JDK 21, and Node for
the npm example.

All examples are modules of the root Gradle build, discovered by their marker file (`pom.xml`,
`package.json`, `Cargo.toml`, `build.sbt`), so adding a new example directory automatically adds it
to the build. The two Gradle examples keep their own standalone builds and are driven through
nested builds. Examples are never built by the default build — only by the tasks below.

From the repository root:

```shell
./gradlew buildExamples     # build and test all examples
./gradlew cleanExamples     # clean all examples
./gradlew formatExamples    # format all examples
./gradlew yoloExamples      # build Maven and Gradle examples without running tests
./gradlew installWrappers   # install the sbt wrapper and the cargo toolchain where missing
```

Single examples all share one task shape, regardless of build tool:

```shell
./gradlew :examples:build-maven-spring-compile
./gradlew :examples:build-gradle-ktor
./gradlew :examples:clean-npm-typescript
```

Each task provisions the wrappers it needs, and an example declaring the
GraalVM `native-maven-plugin` automatically builds native when a native toolchain (`GRAALVM_HOME`
or `native-image` on the `PATH`) is available, and falls back to a plain JVM build otherwise.

Most examples resolve Wirespec artifacts with version `0.0.0-SNAPSHOT` from Maven local; publish
them first from the repository root:

```shell
./gradlew publishToMavenLocal
```

The npm example additionally needs the npm plugin distribution:

```shell
./gradlew :src:plugin:npm:jsNodeProductionLibraryDistribution
```

### Wrappers and toolchains

The example projects carry no wrappers of their own; Gradle is responsible for installing and
running the right tools:

- **Maven**: the Maven wrapper is never checked in — Gradle downloads it fresh from Maven Central
  into `examples/build/maven-wrapper`, at the versions pinned in
  `examples/.mvn/wrapper/maven-wrapper.properties`, and all Maven examples share it.
- **Gradle**: the standalone Gradle examples run as nested builds with the root wrapper's Gradle
  version.
- **sbt**: `installWrappers` downloads the [sbt-extras](https://github.com/dwijnand/sbt-extras)
  wrapper into `scala-zio/sbt`; the sbt version is pinned in `scala-zio/project/build.properties`.
- **cargo**: `installWrappers` installs the toolchain via rustup when `cargo` is not already
  available.
