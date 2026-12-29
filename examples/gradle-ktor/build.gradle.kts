import com.diffplug.gradle.spotless.SpotlessTask
import community.flock.wirespec.integration.kotlinxserialization.extension.KotlinxSerializationExtension
import community.flock.wirespec.plugin.Format
import community.flock.wirespec.plugin.Language
import community.flock.wirespec.plugin.gradle.CompileWirespecTask
import community.flock.wirespec.plugin.gradle.ConvertWirespecTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    application
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.spotless)
    alias(libs.plugins.wirespec)
}

group = "community.flock.wirespec.example.gradle"
version = libs.versions.wirespec.get()

application {
    mainClass.set("community.flock.wirespec.example.maven.custom.app.ApplicationKt")
}

// The lowest Java version the app runs on. It builds with any newer JDK.
java {
    targetCompatibility = JavaVersion.toVersion(libs.versions.java.get())
}

repositories {
    mavenCentral()
    mavenLocal()
}

dependencies {
    implementation(libs.wirespec.integration)
    implementation(libs.bundles.ktor)
    implementation(libs.jackson)
    implementation(libs.logback)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.bundles.ktor.test)
}

tasks.withType<KotlinCompile> {
    dependsOn("wirespec-kotlin")
    dependsOn("wirespec-typescript")
    dependsOn("wirespec-openapi")
    compilerOptions {
        jvmTarget = JvmTarget.fromTarget(libs.versions.java.get())
        freeCompilerArgs.add("-Xjsr305=strict")
    }
}

tasks.withType<SpotlessTask> {
    dependsOn("wirespec-kotlin")
    dependsOn("wirespec-typescript")
    dependsOn("wirespec-openapi")
}

sourceSets {
    main {
        java {
            srcDir("${layout.buildDirectory.get()}/generated")
        }
    }
}

spotless {
    format("misc") {
        target("**/.gitignore", "**/*.properties", "**/*.md")
        endWithNewline()
    }

    format("wirespec") {
        target("**/*.ws")
        endWithNewline()
    }

    kotlin {
        target("**/*.kt", "**/*.kts")
        targetExclude("**/build/**", "**/resources/**", "**/*Emitter.kt")
        ktlint().editorConfigOverride(
            mapOf("ktlint_code_style" to "intellij_idea"),
        )
    }
}

buildscript {
    dependencies {
        classpath(libs.wirespec.compiler)
        classpath(libs.wirespec.emitters.kotlin)
        classpath(libs.wirespec.kotlinx.serialization)
    }
}

tasks.register<CompileWirespecTask>("wirespec-kotlin") {
    description = "Compile Wirespec to Kotlin"
    group = "Wirespec compile"
    input = layout.projectDirectory.dir("src/main/wirespec")
    output = layout.buildDirectory.dir("generated")
    packageName = "community.flock.wirespec.generated.kotlin"
    language = Language.Kotlin
    extensionClasses = listOf(KotlinxSerializationExtension::class.java)
}

tasks.register<CompileWirespecTask>("wirespec-typescript") {
    description = "Compile Wirespec to TypeScript"
    group = "Wirespec compile"
    input = layout.projectDirectory.dir("src/main/wirespec")
    output = layout.buildDirectory.dir("generated")
    packageName = "community.flock.wirespec.generated.typescript"
    language = Language.TypeScript
}

tasks.register<ConvertWirespecTask>("wirespec-openapi") {
    description = "Convert OpenApi to Wirespec"
    group = "Wirespec convert"
    input = layout.projectDirectory.file("src/main/openapi/petstorev3.json")
    output = layout.buildDirectory.dir("generated")
    packageName = "community.flock.wirespec.generated.openapi"
    language = Language.Wirespec
    format = Format.OpenAPIV3
    preProcessor = { it.replaceFirst("http://www.apache.org/licenses/LICENSE-2.0.html", "https://flock.community") }
}
