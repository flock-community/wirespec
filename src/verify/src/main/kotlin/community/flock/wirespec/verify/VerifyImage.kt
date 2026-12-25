package community.flock.wirespec.verify

import org.testcontainers.images.builder.ImageFromDockerfile

internal enum class VerifyImage {
    KOTLIN_1 {
        override val image: String by lazy {
            val version = "1.9.24"
            ImageFromDockerfile("wirespec-kotlin-1-verify", false)
                .withDockerfileFromBuilder { builder ->
                    builder
                        .from("eclipse-temurin:17-jdk")
                        .run("apt-get update -qq && apt-get install -y -qq wget unzip > /dev/null 2>&1")
                        .run(
                            "wget -q https://github.com/JetBrains/kotlin/releases/download/v$version/kotlin-compiler-$version.zip -O /tmp/kotlin.zip && " +
                                    "unzip -q /tmp/kotlin.zip -d /opt && " +
                                    "rm /tmp/kotlin.zip"
                        )
                        .build()
                }
                .get()
        }
    },
    KOTLIN_2 {
        override val image: String by lazy {
            val version = "2.0.21"
            ImageFromDockerfile("wirespec-kotlin-2-verify", false)
                .withDockerfileFromBuilder { builder ->
                    builder
                        .from("eclipse-temurin:17-jdk")
                        .run("apt-get update -qq && apt-get install -y -qq wget unzip > /dev/null 2>&1")
                        .run(
                            "wget -q https://github.com/JetBrains/kotlin/releases/download/v$version/kotlin-compiler-$version.zip -O /tmp/kotlin.zip && " +
                                "unzip -q /tmp/kotlin.zip -d /opt && " +
                                "rm /tmp/kotlin.zip"
                        )
                        .build()
                }
                .get()
        }
    },
    PYTHON {
        override val image: String by lazy {
            ImageFromDockerfile("wirespec-python-verify", false)
                .withDockerfileFromBuilder { builder ->
                    builder
                        .from("python:3.12-slim")
                        .run("pip install mypy")
                        .build()
                }
                .get()
        }
    },
    RUST {
        override val image: String by lazy {
            ImageFromDockerfile("wirespec-rust-verify", false)
                .withDockerfileFromBuilder { builder ->
                    builder
                        .from("rust:1.83-slim")
                        .run("cargo init /app && cd /app && cargo add regex serde --features serde/derive && cargo add serde_json && cargo add pollster")
                        .build()
                }
                .get()
        }
    },
    SCALA {
        override val image: String by lazy {
            ImageFromDockerfile("wirespec-scala-verify", false)
                .withDockerfileFromBuilder { builder ->
                    builder
                        .from("eclipse-temurin:17-jdk")
                        .run("apt-get update -qq && apt-get install -y -qq curl > /dev/null 2>&1")
                        .run(
                            "curl -sSLf https://scala-cli.virtuslab.org/get | sh && " +
                                "ln -s /root/.cache/scalacli/local-repo/bin/scala-cli/scala-cli /usr/local/bin/scala-cli && " +
                                "scala-cli version"
                        )
                        // Fetch the Scala compiler and the Bloop compile server into the image: fetching them
                        // in every fresh container made its first compile take a minute.
                        .run(
                            "mkdir -p /tmp/warm && echo 'object Warm' > /tmp/warm/Warm.scala && " +
                                "scala-cli compile /tmp/warm/Warm.scala && scala-cli --power bloop exit && rm -rf /tmp/warm"
                        )
                        .build()
                }
                .get()
        }
    },
    /** With the MCP SDK of the language, and apart from the image without it, so other generated code stays free of dependencies. */
    PYTHON_MCP {
        override val image: String by lazy {
            ImageFromDockerfile("wirespec-python-mcp-verify", false)
                .withDockerfileFromBuilder { builder ->
                    builder
                        .from("python:3.12-slim")
                        .run("pip install mypy mcp==2.4.1")
                        .build()
                }
                .get()
        }
    },
    RUST_MCP {
        override val image: String by lazy {
            ImageFromDockerfile("wirespec-rust-mcp-verify", false)
                .withDockerfileFromBuilder { builder ->
                    builder
                        // The first version of Rust that rmcp supports
                        .from("rust:1.88-slim")
                        .run(
                            "cargo init /app --name app && cd /app && " +
                                "cargo add rmcp@3.17.0 --features transport-streamable-http-server && " +
                                "cargo add regex serde serde_json tokio http http-body-util bytes --features serde/derive,tokio/full && " +
                                "cargo build"
                        )
                        .build()
                }
                .get()
        }
    },
    TYPESCRIPT_MCP {
        override val image: String by lazy {
            ImageFromDockerfile("wirespec-typescript-mcp-verify", false)
                .withDockerfileFromBuilder { builder ->
                    builder
                        .from("node:20-slim")
                        .run("npm install -g typescript@6.0.3 tsx@4.23.0 && npm install --prefix /app @modelcontextprotocol/server@2.6.0 @types/node@20")
                        .build()
                }
                .get()
        }
    },
    TYPESCRIPT {
        override val image: String by lazy {
            ImageFromDockerfile("wirespec-typescript-verify", false)
                .withDockerfileFromBuilder { builder ->
                    builder
                        .from("node:20-slim")
                        // Pinned: typescript@7 (published 2026-07-08) breaks the verify harness;
                        // 6.0.3 is the last version that accepts this harness's tsconfig
                        // (ignoreDeprecations "6.0" is rejected by 5.x)
                        .run("npm install -g typescript@6.0.3 tsx@4.23.0")
                        .build()
                }
                .get()
        }
    };

    abstract val image: String
}
