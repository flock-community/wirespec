package community.flock.wirespec.emitters.java

import arrow.core.nonEmptyListOf
import arrow.core.nonEmptySetOf
import community.flock.wirespec.compiler.core.EmitContext
import community.flock.wirespec.compiler.core.FileUri
import community.flock.wirespec.compiler.core.emit.EmitShared
import community.flock.wirespec.compiler.core.emit.FileExtension
import community.flock.wirespec.compiler.core.emit.PackageName
import community.flock.wirespec.compiler.core.ir.extension.SyncExtension
import community.flock.wirespec.compiler.core.ir.extension.applyExtensions
import community.flock.wirespec.compiler.core.ir.generator.JavaGenerator
import community.flock.wirespec.compiler.core.parse.ast.AST
import community.flock.wirespec.compiler.core.parse.ast.Definition
import community.flock.wirespec.compiler.core.parse.ast.DefinitionIdentifier
import community.flock.wirespec.compiler.core.parse.ast.Endpoint
import community.flock.wirespec.compiler.core.parse.ast.Enum
import community.flock.wirespec.compiler.core.parse.ast.Field
import community.flock.wirespec.compiler.core.parse.ast.FieldIdentifier
import community.flock.wirespec.compiler.core.parse.ast.Module
import community.flock.wirespec.compiler.core.parse.ast.Reference
import community.flock.wirespec.compiler.core.parse.ast.Root
import community.flock.wirespec.compiler.core.parse.ast.Shape
import community.flock.wirespec.compiler.core.parse.ast.Type
import community.flock.wirespec.compiler.test.CompileAnyTest
import community.flock.wirespec.compiler.test.CompileChannelTest
import community.flock.wirespec.compiler.test.CompileComplexModelTest
import community.flock.wirespec.compiler.test.CompileDefaultValueTest
import community.flock.wirespec.compiler.test.CompileEnumTest
import community.flock.wirespec.compiler.test.CompileFieldNameSanitizationTest
import community.flock.wirespec.compiler.test.CompileFullEndpointTest
import community.flock.wirespec.compiler.test.CompileMinimalEndpointTest
import community.flock.wirespec.compiler.test.CompileNestedTypeTest
import community.flock.wirespec.compiler.test.CompileNestedValidationTest
import community.flock.wirespec.compiler.test.CompilePartTest
import community.flock.wirespec.compiler.test.CompileRefinedTest
import community.flock.wirespec.compiler.test.CompileRpcTest
import community.flock.wirespec.compiler.test.CompileTypeTest
import community.flock.wirespec.compiler.test.CompileUnionTest
import community.flock.wirespec.compiler.test.NodeFixtures
import community.flock.wirespec.compiler.utils.NoLogger
import community.flock.wirespec.compiler.utils.noLogger
import io.kotest.assertions.arrow.core.shouldBeLeft
import io.kotest.assertions.arrow.core.shouldBeRight
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.string.shouldStartWith
import kotlin.test.Test

class JavaEmitterTest {
    @Test
    fun signedNumericEnumLabelsHaveDistinctNames() {
        val enum = Enum(null, emptyList(), DefinitionIdentifier("ErrorCode"), setOf("1", "-1", "-999"))
        val root = Root(nonEmptyListOf(Module(FileUri(""), nonEmptyListOf(enum), emptyList())), emptyList())
        val java = JavaEmitter().emit(root, noLogger).single { "/model/" in it.file }.result

        java shouldContain "_1(\"1\")"
        java shouldContain "_NEGATIVE_1(\"-1\")"
        java shouldContain "_NEGATIVE_999(\"-999\")"
    }

    @Test
    fun clientImportsUseEmittedModelNames() {
        val endpoint = Endpoint(
            comment = null,
            annotations = emptyList(),
            identifier = DefinitionIdentifier("GetError"),
            method = Endpoint.Method.GET,
            path = listOf(Endpoint.Segment.Literal("error")),
            queries = Shape(emptyList()),
            headers = Shape(emptyList()),
            requests = listOf(Endpoint.Request(null)),
            responses = listOf(Endpoint.Response("200", Shape(emptyList()), Reference.Custom("Error_code", false), emptyList())),
        )
        val java = JavaGenerator.generate(JavaEmitter().emitClient(listOf(endpoint), noLogger))

        java shouldContain "import community.flock.wirespec.generated.model.ErrorCode;"
        java shouldNotContain "import community.flock.wirespec.generated.model.Error_code;"
    }

