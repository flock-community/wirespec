package community.flock.wirespec.plugin.npm

import arrow.core.nonEmptyListOf
import community.flock.wirespec.compiler.core.FileUri
import community.flock.wirespec.compiler.core.ModuleContent
import community.flock.wirespec.compiler.core.ParseContext
import community.flock.wirespec.compiler.core.WirespecSpec
import community.flock.wirespec.compiler.core.parse
import community.flock.wirespec.compiler.lib.produce
import community.flock.wirespec.compiler.utils.NoLogger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MainTest {

    private val personWs =
        // language=ws
        """
        |type TodoIdentifier = String(/^[0-9a-f]{8}\b-[0-9a-f]{4}\b-[0-9a-f]{4}\b-[0-9a-f]{4}\b-[0-9a-f]{12}$/g)
        |type Name = String(/^[0-9a-zA-Z]{1,50}$/g)
        |type DutchPostalCode = String(/^([0-9]{4}[A-Z]{2})$/g)
        |type Date = String(/^([0-9]{2}-[0-9]{2}-20[0-9]{2})$/g)
        |
        |type Address {
        |  street: Name,
        |  houseNumber: Integer,
        |  postalCode: DutchPostalCode
        |}
        |
        |type Person {
        |  firstname: Name,
        |  lastName: Name,
        |  age: Integer,
        |  address: Address
        |}
        |
        |type Todo {
        |  id: TodoIdentifier,
        |  person: Person,
        |  done: Boolean,
        |  prio: Integer,
        |  date: Date
        |}
        |
        |type Error {
        |  reason: String
        |}
        |
        |endpoint GetTodos GET /todos -> {
        |    200 -> Todo[]
        |}
        |
        |endpoint PostTodo POST Todo /todos -> {
        |    200 -> Todo
        |}
        |
        |endpoint PutTodo PUT Todo /todos/{id: TodoIdentifier} -> {
        |    200 -> Todo
        |    404 -> Error
        |}
        |
        |endpoint DeleteTodo DELETE /todos/{id: TodoIdentifier} -> {
        |    200 -> Todo
        |    404 -> Error
        |}
        """.trimMargin()

    @Test
    fun testEmit() {
        val res = object : ParseContext, NoLogger {
            override val spec = WirespecSpec
        }.parse(nonEmptyListOf(ModuleContent(FileUri(""), personWs))).getOrNull()
        assertNotNull(res)
        val openApiV2 = emit(res.produce(), Emitters.OPENAPI_V2, "", true)
        val openApiV3 = emit(res.produce(), Emitters.OPENAPI_V3, "", true)
        assertEquals("""{"swagger":"2.0"""", openApiV2.first().result.substring(0, 16))
        assertEquals("""{"openapi":"3.0.0"""", openApiV3.first().result.substring(0, 18))
    }

    @Test
    fun testEmitWithExtensions() {
        val res = object : ParseContext, NoLogger {
            override val spec = WirespecSpec
        }.parse(nonEmptyListOf(ModuleContent(FileUri(""), personWs))).getOrNull()
        assertNotNull(res)
        val supported = Extensions.entries.filter { it.supports(Emitters.KOTLIN) }
        assertEquals(Extensions.entries, supported)
        val kotlin = emit(res.produce(), Emitters.KOTLIN, "community.flock.next", false, supported.toTypedArray())
            .joinToString("\n") { it.result }
        listOf(
            "@kotlinx.serialization.Serializable",
            "@com.fasterxml.jackson.annotation.JsonProperty",
            "@org.springframework.web.bind.annotation.GetMapping(\"/todos\")",
            "class WirespecNativeHints",
            "fun toBuilder()",
            "object TodoAvro",
            "public val GetTodos.generate: GetTodosGenerate",
        ).forEach { assertTrue(it in kotlin, "Missing in the emitted Kotlin: $it") }

        val (forTypeScript, notForTypeScript) = Extensions.entries.partition { it.supports(Emitters.TYPESCRIPT) }
        assertEquals(listOf(Extensions.MCP), forTypeScript)
        val typeScript = emit(res.produce(), Emitters.TYPESCRIPT, "", false)
        val untouched = emit(res.produce(), Emitters.TYPESCRIPT, "", false, notForTypeScript.toTypedArray())
        assertEquals(typeScript.map { it.result }, untouched.map { it.result })
        val withMcp = emit(res.produce(), Emitters.TYPESCRIPT, "", false, forTypeScript.toTypedArray()).joinToString("\n") { it.result }
        listOf("McpDefinition", "registerMcpTools").forEach { assertTrue(it in withMcp, "Missing in the emitted TypeScript: $it") }
    }
}
