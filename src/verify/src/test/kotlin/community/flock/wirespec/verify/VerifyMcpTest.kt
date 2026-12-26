package community.flock.wirespec.verify

import arrow.core.nonEmptyListOf
import arrow.core.nonEmptySetOf
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import community.flock.wirespec.compiler.core.CompilationContext
import community.flock.wirespec.compiler.core.FileUri
import community.flock.wirespec.compiler.core.ModuleContent
import community.flock.wirespec.compiler.core.WirespecSpec
import community.flock.wirespec.compiler.core.compile
import community.flock.wirespec.compiler.core.emit.EmitShared
import community.flock.wirespec.compiler.core.emit.PackageName
import community.flock.wirespec.compiler.core.ir.emit.IrEmitter
import community.flock.wirespec.compiler.core.ir.extension.applyExtensions
import community.flock.wirespec.compiler.utils.NoLogger
import community.flock.wirespec.emitters.java.JavaEmitter
import community.flock.wirespec.emitters.kotlin.KotlinEmitter
import community.flock.wirespec.emitters.python.PythonEmitter
import community.flock.wirespec.emitters.rust.RustEmitter
import community.flock.wirespec.emitters.scala.ScalaEmitter
import community.flock.wirespec.emitters.typescript.TypeScriptEmitter
import community.flock.wirespec.integration.mcp.extension.McpExtension
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.MountableFile
import java.io.File

/**
 * Has the same conversations with the generated MCP tools of every language. They run in the MCP SDK of that language,
 * in the programs of `resources/mcp`: the endpoints of `Conversation` answer with the request they get, and the tools of
 * `Handlers` call the handlers of the endpoints in the program itself.
 */
class VerifyMcpTest : FunSpec({

    mcpLanguages.filterKeys { it in languages }.forEach { (name, language) ->
        programs.forEach { program ->
            val run = McpRun(language, program)
            program.conversations.forEachIndexed { index, conversation ->
                test("${conversation.name} - $name") {
                    conversation.check(run.results[index])
                }
            }
        }
    }
})

private val json = ObjectMapper()

private class Conversation(val name: String, val request: JsonNode, val check: (JsonNode) -> Unit)

/** A program of `resources/mcp`, which has the [conversations] with the tools of the [contract]. */
private class McpProgram(val name: String, val contract: String, val packageName: PackageName, val conversations: List<Conversation>)

private val transportationConversations = listOf(
    conversation("introduces the server", "initialize", """{"protocolVersion":"2025-11-25","capabilities":{},"clientInfo":{"name":"test","version":"1"}}""") {
        it["serverInfo"] shouldBe json.readTree("""{"name":"petstore","version":"2.1.0"}""")
        it["instructions"].asText() shouldBe "Pets and their photos.\n\n- A pet is identified by its id."
    },
    conversation("lists the tools", "tools/list", "{}") {
        it["tools"] shouldBe json.readTree(resource("tools.json"))
    },
    call("sends queries and headers", "list_pets", """{"tags":["a b","é"],"page":2,"X-Request-Id":"x"}""") {
        it.shouldAnswer("GET api|pets", "?page=2", "?tags=a b|é", "Authorization: Bearer token", "X-Request-Id: x", "no body", header = "x-total: 7")
    },
    call("sends a body as JSON", "CreatePet", """{"body":{"kind":"CAT","name":"Rex \"é\"","weight":1.5}}""") {
        it.shouldAnswer("POST api|pets", "Authorization: Bearer token", "Content-Type: application/json", """{"kind":"CAT","name":"Rex \"é\"","weight":1.5}""")
    },
    call("sends a text as it is", "PutNotes", """{"id":"a/b","body":"likes \"fish\""}""") {
        it.shouldAnswer("PUT api|pets|a/b|notes", "Authorization: Bearer token", "Content-Type: application/json", "likes \"fish\"")
    },
    call("sends files as a form", "AddPhotos", """{"id":"1","body":{"caption":"In the \"sun\"","photos":[{"name":"a\"\r\n.png","contentBase64":"cGhvdG8="},{"name":"b.png","contentBase64":"cGhvdG9z"}]}}""") {
        it.shouldAnswer(
            "POST api|pets|1|photos",
            "Authorization: Bearer token",
            "Content-Type: multipart/form-data; boundary=BOUNDARY",
            listOf(
                "--BOUNDARY",
                "Content-Disposition: form-data; name=\"caption\"",
                "",
                "In the \"sun\"",
                "--BOUNDARY",
                "Content-Disposition: form-data; name=\"photos\"; filename=\"a%22%0D%0A.png\"",
                "Content-Type: application/octet-stream",
                "",
                "photo",
                "--BOUNDARY",
                "Content-Disposition: form-data; name=\"photos\"; filename=\"b.png\"",
                "Content-Type: application/octet-stream",
                "",
                "photos",
                "--BOUNDARY--",
                "",
            ).joinToString("\r\n"),
        )
    },
    call("shows an image", "GetPhoto", """{"id":"1","name":"photo.png"}""") {
        it shouldBe json.readTree("""{"content":[{"type":"image","data":"/wAB","mimeType":"image/png"}],"isError":false}""")
    },
    call("embeds another file", "GetPhoto", """{"id":"1","name":"photo.pdf"}""") {
        it shouldBe json.readTree("""{"content":[{"type":"resource","resource":{"uri":"tool://GetPhoto","mimeType":"application/pdf","blob":"/wABAg=="}}],"isError":false}""")
    },
    call("tells that a call without an answer is done", "GetPetById", """{"id":"empty"}""") { it shouldBe answer("Done (HTTP 204)", isError = false) },
    call("tells what the endpoint refuses", "GetPetById", """{"id":"forbidden"}""") { it shouldBe answer("HTTP 403 No access", isError = true) },
    call("hides why a call fails", "GetPetById", """{"id":"broken"}""") { it shouldBe answer("The call failed, it may or may not have been carried out", isError = true) },
    call("refuses a path to another endpoint", "GetPetById", """{"id":".."}""") { it shouldBe answer("id cannot be \"..\"", isError = true) },
    call("refuses a file that is no base64", "AddPhotos", """{"id":"1","body":{"photos":[{"name":"a","contentBase64":"?"}]}}""") {
        it shouldBe answer("photos.contentBase64 is not valid base64", isError = true)
    },
    // Some SDKs check the arguments against the schema themselves, and answer in their own words
    call("refuses a call without a required argument", "GetPetById", "{}") { it["isError"].asBoolean() shouldBe true },
    call("refuses an argument that the tool does not take", "GetPetById", """{"id":"1","name":"Rex"}""") { it["isError"].asBoolean() shouldBe true },
)