    @Test
    fun regexConstraintsEscapeJavaStringLiterals() {
        val regex = community.flock.wirespec.compiler.core.ir.Constraint.RegexMatch(
            "^[\\w\\\"\\n\\r\\t]*$",
            "",
            community.flock.wirespec.compiler.core.ir.RawExpression("value"),
        )
        val function = community.flock.wirespec.compiler.core.ir.Function(
            name = community.flock.wirespec.compiler.core.ir.Name("validate"),
            parameters = emptyList(),
            returnType = community.flock.wirespec.compiler.core.ir.Type.Boolean,
            body = listOf(community.flock.wirespec.compiler.core.ir.ReturnStatement(regex)),
        )
        JavaGenerator.generate(function) shouldContain
            """java.util.regex.Pattern.compile("^[\\w\\\"\\n\\r\\t]*$").matcher(value).find()"""
    }

    @Test
    fun generatorReferencesUseSanitizedSchemaNames() {
        val type = Type(
            null,
            emptyList(),
            DefinitionIdentifier("Error_1.0"),
            Shape(listOf(Field(emptyList(), FieldIdentifier("severity"), Reference.Custom("Error_1.0_severity", false)))),
            emptyList(),
        )
        val enum = Enum(null, emptyList(), DefinitionIdentifier("Error_1.0_severity"), setOf("critical"))
        val root = Root(nonEmptyListOf(Module(FileUri(""), nonEmptyListOf(type, enum), emptyList())), emptyList())
        val output = JavaEmitter().emit(root, noLogger).filter { "/generator/" in it.file }
        output.size shouldBe 2
        val java = output.joinToString("\n") { it.result }
        java shouldNotContain "Error_1.0"
        java shouldContain "import community.flock.wirespec.generated.model.Error10;"
        java shouldContain "return new Error10("
        java shouldContain "Error10Severity.valueOf("
        java shouldContain "Error10Severity.class"
    }

    @Test
    fun compilePartTest() {
        CompilePartTest.compiler { JavaEmitter() }.shouldBeRight() shouldBe CompilePartTest.expandedCompiler { JavaEmitter() }.shouldBeRight()
    }

    private val emitContext = object : EmitContext, NoLogger {
        override val emitters = nonEmptySetOf(JavaEmitter())
    }

    @Test
    fun testEmitterType() {
        emitContext.emitFirst(NodeFixtures.type) shouldBe listOf(EmitterFixtures.testEmitterType)
    }

    @Test
    fun testEmitterEmptyType() {
        emitContext.emitFirst(NodeFixtures.emptyType) shouldBe listOf(EmitterFixtures.testEmitterEmptyType)
    }

    @Test
    fun testEmitterRefined() {
        emitContext.emitFirst(NodeFixtures.refined) shouldBe listOf(EmitterFixtures.testEmitterRefined)
    }

    @Test
    fun testEmitterEnum() {
        emitContext.emitFirst(NodeFixtures.enum) shouldBe listOf(EmitterFixtures.testEmitterEnum)
    }

    @Test
    fun compileFullEndpointTest() {
        CompileFullEndpointTest.compiler { JavaEmitter() } shouldBeRight EmitterFixtures.compileFullEndpointTest
    }

    @Test
    fun compileChannelTest() {
        CompileChannelTest.compiler { JavaEmitter() } shouldBeRight EmitterFixtures.compileChannelTest
    }

    @Test
    fun compileRpcTest() {
        CompileRpcTest.compiler { JavaEmitter() } shouldBeRight EmitterFixtures.compileRpcTest
    }

    @Test
    fun compileEnumTest() {
        CompileEnumTest.compiler { JavaEmitter() } shouldBeRight EmitterFixtures.compileEnumTest
    }

