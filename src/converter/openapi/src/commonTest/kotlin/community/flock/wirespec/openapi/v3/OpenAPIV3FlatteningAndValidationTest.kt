package community.flock.wirespec.openapi.v3

import community.flock.kotlinx.openapi.bindings.OpenAPIV3
import community.flock.wirespec.compiler.core.FileUri
import community.flock.wirespec.compiler.core.ModuleContent
import community.flock.wirespec.compiler.core.parse.ast.Definition
import community.flock.wirespec.compiler.core.parse.ast.DefinitionIdentifier
import community.flock.wirespec.compiler.core.parse.ast.Reference
import community.flock.wirespec.compiler.core.parse.ast.Reference.Custom
import community.flock.wirespec.compiler.core.parse.ast.Type
import community.flock.wirespec.compiler.core.parse.ast.Union
import community.flock.wirespec.compiler.core.parse.ast.fields
import community.flock.wirespec.openapi.v3.OpenAPIV3Parser.parse
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString
import kotlin.test.Test

class OpenAPIV3FlatteningAndValidationTest {

    private fun schemaDocument(schemas: String) = """
        |{
        |  "openapi": "3.0.0",
        |  "info": { "title": "Test API", "version": "1.0.0" },
        |  "paths": {},
        |  "components": { "schemas": $schemas }
        |}
    """.trimMargin()

    private fun parseDefinitions(json: String): List<Definition> = OpenAPIV3Parser.parse(ModuleContent(FileUri("test.json"), json), false)
        .modules.head.statements

    @Test
    fun oneOfMembersExtendUnion() {
        val path = Path("src/commonTest/resources/v3/oneof.json")
        val json = SystemFileSystem.source(path).buffered().readString()

        val openApi = OpenAPIV3.decodeFromString(json)
        val ast = openApi.parse().shouldNotBeNull()

        val union = ast
            .first { it.identifier == DefinitionIdentifier("OneofGET200ResponseBody") }
            .shouldBeInstanceOf<Union>()

        val unionMembers = union.entries
            .filterIsInstance<Custom>()
            .map { DefinitionIdentifier(it.value) }
            .toSet()

        val memberTypes = ast
            .filterIsInstance<Type>()
            .filter { it.identifier in unionMembers }

        memberTypes.size shouldBe unionMembers.size
        memberTypes.forEach {
            it.extends shouldContain Custom("OneofGET200ResponseBody", isNullable = false)
        }
    }

    @Test
    fun recursiveAdditionalPropertiesRefIsFlattenedOnce() {
        val json = schemaDocument(
            """
            {
              "DecisionTree": {
                "type": "object",
                "properties": {
                  "value": { "type": "string" },
                  "children": {
                    "type": "object",
                    "additionalProperties": { "${'$'}ref": "#/components/schemas/DecisionTree" }
                  }
                }
              }
            }
            """.trimIndent(),
        )

        val definitions = parseDefinitions(json)

        val decisionTree = definitions.find { it.identifier.value == "DecisionTree" }.shouldBeInstanceOf<Type>()
        decisionTree.shape.fields.find { it.identifier.value == "children" }?.reference shouldBe
            Reference.Dict(
                reference = Custom(value = "DecisionTree", isNullable = false),
                isNullable = true,
            )
        definitions.map { it.identifier.value } shouldBe listOf("DecisionTree")
    }

    @Test
    fun additionalPropertiesRefDoesNotDuplicateReferencedSchema() {
        val json = schemaDocument(
            """
            {
              "Person": {
                "type": "object",
                "properties": {
                  "addresses": {
                    "type": "object",
                    "additionalProperties": { "${'$'}ref": "#/components/schemas/Address" }
                  }
                }
              },
              "Address": {
                "type": "object",
                "properties": {
                  "street": { "type": "string" }
                }
              }
            }
            """.trimIndent(),
        )

        val identifiers = parseDefinitions(json).map { it.identifier.value }

        identifiers shouldBe listOf("Person", "Address")
        identifiers shouldNotContain "PersonAddresses"
    }

    @Test
    fun generatedTypeNameCollidingWithSchemaIsRejected() {
        val json = schemaDocument(
            """
            {
              "Pet": {
                "type": "object",
                "properties": {
                  "owner": {
                    "type": "object",
                    "properties": { "name": { "type": "string" } }
                  }
                }
              },
              "PetOwner": {
                "type": "object",
                "properties": { "id": { "type": "integer" } }
              }
            }
            """.trimIndent(),
        )

        shouldThrow<IllegalStateException> { parseDefinitions(json) }
    }
}