private val handlerConversations = listOf(
    call("reads the arguments for a handler", "GetNote", """{"id":"a/b","lines":2}""") { it shouldBe answer("Note a/b, lines 2", "x-total: 3", isError = false) },
    call("leaves out an argument for a handler", "GetNote", """{"id":"1"}""") { it shouldBe answer("Note 1, lines null", "x-total: 3", isError = false) },
    call("prefers the endpoint without a parameter", "GetLatestNote", "{}") { it shouldBe answer("The latest note", isError = false) },
    call("tells what a handler refuses", "GetNote", """{"id":"none"}""") { it shouldBe answer("HTTP 404 No such note", isError = true) },
    call("reads the body and the headers for a handler", "PutNote", """{"id":"1","Editor":"Ann","body":"Milk & \"eggs\""}""") { it shouldBe answer("Done (HTTP 204)", isError = false) },
    call("shows the image of a handler", "GetPicture", """{"id":"1"}""") {
        it shouldBe json.readTree("""{"content":[{"type":"image","data":"/wAB","mimeType":"image/png"}],"isError":false}""")
    },
    call("embeds the bytes of a handler", "GetArchive", """{"id":"1"}""") {
        it shouldBe json.readTree("""{"content":[{"type":"resource","resource":{"uri":"tool://GetArchive","mimeType":"application/octet-stream","blob":"/wABAg=="}}],"isError":false}""")
    },
)

private val programs = listOf(
    McpProgram("Conversation", contract = "petstore.ws", PackageName("com.acme.petstore"), transportationConversations),
    McpProgram("Handlers", contract = "notes.ws", PackageName("com.acme.notes"), handlerConversations),
)

private fun conversation(name: String, method: String, params: String, check: (JsonNode) -> Unit) =
    Conversation(name, json.readTree("""{"jsonrpc":"2.0","id":1,"method":"$method","params":$params}"""), check)

private fun call(name: String, tool: String, arguments: String, check: (JsonNode) -> Unit) =
    conversation(name, "tools/call", """{"name":"$tool","arguments":$arguments}""") { result ->
        // What the newest version of the protocol adds, in the SDKs that have it
        check((result as ObjectNode).without<ObjectNode>(listOf("_meta", "resultType")))
    }

private fun JsonNode.shouldAnswer(vararg request: String, header: String? = null) {
    val text = this["content"][0]["text"].asText()
    val boundary = Regex("boundary=(.+)").find(text)?.groupValues?.get(1)
    (boundary?.let { text.replace(it, "BOUNDARY") } ?: text) shouldBe request.joinToString("\n")
    this["content"].drop(1).map { it["text"].asText() } shouldBe listOfNotNull(header)
    this["isError"].asBoolean() shouldBe false
}

private fun answer(vararg texts: String, isError: Boolean): JsonNode =
    json.valueToTree(mapOf("content" to texts.map { mapOf("type" to "text", "text" to it) }, "isError" to isError))