    @Test
    fun compileMinimalEndpointTest() {
        CompileMinimalEndpointTest.compiler { JavaEmitter() } shouldBeRight EmitterFixtures.compileMinimalEndpointTest
    }

    @Test
    fun syncEmitsTheHandlerWithoutCompletableFuture() {
        val java = EmitterFixtures.compileMinimalEndpointTest
            .replace("java.util.concurrent.CompletableFuture<Response<?>> getTodos(Request request)", "Response<?> getTodos(Request request)")

        CompileMinimalEndpointTest.compiler { JavaEmitter().applyExtensions(nonEmptyListOf(SyncExtension(FileExtension.Java))) } shouldBeRight java
    }

    @Test
    fun syncEmitsTheRpcServiceWithoutCompletableFuture() {
        val java = EmitterFixtures.compileRpcTest
            .replace("java.util.concurrent.CompletableFuture<Response> getUser(", "Response getUser(")
            .replace("java.util.concurrent.CompletableFuture<String> ping(", "String ping(")

        CompileRpcTest.compiler { JavaEmitter().applyExtensions(nonEmptyListOf(SyncExtension(FileExtension.Java))) } shouldBeRight java
    }

    @Test
    fun compileRefinedTest() {
        CompileRefinedTest.compiler { JavaEmitter() } shouldBeRight EmitterFixtures.compileRefinedTest
    }

    @Test
    fun compileUnionTest() {
        CompileUnionTest.compiler { JavaEmitter() } shouldBeRight EmitterFixtures.compileUnionTest
    }

    @Test
    fun compileDefaultValueTest() {
        CompileDefaultValueTest.compiler { JavaEmitter() }
            .shouldBeLeft()
            .head.message shouldStartWith "Java does not support default values, but these fields have one: Settings.name, Settings.greeting"
    }

    @Test
    fun compileTypeTest() {
        CompileTypeTest.compiler { JavaEmitter() } shouldBeRight EmitterFixtures.compileTypeTest
    }

    @Test
    fun compileAnyTest() {
        CompileAnyTest.compiler { JavaEmitter() } shouldBeRight EmitterFixtures.compileAnyTest
    }

    @Test
    fun compileFieldNameSanitizationTest() {
        CompileFieldNameSanitizationTest.compiler { JavaEmitter() } shouldBeRight EmitterFixtures.compileFieldNameSanitizationTest
    }

    @Test
    fun compileNestedTypeTest() {
        CompileNestedTypeTest.compiler { JavaEmitter() } shouldBeRight EmitterFixtures.compileNestedTypeTest
    }

    @Test
    fun compileComplexModelTest() {
        CompileComplexModelTest.compiler { JavaEmitter() } shouldBeRight EmitterFixtures.compileComplexModelTest
    }

    @Test
    fun compileNestedValidationTest() {
        CompileNestedValidationTest.compiler { JavaEmitter() } shouldBeRight EmitterFixtures.compileNestedValidationTest
    }

    @Test
    fun sharedOutputTest() {
        val emitter = JavaEmitter(emitShared = EmitShared(true))
        emitter.emitShared()?.let(JavaGenerator::generate) shouldBe EmitterFixtures.sharedOutputTest
    }

    @Test
    fun sharedPackageNameTest() {
        val emitter = JavaEmitter(emitShared = EmitShared(true, PackageName("community.flock.example.wirespec")))

        emitter.emitShared()?.let(JavaGenerator::generate).orEmpty() shouldStartWith "package community.flock.example.wirespec"
        CompileMinimalEndpointTest.compiler { emitter }.shouldBeRight().run {
            shouldContain("import community.flock.example.wirespec.Wirespec")
            shouldNotContain("community.flock.wirespec.java")
        }
    }

    private fun EmitContext.emitFirst(node: Definition) = emitters.map {
        val ast = AST(
            nonEmptyListOf(
                Module(
                    FileUri(""),
                    nonEmptyListOf(node),
                    annotations = emptyList(),
                ),
            ),
            annotations = emptyList(),
        )
        it.emit(ast, logger).first().result
    }
}
