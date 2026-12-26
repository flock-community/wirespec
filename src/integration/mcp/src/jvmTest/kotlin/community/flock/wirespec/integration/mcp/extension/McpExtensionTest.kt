package community.flock.wirespec.integration.mcp.extension

import arrow.core.nonEmptyListOf
import community.flock.wirespec.compiler.core.FileUri
import community.flock.wirespec.compiler.core.ModuleContent
import community.flock.wirespec.compiler.core.ParseContext
import community.flock.wirespec.compiler.core.WirespecSpec
import community.flock.wirespec.compiler.core.emit.Emitted
import community.flock.wirespec.compiler.core.emit.FileExtension
import community.flock.wirespec.compiler.core.emit.PackageName
import community.flock.wirespec.compiler.core.ir.emit.IrEmitter
import community.flock.wirespec.compiler.core.ir.extension.applyExtensions
import community.flock.wirespec.compiler.core.parse
import community.flock.wirespec.compiler.utils.NoLogger
import community.flock.wirespec.compiler.utils.noLogger
import community.flock.wirespec.emitters.java.JavaEmitter
import community.flock.wirespec.emitters.kotlin.KotlinEmitter
import community.flock.wirespec.emitters.python.PythonEmitter
import community.flock.wirespec.emitters.rust.RustEmitter
import community.flock.wirespec.emitters.scala.ScalaEmitter
import community.flock.wirespec.emitters.typescript.TypeScriptEmitter
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import kotlin.test.Test

class McpExtensionTest {

    private val packageName = PackageName("community.flock.generated")

    @Test
    fun writesTheDefinitionTheToolsAndTheHandlersInEverySupportedLanguage() {
        mapOf(
            JavaEmitter(packageName) to "community/flock/generated/McpTools.java",
            KotlinEmitter(packageName) to "community/flock/generated/McpTools.kt",
            ScalaEmitter(packageName) to "community/flock/generated/McpTools.scala",
            TypeScriptEmitter() to "McpTools.ts",
            PythonEmitter(packageName) to "community/flock/generated/McpTools.py",
            RustEmitter(packageName) to "community/flock/generated/mcp_tools.rs",
        ).forEach { (emitter, tools) ->
            emit("endpoint GetPets GET /pets -> { 200 -> String }", emitter = emitter).map { it.file } shouldContainAll
                listOf("Definition", "Tools", "Handlers").map { tools.replace("McpTools", "Mcp$it").replace("mcp_tools", "mcp_${it.lowercase()}") }
        }
    }

    @Test
    fun namesTheServerAfterThePackageWithoutAnAnnotation() {
        definition("endpoint GetPets GET /pets -> { 200 -> String }") shouldContain "name = \"community.flock.generated\""
    }

    @Test
    fun escapesTheTextOfAnAnnotation() {
        definition("@Description(\"Costs \$price\")\nendpoint GetPets GET /pets -> { 200 -> String }") shouldContain "Costs \\\$price."
    }

    @Test
    fun writesTheDefaultOfAFieldInItsSchema() {
        definition("type Pet { legs: Integer32 = 4 }\nendpoint CreatePet POST Pet /pets -> { 200 -> String }") shouldContain """\"legs\":{\"type\":\"integer\",\"default\":4}},\"required\":[]"""
    }

    @Test
    fun leavesOutTheEndpointsOfAnIgnoredFile() {
        val definition = definition(
            "endpoint GetPets GET /pets -> { 200 -> String }",
            "@file:McpIgnore\n\nendpoint Login GET /login -> { 200 -> String }",
        )

        definition shouldContain "GetPets"
        definition shouldNotContain "Login"
    }

    @Test
    fun writesNothingWithoutTools() {
        emit("@McpIgnore\nendpoint GetPets GET /pets -> { 200 -> String }").none { "Mcp" in it.file } shouldBe true
    }

    @Test
    fun leavesOtherLanguagesUnchanged() {
        emit("endpoint GetPets GET /pets -> { 200 -> String }", language = FileExtension.Wirespec).none { "Mcp" in it.file } shouldBe true
    }

    @Test
    fun refusesWhatAToolCannotExpress() {
        failure("@McpTool(\"get pets\")\nendpoint GetPets GET /pets -> { 200 -> String }") shouldContain "The MCP tool name get pets of endpoint GetPets"
        failure("@McpTool(\"pets\")\nendpoint A GET /a -> { 200 -> String }\n@McpTool(\"pets\")\nendpoint B GET /b -> { 200 -> String }") shouldContain "Two endpoints have the MCP tool name pets"
        failure("endpoint GetPets GET /pets/{id: String} ? {id: String} -> { 200 -> String }") shouldContain "Endpoint GetPets has two arguments named id"
        failure("type Pet { name: String }\n@OpenAPIContentType(\"application/xml\")\nendpoint A POST Pet /a -> { 200 -> String }") shouldContain "cannot send the body of endpoint A as application/xml"
    }

    private fun failure(source: String): String = shouldThrow<RuntimeException> { emit(source) }.message.orEmpty()

    private fun definition(vararg sources: String): String = emit(*sources).single { it.file.endsWith("McpDefinition.kt") }.result

    private fun emit(vararg sources: String, emitter: IrEmitter = KotlinEmitter(packageName), language: FileExtension = emitter.extension): List<Emitted> = object : ParseContext, NoLogger {
        override val spec = WirespecSpec
    }
        .parse(sources.mapIndexed { index, source -> ModuleContent(FileUri("$index.ws"), source) }.let { nonEmptyListOf(it.first(), *it.drop(1).toTypedArray()) })
        .fold({ error(it.head.message) }, { it })
        .let { emitter.applyExtensions(nonEmptyListOf(McpExtension(packageName, language))).emit(it, noLogger) }
}
