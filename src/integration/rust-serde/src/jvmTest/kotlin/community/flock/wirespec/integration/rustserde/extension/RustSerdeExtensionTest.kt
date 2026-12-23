package community.flock.wirespec.integration.rustserde.extension

import arrow.core.nonEmptyListOf
import community.flock.wirespec.compiler.core.FileUri
import community.flock.wirespec.compiler.core.ModuleContent
import community.flock.wirespec.compiler.core.ParseContext
import community.flock.wirespec.compiler.core.WirespecSpec
import community.flock.wirespec.compiler.core.emit.EmitShared
import community.flock.wirespec.compiler.core.emit.PackageName
import community.flock.wirespec.compiler.core.ir.extension.applyExtensions
import community.flock.wirespec.compiler.core.parse
import community.flock.wirespec.compiler.core.parse.ast.AST
import community.flock.wirespec.compiler.utils.NoLogger
import community.flock.wirespec.compiler.utils.noLogger
import community.flock.wirespec.emitters.rust.RustEmitter
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import java.io.File
import kotlin.test.Test

class RustSerdeExtensionTest {

    private val source =
        """
        |type ItemId = String(/^[a-z0-9-]+$/g)
        |enum Role { USER, ASSISTANT }
        |type UserMessage { role: Role, text: String }
        |type AssistantMessage { role: Role, text: String }
        |type Message = UserMessage | AssistantMessage
        |type Item { itemId: ItemId, `first-name`: String? }
        |type Request { item: Item }
        |type Attachment { file: Bytes, preview: Bytes?, pages: Bytes[], parts: {Bytes?}, name: String }
        |type Checksum = Bytes
        |endpoint PostItem POST Item /items/{id: ItemId} -> {
        |  200 -> Message
        |}
        """.trimMargin()

    private fun parse(): AST = object : ParseContext, NoLogger {
        override val spec = WirespecSpec
    }.parse(nonEmptyListOf(ModuleContent(FileUri(""), source))).getOrNull() ?: error("Parsing failed.")

    private val emitted = RustEmitter(PackageName("generated"), EmitShared(true))
        .applyExtensions(nonEmptyListOf(RustSerdeExtension()))
        .emit(parse(), noLogger)

    private fun file(path: String): String = emitted.single { it.file == "generated/$path.rs" }.result

    @Test
    fun `A type derives serde and renames every field to its Wirespec name`() {
        file("model/item") shouldContain
            """
            |#[derive(Debug, Clone, Default, PartialEq)]
            |#[derive(serde::Serialize, serde::Deserialize)]
            |pub struct Item {
            |    #[serde(rename = "itemId")]
            |    pub item_id: ItemId,
            |    #[serde(rename = "first-name")]
            |    pub first_name: Option<String>,
            |}
            """.trimMargin()
    }

    @Test
    fun `A refined type is written as the value it wraps`() {
        file("model/item_id") shouldContain
            """
            |#[derive(serde::Serialize, serde::Deserialize)]
            |#[serde(transparent)]
            |pub struct ItemId {
            |    pub value: String,
            |}
            """.trimMargin()
    }

    @Test
    fun `Bytes in a type are written as base64`() {
        file("model/attachment") shouldContain
            """
            |pub struct Attachment {
            |    #[serde(rename = "file")]
            |    #[serde(with = "bytes_as_base64")]
            |    pub file: Vec<u8>,
            |    #[serde(rename = "preview")]
            |    #[serde(with = "bytes_as_base64")]
            |    #[serde(default)]
            |    pub preview: Option<Vec<u8>>,
            |    #[serde(rename = "pages")]
            |    #[serde(with = "bytes_as_base64")]
            |    pub pages: Vec<Vec<u8>>,
            |    #[serde(rename = "parts")]
            |    #[serde(with = "bytes_as_base64")]
            |    pub parts: std::collections::HashMap<String, Option<Vec<u8>>>,
            |    #[serde(rename = "name")]
            |    pub name: String,
            |}
            """.trimMargin()
        file("model/checksum") shouldContain
            """
            |#[serde(transparent)]
            |pub struct Checksum {
            |    #[serde(with = "bytes_as_base64")]
            |    pub value: Vec<u8>,
            |}
            """.trimMargin()
    }

    @Test
    fun `An enum is written as its label`() {
        file("model/role").let {
            it shouldContain "impl serde::Serialize for Role {"
            it shouldContain "serializer.serialize_str(self.label())"
            it shouldContain "impl<'de> serde::Deserialize<'de> for Role {"
        }
    }

    @Test
    fun `A union is written as its member`() {
        file("model/message") shouldContain
            """
            |#[derive(serde::Serialize, serde::Deserialize)]
            |#[serde(untagged)]
            |#[derive(Debug, Clone, PartialEq)]
            |pub enum Message {
            """.trimMargin()
    }

    @Test
    fun `The structs of an endpoint are left as they are, also when a model shares their name`() {
        file("model/request") shouldContain "#[derive(serde::Serialize, serde::Deserialize)]"
        file("endpoint/post_item") shouldNotContain "serde"
    }

    @Test
    fun `The body serializers of the shared module take a serde body`() {
        file("wirespec").let {
            it shouldContain "fn serialize_body<T: serde::Serialize + 'static>(&self, t: &T, r#type: TypeId) -> Vec<u8>;"
            it shouldContain "fn deserialize_body<T: serde::de::DeserializeOwned + 'static>(&self, raw: &[u8], r#type: TypeId) -> Result<T, WirespecError>;"
            it shouldContain "pub fn write_body_param<T: serde::Serialize + 'static>("
            it shouldContain "pub fn read_body_params<T: serde::de::DeserializeOwned + 'static>("
        }
    }

    @Test
    fun `The wirespec-serde crate has the shared module the extension generates`() {
        withClue("Copy the generated wirespec.rs to crate/src/wirespec.rs") {
            File("crate/src/wirespec.rs").readText() shouldBe file("wirespec")
        }
    }

    @Test
    fun `Without the extension nothing refers to serde`() {
        RustEmitter(PackageName("generated"), EmitShared(true)).emit(parse(), noLogger)
            .forEach { it.result shouldNotContain "serde" }
    }
}
