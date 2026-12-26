plugins {
    alias(libs.plugins.kotlin.jvm)
}

group = "${libs.versions.group.id.get()}.verify"
version = System.getenv(libs.versions.from.env.get()) ?: libs.versions.default.get()

repositories {
    mavenCentral()
    mavenLocal()
}

kotlin {
    jvmToolchain(libs.versions.java.get().toInt())
}

val verifyEnabled = providers.gradleProperty("verify").isPresent
tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    systemProperty("buildDir", layout.buildDirectory.get().asFile.absolutePath)
    enabled = verifyEnabled
    if (verifyEnabled) dependsOn("copyMcpServer")
}

// `allTests` gives every language its own test task, and those run in parallel: only the tests of a
// single language share a container and workspace, so only they have to run one after another.
// VerifyUtil.kt fails when this list and its `languages` differ.
val languages = listOf("java-17", "java-21", "kotlin-1", "kotlin-2", "python", "typescript", "rust", "scala")

// The MCP Java SDK, which the generated MCP tools of Java, Kotlin and Scala use in their containers
val mcpServer: Configuration by configurations.creating

val copyMcpServer by tasks.registering(Sync::class) {
    from(mcpServer)
    into(layout.buildDirectory.dir("mcp-server"))
}

tasks.processTestResources {
    from(project(":src:integration:mcp").file("src/jvmCodegen/resources/wirespec/petstore.ws")) { into("mcp") }
}

val languageTests = languages.map { language ->
    tasks.register<Test>("test-$language") {
        group = "verification"
        description = "Runs the verify tests for $language"
        testClassesDirs = sourceSets.test.get().output.classesDirs
        classpath = sourceSets.test.get().runtimeClasspath
        systemProperty("verify.language", language)
        systemProperty("verify.languages", languages.joinToString(","))
        // With all languages starting containers at once, Testcontainers' Ryuk container sometimes takes
        // longer than its default 30 seconds to accept connections, which failed a language's whole run.
        environment("TESTCONTAINERS_RYUK_CONTAINER_TIMEOUT", "120")
    }
}

tasks.register("allTests") {
    group = "verification"
    description = "Runs the verify tests of all languages in parallel"
    dependsOn(languageTests)
}

dependencies {
    implementation(project(":src:compiler:core"))
    implementation(project(":src:compiler:test"))
    implementation(project(":src:compiler:emitters:java"))
    implementation(project(":src:compiler:emitters:kotlin"))
    implementation(project(":src:compiler:emitters:python"))
    implementation(project(":src:compiler:emitters:typescript"))
    implementation(project(":src:compiler:emitters:rust"))
    implementation(project(":src:compiler:emitters:scala"))
    implementation(libs.bundles.kotest)
    implementation(libs.testcontainers)
    mcpServer(libs.mcp.java.core)
    mcpServer(libs.mcp.java.jackson2)
    testImplementation(project(":src:integration:mcp"))
    testImplementation(libs.bundles.jackson2)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotest.runner.junit5)
}