private val mcpLanguages = mapOf(
    "java-17" to java("eclipse-temurin:17-jdk"),
    "java-21" to java("eclipse-temurin:21-jdk"),
    "kotlin-1" to kotlin(VerifyImage.KOTLIN_1),
    "kotlin-2" to kotlin(VerifyImage.KOTLIN_2),
    "scala" to McpLanguage(
        emitter = { ScalaEmitter(it, EmitShared(true)) },
        image = { VerifyImage.SCALA.image },
        run = "scala-cli run . $(printf -- '--jar %s ' /app/lib/*.jar) --main-class \$PROGRAM -- requests.jsonl",
    ),
    "typescript" to McpLanguage(
        emitter = { TypeScriptEmitter() },
        image = { VerifyImage.TYPESCRIPT_MCP.image },
        run = "tsc && tsx \$PROGRAM.ts requests.jsonl",
    ),
    "python" to McpLanguage(
        emitter = { PythonEmitter(it, EmitShared(true)) },
        image = { VerifyImage.PYTHON_MCP.image },
        run = "python -m mypy --follow-imports=silent \$(find com -name 'Mcp*.py') && python \$PROGRAM.py requests.jsonl",
    ),
    "rust" to McpLanguage(
        emitter = { RustEmitter(it, EmitShared(true)) },
        image = { VerifyImage.RUST_MCP.image },
        run = "cp -r com/acme/* /app/src/generated && cp \$PROGRAM.rs /app/src/main.rs && cargo run --manifest-path /app/Cargo.toml -- requests.jsonl",
    ),
)

private fun java(image: String) = McpLanguage(
    emitter = { JavaEmitter(it, EmitShared(true)) },
    image = { image },
    run = "javac -cp '/app/lib/*' -d /tmp/out $(find . -name '*.java') && java -cp '/tmp/out:/app/lib/*' \$PROGRAM requests.jsonl",
)

private fun kotlin(image: VerifyImage) = McpLanguage(
    emitter = { KotlinEmitter(it, EmitShared(true)) },
    image = { image.image },
    run = "/opt/kotlinc/bin/kotlinc -nowarn -include-runtime -cp \"$(echo /app/lib/*.jar | tr ' ' ':')\" /app/gen -d /tmp/run.jar && java -cp '/tmp/run.jar:/app/lib/*' \${PROGRAM}Kt requests.jsonl",
)

/** How the generated code of a language is compiled and run. The shell command reads the name of the program from `PROGRAM`. */
private class McpLanguage(
    val emitter: (PackageName) -> IrEmitter,
    val image: () -> String,
    val run: String,
)

private class McpRun(private val language: McpLanguage, private val program: McpProgram) {

    private val emitter = language.emitter(program.packageName)

    /** The result of every one of the conversations of the program, in their order. */
    val results: List<JsonNode> get() = outcome.getOrThrow()

    /** A failure is kept, so the other conversations do not compile the same code again. */
    private val outcome: Result<List<JsonNode>> by lazy { runCatching { converse() } }

    private fun converse(): List<JsonNode> =
        GenericContainer(language.image()).withCommand("tail", "-f", "/dev/null").use { container ->
            container.start()
            container.copyFileToContainer(MountableFile.forHostPath(File(System.getProperty("buildDir"), "mcp-server").path), "/app/lib")
            container.copyFileToContainer(MountableFile.forHostPath(writeWorkspace().path), "/app/gen")
            val result = container.execInContainer("sh", "-c", "export LC_ALL=C.UTF-8 PROGRAM=${program.name} && cd /app/gen && ${language.run}")
            withClue({ result.stdout + result.stderr }) { result.exitCode shouldBe 0 }
            result.stdout.lines().filter { it.startsWith(RESULT) }.map { json.readTree(it.removePrefix(RESULT)) }
        }

    private fun writeWorkspace(): File = File(System.getProperty("buildDir"), "generated-workspace/mcp-${program.name}-${System.getProperty("verify.language").orEmpty()}-${emitter.extension.value}").apply {
        deleteRecursively()
        emit().forEach { (path, content) -> File(this, path).apply { parentFile.mkdirs() }.writeText(content) }
        resolve("requests.jsonl").writeText(program.conversations.joinToString("\n") { json.writeValueAsString(it.request) })
        listOf("${program.name}.${emitter.extension.value}", "tsconfig.json").forEach { resolve(it).writeText(resource(it)) }
    }

    private fun emit(): Map<String, String> = object : CompilationContext, NoLogger {
        override val spec = WirespecSpec
        override val emitters = nonEmptySetOf(emitter.applyExtensions(nonEmptyListOf(McpExtension(program.packageName, emitter.extension))))
    }
        .compile(nonEmptyListOf(ModuleContent(FileUri(program.contract), resource(program.contract))))
        .fold({ error -> throw AssertionError("Compilation failed: $error") }, { it })
        .associate { it.file to it.result }

    private companion object {
        const val RESULT = "result: "
    }
}

private fun resource(name: String): String = VerifyMcpTest::class.java.getResource("/mcp/$name")!!.readText()
