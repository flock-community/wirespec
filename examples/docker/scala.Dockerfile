# The versions of sbt and Scala are those of project/build.properties and build.sbt
FROM sbtscala/scala-sbt:eclipse-temurin-17.0.13_11_1.10.7_3.3.4

COPY --from=wirespec /cli.jar /cli.jar
ENV WIRESPEC_CLI="java -jar /cli.jar"
WORKDIR /example
COPY . .
RUN sbt compile test

EXPOSE 8080
CMD ["sbt", "run"]
