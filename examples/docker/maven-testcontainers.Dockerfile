# The tests start containers, which a Docker build can't. So they run when the container of this image runs, with the
# Docker socket mounted.
ARG JAVA_VERSION=21

FROM maven:3.9-eclipse-temurin-${JAVA_VERSION}

WORKDIR /example
COPY --from=wirespec /m2 /root/.m2/repository/community/flock/wirespec
COPY . .
RUN mvn --batch-mode verify -DskipTests

CMD ["mvn", "--batch-mode", "verify"]
