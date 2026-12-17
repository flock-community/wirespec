package community.flock.wirespec.emitters.rust

import community.flock.wirespec.compiler.core.emit.EmitShared
import community.flock.wirespec.compiler.core.ir.File
import community.flock.wirespec.compiler.core.ir.Name
import community.flock.wirespec.compiler.core.ir.generator.RustGenerator
import community.flock.wirespec.compiler.core.parse.ast.Endpoint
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
import community.flock.wirespec.compiler.test.parse
import community.flock.wirespec.compiler.utils.noLogger
import io.kotest.assertions.arrow.core.shouldBeLeft
import io.kotest.assertions.arrow.core.shouldBeRight
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.string.shouldStartWith
import kotlin.test.Test

class RustEmitterTest {

    @Test
    fun compilePartTest() {
        CompilePartTest.compiler { RustEmitter() }.shouldBeRight() shouldBe CompilePartTest.expandedCompiler { RustEmitter() }.shouldBeRight()
    }

    @Test
    fun compileEnumTest() {
        val rust = EmitterFixtures.compileEnumTest

        CompileEnumTest.compiler { RustEmitter() } shouldBeRight rust
    }

    @Test
    fun compileDefaultValueTest() {
        CompileDefaultValueTest.compiler { RustEmitter() }
            .shouldBeLeft()
            .head.message shouldStartWith "Rust does not support default values, but these fields have one: Settings.name, Settings.greeting"
    }

    @Test
    fun compileTypeTest() {
        val rust = EmitterFixtures.compileTypeTest

        CompileTypeTest.compiler { RustEmitter() } shouldBeRight rust
    }

    @Test
    fun compileAnyTest() {
        val rust = EmitterFixtures.compileAnyTest

        CompileAnyTest.compiler { RustEmitter() } shouldBeRight rust
    }

    @Test
    fun compileFieldNameSanitizationTest() {
        val rust = EmitterFixtures.compileFieldNameSanitizationTest

        CompileFieldNameSanitizationTest.compiler { RustEmitter() } shouldBeRight rust
    }

    @Test
    fun compileChannelTest() {
        val rust = EmitterFixtures.compileChannelTest

        CompileChannelTest.compiler { RustEmitter() } shouldBeRight rust
    }

    @Test
    fun compileRpcTest() {
        val rust = EmitterFixtures.compileRpcTest

        CompileRpcTest.compiler { RustEmitter() } shouldBeRight rust
    }

    @Test
    fun compileRefinedTest() {
        val rust = EmitterFixtures.compileRefinedTest

        CompileRefinedTest.compiler { RustEmitter() } shouldBeRight rust
    }

    @Test
    fun compileUnionTest() {
        val rust = EmitterFixtures.compileUnionTest

        CompileUnionTest.compiler { RustEmitter() } shouldBeRight rust
    }

    @Test
    fun compileMinimalEndpointTest() {
        val rust = EmitterFixtures.compileMinimalEndpointTest

        CompileMinimalEndpointTest.compiler { RustEmitter() } shouldBeRight rust
    }

    @Test
    fun compileFullEndpointTest() {
        val rust = EmitterFixtures.compileFullEndpointTest

        CompileFullEndpointTest.compiler { RustEmitter() } shouldBeRight rust
    }

    @Test
    fun compileNestedTypeTest() {
        val rust = EmitterFixtures.compileNestedTypeTest

        CompileNestedTypeTest.compiler { RustEmitter() } shouldBeRight rust
    }

    @Test
    fun compileComplexModelTest() {
        val rust = EmitterFixtures.compileComplexModelTest

        CompileComplexModelTest.compiler { RustEmitter() } shouldBeRight rust
    }

    @Test
    fun compileNestedValidationTest() {
        val rust = EmitterFixtures.compileNestedValidationTest

        CompileNestedValidationTest.compiler { RustEmitter() } shouldBeRight rust
    }

    @Test
    fun sharedOutputTest() {
        val expected = EmitterFixtures.sharedOutputTest

        val emitter = RustEmitter(emitShared = EmitShared(true))
        emitter.emitShared()?.let(RustGenerator::generate) shouldBe expected
    }

    @Test
    fun aParameterIsWrittenByWhatItRefersToInAnotherFile() {
        val ast = parse(
            """
            |endpoint GetNotes GET /notes ?{filter: Filter, tags: NoteId[]} #{`Note-Id`: NoteId?} -> {
            |  200 -> String
            |}
            """.trimMargin(),
            """
            |type NoteId = String(/^[0-9a-f-]{36}$/g)
            |type Filter { text: String }
            """.trimMargin(),
        ).shouldBeRight()
        val endpoint = RustEmitter().emit(ast, noLogger).single { it.file.endsWith("endpoint/get_notes.rs") }.result

        endpoint shouldContain "(String::from(\"filter\"), Some(write_body_param(&request.queries.filter, serialization)))"
        endpoint shouldContain "(String::from(\"tags\"), Some(write_params(&request.queries.tags, serialization)))"
        endpoint shouldContain "request.headers.note_id.as_ref().map(|it| write_param(it, serialization))"
        endpoint shouldContain "present(request.queries.get(\"filter\")).as_ref().map(|it| read_body_param(it, serialization, String::from(\"filter\")))"
        endpoint shouldContain "request.queries.get(\"tags\").as_ref().map(|it| read_params(it, serialization, String::from(\"tags\"))).transpose()?.unwrap_or(Vec::<NoteId>::new())"
    }

