package community.flock.wirespec.emitters.python

import community.flock.wirespec.compiler.core.emit.EmitShared
import community.flock.wirespec.compiler.core.ir.generator.PythonGenerator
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
import community.flock.wirespec.compiler.test.compile
import io.kotest.assertions.arrow.core.shouldBeLeft
import io.kotest.assertions.arrow.core.shouldBeRight
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import kotlin.test.Test

class PythonEmitterTest {

    @Test
    fun compilePartTest() {
        CompilePartTest.compiler { PythonEmitter() }.shouldBeRight() shouldBe CompilePartTest.expandedCompiler { PythonEmitter() }.shouldBeRight()
    }

    @Test
    fun compileFullEndpointTest() {
        val python = EmitterFixtures.compileFullEndpointTest

        CompileFullEndpointTest.compiler { PythonEmitter() } shouldBeRight python
    }

    @Test
    fun compileChannelTest() {
        val python = EmitterFixtures.compileChannelTest

        CompileChannelTest.compiler { PythonEmitter() } shouldBeRight python
    }

    @Test
    fun compileRpcTest() {
        val python = EmitterFixtures.compileRpcTest

        CompileRpcTest.compiler { PythonEmitter() } shouldBeRight python
    }

    @Test
    fun compileEnumTest() {
        val python = EmitterFixtures.compileEnumTest

        CompileEnumTest.compiler { PythonEmitter() } shouldBeRight python
    }

    @Test
    fun compileMinimalEndpointTest() {
        val python = EmitterFixtures.compileMinimalEndpointTest

        CompileMinimalEndpointTest.compiler { PythonEmitter() } shouldBeRight python
    }

    @Test
    fun compileRefinedTest() {
        val python = EmitterFixtures.compileRefinedTest

        CompileRefinedTest.compiler { PythonEmitter() } shouldBeRight python
    }

    @Test
    fun compileUnionTest() {
        val python = EmitterFixtures.compileUnionTest

        CompileUnionTest.compiler { PythonEmitter() } shouldBeRight python
    }

    @Test
    fun compileDefaultValueTest() {
        CompileDefaultValueTest.compiler { PythonEmitter() }
            .shouldBeLeft()
            .head.message shouldStartWith "Python does not support default values, but these fields have one: Settings.name, Settings.greeting"
    }

    @Test
    fun compileTypeTest() {
        val python = EmitterFixtures.compileTypeTest

        CompileTypeTest.compiler { PythonEmitter() } shouldBeRight python
    }

    @Test
    fun compileAnyTest() {
        val python = EmitterFixtures.compileAnyTest

        CompileAnyTest.compiler { PythonEmitter() } shouldBeRight python
    }

    @Test
    fun compileFieldNameSanitizationTest() {
        val python = EmitterFixtures.compileFieldNameSanitizationTest

        CompileFieldNameSanitizationTest.compiler { PythonEmitter() } shouldBeRight python
    }

    @Test
    fun endpointParametersThatAreNotIdentifiers() {
        val source = """
            |endpoint GetLine GET /lines/{`1st-line`: String}?{`2nd-line`: String, `from`: String}#{`3rd-line`: String} -> {
            |  200 -> String #{`4th-line`: String}
            |}
        """.trimMargin()

        val python = compile(source).invoke { PythonEmitter() }.shouldBeRight()

        python shouldContain "async def get_line(self, _1stLine: str, _2ndLine: str, _from: str, _3rdLine: str)"
        python shouldContain "request = Request(_1stLine=_1stLine, _2ndLine=_2ndLine, _from=_from, _3rdLine=_3rdLine)"
        python shouldContain "self.queries = Queries(_2ndLine=_2ndLine, _from=_from)"
        python shouldContain "'2nd-line': serialization.serializeParam(request.queries._2ndLine, str)"
        python shouldContain "self.headers = Response200Headers(_4thLine=_4thLine)"
    }

    @Test
    fun compileNestedTypeTest() {
        val python = EmitterFixtures.compileNestedTypeTest

        CompileNestedTypeTest.compiler { PythonEmitter() } shouldBeRight python
    }

    @Test
    fun compileComplexModelTest() {
        val python = EmitterFixtures.compileComplexModelTest

        CompileComplexModelTest.compiler { PythonEmitter() } shouldBeRight python
    }

    @Test
    fun compileNestedValidationTest() {
        val python = EmitterFixtures.compileNestedValidationTest

        CompileNestedValidationTest.compiler { PythonEmitter() } shouldBeRight python
    }

    @Test
    fun sharedOutputTest() {
        val expected = EmitterFixtures.sharedOutputTest

        val emitter = PythonEmitter(emitShared = EmitShared(true))
        emitter.emitShared()?.let(PythonGenerator::generate) shouldBe expected
    }
}
