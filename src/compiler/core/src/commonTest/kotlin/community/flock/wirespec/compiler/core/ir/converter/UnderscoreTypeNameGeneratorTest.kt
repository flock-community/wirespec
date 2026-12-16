package community.flock.wirespec.compiler.core.ir.converter

import community.flock.wirespec.compiler.core.ir.Element
import community.flock.wirespec.compiler.core.ir.generator.Generator
import community.flock.wirespec.compiler.core.ir.generator.JavaGenerator
import community.flock.wirespec.compiler.core.ir.generator.KotlinGenerator
import community.flock.wirespec.compiler.core.ir.generator.PythonGenerator
import community.flock.wirespec.compiler.core.ir.generator.RustGenerator
import community.flock.wirespec.compiler.core.ir.generator.ScalaGenerator
import community.flock.wirespec.compiler.core.ir.generator.TypeScriptGenerator
import community.flock.wirespec.compiler.core.parse.ast.DefinitionIdentifier
import community.flock.wirespec.compiler.core.parse.ast.Enum
import community.flock.wirespec.compiler.core.parse.ast.Field
import community.flock.wirespec.compiler.core.parse.ast.FieldIdentifier
import community.flock.wirespec.compiler.core.parse.ast.Reference
import community.flock.wirespec.compiler.core.parse.ast.Shape
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import community.flock.wirespec.compiler.core.parse.ast.Type as TypeWirespec

class UnderscoreTypeNameGeneratorTest {

    // Wirespec's `typeIdentifier` token rule (`^\b[A-Z][a-zA-Z0-9_]*\b`) allows
    // underscores, and OpenAPI HAL specs routinely produce them: a `_embedded`
    // field on `ProposalNow` becomes a synthetic nested type named
    // `ProposalNow_embedded`.
    //
    // Every emitter renders a type *definition* (struct/class) and its
    // *Generator* object via `pascalCase()`, which drops the separator —
    // yielding `ProposalNowEmbedded` / `ProposalNowEmbeddedGenerator`.
    // So every *reference* must agree, or the generated code names something that
    // was never declared. This regression guards that invariant across all
    // language generators (each renders `Type.Custom` via `Name.referenceName()`,
    // and the shared converter normalises the cross-`*Generator` receiver).
    private val generators: List<Pair<String, Generator>> = listOf(
        "Kotlin" to KotlinGenerator,
        "Java" to JavaGenerator,
        "Scala" to ScalaGenerator,
        "Rust" to RustGenerator,
        "Python" to PythonGenerator,
        "TypeScript" to TypeScriptGenerator,
    )

    private fun typeDef(name: String, shape: List<Field>) = TypeWirespec(
        comment = null,
        annotations = emptyList(),
        identifier = DefinitionIdentifier(name),
        shape = Shape(shape),
        extends = emptyList(),
    )

    @Test
    fun underscoreBearingReferencesArePascalCasedInEveryGenerator() {
        val parent = typeDef(
            "ProposalNow",
            listOf(
                Field(
                    emptyList(),
                    FieldIdentifier("_embedded"),
                    Reference.Custom("ProposalNow_embedded", true),
                ),
            ),
        )
        val nested = typeDef(
            "ProposalNow_embedded",
            listOf(
                Field(
                    emptyList(),
                    FieldIdentifier("name"),
                    Reference.Primitive(Reference.Primitive.Type.String(null), false),
                ),
            ),
        )

        for ((lang, generator) in generators) {
            val parentCode = generator.generate(parent.convertToGenerator() as Element)
            val nestedCode = generator.generate(nested.convertToGenerator() as Element)

            // The pascal-cased name that matches the emitted definitions.
            assertTrue(
                parentCode.contains("ProposalNowEmbedded"),
                "$lang: expected pascal-cased reference, got:\n$parentCode",
            )
            // The broken, underscore-preserving forms must never appear — neither
            // the type reference nor the downstream `*Generator` receiver.
            assertFalse(
                parentCode.contains("ProposalNow_embedded"),
                "$lang: underscore leaked into a reference:\n$parentCode",
            )
            assertFalse(
                nestedCode.contains("ProposalNow_embedded"),
                "$lang: underscore leaked into the nested generator:\n$nestedCode",
            )
        }
    }

    @Test
    fun enumValueOfReceiverMatchesPascalCasedTypeName() {
        val enum = Enum(
            comment = null,
            annotations = emptyList(),
            identifier = DefinitionIdentifier("Limit_hostResourceResourceType"),
            entries = setOf("account-deposit", "account-loan"),
        )
        val java = JavaGenerator.generate(enum.convertToGenerator() as Element)
        assertTrue(java.contains("LimitHostResourceResourceType.valueOf("), java)
        assertFalse(java.contains("Limit_hostResourceResourceType"), java)
    }

    @Test
    fun underscoreFieldNameItselfIsPreserved() {
        // The fix must NOT over-sanitise: the JSON field name `_embedded` keeps
        // its leading underscore (only the *type* name is normalised).
        val parent = typeDef(
            "ProposalNow",
            listOf(
                Field(
                    emptyList(),
                    FieldIdentifier("_embedded"),
                    Reference.Custom("ProposalNow_embedded", true),
                ),
            ),
        )
        val kotlin = KotlinGenerator.generate(parent.convertToGenerator() as Element)
        assertTrue(kotlin.contains("_embedded = generator.generate"), kotlin)
        assertTrue(kotlin.contains("listOf<String>(\"_embedded\")"), kotlin)
    }
}
