package community.flock.wirespec.emitters.scala

import arrow.core.nonEmptyListOf
import arrow.core.nonEmptySetOf
import community.flock.wirespec.compiler.core.EmitContext
import community.flock.wirespec.compiler.core.FileUri
import community.flock.wirespec.compiler.core.emit.EmitShared
import community.flock.wirespec.compiler.core.emit.PackageName
import community.flock.wirespec.compiler.core.ir.generator.ScalaGenerator
import community.flock.wirespec.compiler.core.parse.ast.AST
import community.flock.wirespec.compiler.core.parse.ast.Definition
import community.flock.wirespec.compiler.core.parse.ast.Module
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
import community.flock.wirespec.compiler.test.CompileUnitResponseEndpointTest
import community.flock.wirespec.compiler.test.NodeFixtures
import community.flock.wirespec.compiler.utils.NoLogger
import io.kotest.assertions.arrow.core.shouldBeLeft
import io.kotest.assertions.arrow.core.shouldBeRight
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.string.shouldStartWith
import kotlin.test.Test

class ScalaEmitterTest {

    @Test
    fun compilePartTest() {
        CompilePartTest.compiler { ScalaEmitter() }.shouldBeRight() shouldBe CompilePartTest.expandedCompiler { ScalaEmitter() }.shouldBeRight()
    }

    private val emitContext = object : EmitContext, NoLogger {
        override val emitters = nonEmptySetOf(ScalaEmitter())
    }

    @Test
    fun testEmitterType() {
        val expected = listOf(
            EmitterFixtures.testEmitterType,
        )

        val res = emitContext.emitFirst(NodeFixtures.type)
        res shouldBe expected
    }

    @Test
    fun testEmitterEmptyType() {
        val expected = listOf(
            EmitterFixtures.testEmitterEmptyType,
        )

        val res = emitContext.emitFirst(NodeFixtures.emptyType)
        res shouldBe expected
    }

    @Test
    fun testEmitterRefined() {
        val expected = listOf(
            EmitterFixtures.testEmitterRefined,
        )

        val res = emitContext.emitFirst(NodeFixtures.refined)
        res shouldBe expected
    }

    @Test
    fun testEmitterEnum() {
        val expected = listOf(
            EmitterFixtures.testEmitterEnum,
        )

        val res = emitContext.emitFirst(NodeFixtures.enum)
        res shouldBe expected
    }

    @Test
    fun compileDefaultValueTest() {
        CompileDefaultValueTest.compiler { ScalaEmitter() }
            .shouldBeLeft()
            .head.message shouldStartWith "Scala does not support default values, but these fields have one: Settings.name, Settings.greeting"
    }

    @Test
    fun compileTypeTest() {
        val scala = EmitterFixtures.compileTypeTest

        CompileTypeTest.compiler { ScalaEmitter() } shouldBeRight scala
    }

    @Test
    fun compileAnyTest() {
        val scala = EmitterFixtures.compileAnyTest

        CompileAnyTest.compiler { ScalaEmitter() } shouldBeRight scala
    }

    @Test
    fun compileFieldNameSanitizationTest() {
        val scala = EmitterFixtures.compileFieldNameSanitizationTest

        CompileFieldNameSanitizationTest.compiler { ScalaEmitter() } shouldBeRight scala
    }

    @Test
    fun compileEnumTest() {
        val scala = EmitterFixtures.compileEnumTest

        CompileEnumTest.compiler { ScalaEmitter() } shouldBeRight scala
    }

    @Test
    fun compileRefinedTest() {
        val scala = EmitterFixtures.compileRefinedTest

        CompileRefinedTest.compiler { ScalaEmitter() } shouldBeRight scala
    }

    @Test
    fun compileUnionTest() {
        val scala = EmitterFixtures.compileUnionTest

        CompileUnionTest.compiler { ScalaEmitter() } shouldBeRight scala
    }

    @Test
    fun compileChannelTest() {
        val scala = EmitterFixtures.compileChannelTest

        CompileChannelTest.compiler { ScalaEmitter() } shouldBeRight scala
    }

    @Test
    fun compileRpcTest() {
        val scala = EmitterFixtures.compileRpcTest

        CompileRpcTest.compiler { ScalaEmitter() } shouldBeRight scala
    }

    @Test
    fun compileMinimalEndpointTest() {
        val scala = EmitterFixtures.compileMinimalEndpointTest

        CompileMinimalEndpointTest.compiler { ScalaEmitter() } shouldBeRight scala
    }

    @Test
    fun compileUnitResponseEndpointTest() {
        val scala = EmitterFixtures.compileUnitResponseEndpointTest

        CompileUnitResponseEndpointTest.compiler { ScalaEmitter() } shouldBeRight scala
    }

    @Test
    fun compileFullEndpointTest() {
        val scala = EmitterFixtures.compileFullEndpointTest

        CompileFullEndpointTest.compiler { ScalaEmitter() } shouldBeRight scala
    }

    @Test
    fun compileNestedTypeTest() {
        val scala = EmitterFixtures.compileNestedTypeTest

        CompileNestedTypeTest.compiler { ScalaEmitter() } shouldBeRight scala
    }

    @Test
    fun compileComplexModelTest() {
        val scala = EmitterFixtures.compileComplexModelTest

        CompileComplexModelTest.compiler { ScalaEmitter() } shouldBeRight scala
    }

    @Test
    fun compileNestedValidationTest() {
        val scala = EmitterFixtures.compileNestedValidationTest

        CompileNestedValidationTest.compiler { ScalaEmitter() } shouldBeRight scala
    }

    @Test
    fun sharedOutputTest() {
        val expected = EmitterFixtures.sharedOutputTest

        val emitter = ScalaEmitter(emitShared = EmitShared(true))
        emitter.emitShared()?.let(ScalaGenerator::generate) shouldBe expected
    }

    @Test
    fun sharedPackageNameTest() {
        val emitter = ScalaEmitter(emitShared = EmitShared(true, PackageName("community.flock.example.wirespec")))

        emitter.emitShared()?.let(ScalaGenerator::generate).orEmpty() shouldStartWith "package community.flock.example.wirespec"
        CompileMinimalEndpointTest.compiler { emitter }.shouldBeRight().run {
            shouldContain("import community.flock.example.wirespec.Wirespec")
            shouldNotContain("community.flock.wirespec.scala")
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