    @Test
    fun aBytesBodyIsPassedThroughWithAContentType() {
        val ast = parse(
            """
            |type FileInfo { id: String }
            |endpoint UploadFile PUT Bytes /files/{id: String} #{`File-Name`: String} -> {
            |  200 -> FileInfo
            |}
            |endpoint DownloadFile GET /files/{id: String} -> {
            |  200 -> Bytes
            |}
            """.trimMargin(),
        ).shouldBeRight()
        val files = RustEmitter().emit(ast, noLogger)
        val upload = files.single { it.file.endsWith("endpoint/upload_file.rs") }.result
        val download = files.single { it.file.endsWith("endpoint/download_file.rs") }.result

        upload shouldContain "(String::from(\"Content-Type\"), Some(vec![String::from(\"application/octet-stream\")]))"
        upload shouldContain "body: Some(request.body) }"
        upload shouldContain "request.body.ok_or(WirespecError::MissingBody)?"
        download shouldContain "headers: parameters(std::collections::HashMap::from([(String::from(\"Content-Type\"), Some(vec![String::from(\"application/octet-stream\")]))])), body: Some(r.body) }"
        download shouldContain "Response200::new(response.body.ok_or(WirespecError::MissingBody)?)"
        (upload + download) shouldNotContain "TypeId::of::<Vec<u8>>"
    }

    @Test
    fun aContentTypeTheContractDeclaresIsChosenByTheCaller() {
        val ast = parse(
            """
            |endpoint UploadFile PUT Bytes /files #{`Content-Type`: String} -> {
            |  204 -> Unit
            |}
            """.trimMargin(),
        ).shouldBeRight()
        val upload = RustEmitter().emit(ast, noLogger).single { it.file.endsWith("endpoint/upload_file.rs") }.result

        upload shouldContain "(String::from(\"Content-Type\"), Some(write_param(&request.headers.content_type, serialization)))"
        upload shouldNotContain "application/octet-stream"
    }

    @Test
    fun anOptionalBytesBodyWithoutAValueHasNoContentType() {
        val ast = parse(
            """
            |endpoint UploadFile PUT Bytes? /files -> {
            |  204 -> Unit
            |}
            """.trimMargin(),
        ).shouldBeRight()
        val upload = RustEmitter().emit(ast, noLogger).single { it.file.endsWith("endpoint/upload_file.rs") }.result

        upload shouldContain "(String::from(\"Content-Type\"), request.body.as_ref().map(|it| vec![String::from(\"application/octet-stream\")]))"
        upload shouldContain "body: request.body }"
        upload shouldContain "Request::new(request.body)"
    }

    @Test
    fun theMediaTypeOfABytesBodyIsItsContentType() {
        fun contentTypeOf(mediaType: String): String = parse(
            """
            |endpoint UploadFile PUT Bytes /files -> {
            |  204 -> Unit
            |}
            """.trimMargin(),
        ).shouldBeRight()
            .let { ast -> ast.copy(modules = ast.modules.map { module -> module.copy(statements = module.statements.map { (it as Endpoint).withRequestMediaType(mediaType) }) }) }
            .let { RustEmitter().emit(it, noLogger).single { file -> file.file.endsWith("endpoint/upload_file.rs") }.result }
            .substringAfter("(String::from(\"Content-Type\"), Some(vec![String::from(\"")
            .substringBefore("\")])")

        contentTypeOf("image/png") shouldBe "image/png"
        contentTypeOf("*/*") shouldBe "application/octet-stream"
        contentTypeOf("multipart/mixed; boundary=\"b\"") shouldBe "multipart/mixed; boundary=\\\"b\\\""
    }

    @Test
    fun modFilesListTheModulesOfEveryFile() {
        val directory = "community/flock/wirespec/generated/"
        val files = listOf("model/cat", "model/owner", "channel/cats", "generator/cat_generator")
            .map { File(Name.of(directory + it), emptyList()) }

        RustEmitter(emitShared = EmitShared(true)).emitIndex(files).associate { it.name.value().removePrefix(directory) to RustGenerator.generate(it) } shouldBe mapOf(
            "mod" to "#![allow(warnings)]\npub mod model;\npub mod endpoint;\npub mod channel;\npub mod generator;\npub mod wirespec;\n",
            "model/mod" to "pub mod cat;\npub mod owner;\n",
            "endpoint/mod" to "\n",
            "channel/mod" to "pub mod cats;\n",
            "generator/mod" to "pub mod cat_generator;\n",
        )
    }

    @Test
    fun keywordWithoutRawIdentifierGetsAnUnderscore() {
        compile("type Node { self: String, `type`: String }")
            .invoke { RustEmitter() }
            .shouldBeRight() shouldContain "pub self_: String,\n    pub r#type: String,"
    }
}

private fun Endpoint.withRequestMediaType(mediaType: String): Endpoint = copy(requests = requests.map { request -> request.copy(content = request.content?.copy(type = mediaType)) })
