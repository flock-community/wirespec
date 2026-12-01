package community.flock.wirespec.integration.kotlinxserialization.extension

import community.flock.wirespec.compiler.core.ir.Enum
import community.flock.wirespec.compiler.core.ir.IR
import community.flock.wirespec.compiler.core.ir.Name
import community.flock.wirespec.compiler.core.ir.RawElement
import community.flock.wirespec.compiler.core.ir.Struct
import community.flock.wirespec.compiler.core.ir.Union
import community.flock.wirespec.compiler.core.ir.extension.IrExtension
import community.flock.wirespec.compiler.core.parse.ast.AST
import community.flock.wirespec.compiler.core.parse.ast.Refined
import community.flock.wirespec.compiler.core.parse.ast.fields
import community.flock.wirespec.compiler.core.ir.File as LanguageFile
import community.flock.wirespec.compiler.core.parse.ast.Enum as EnumDefinition
import community.flock.wirespec.compiler.core.parse.ast.Type as TypeDefinition
import community.flock.wirespec.compiler.core.parse.ast.Union as UnionDefinition

/**
 * Adds kotlinx.serialization annotations to every generated model declaration:
 *
 * - records and refined types get `@Serializable` + `@SerialName("<wirespec name>")`
 * - enums get `@Serializable`
 * - unions get `@Serializable(with = <Union>Serializer::class)`, and that serializer is emitted next to the union. It
 *   is a `JsonContentPolymorphicSerializer`: kotlinx.serialization writes a member as it is, without a class
 *   discriminator, and reads the first member of the union whose required fields the JSON has.
 *
 * Refined types are emitted as `@JvmInline value class`, which kotlinx.serialization
 * flattens to the wrapped primitive: `{"id":"42"}` instead of `{"id":{"value":"42"}}`.
 *
 * The annotations are emitted fully qualified, so generated code needs only the
 * kotlinx-serialization runtime on its classpath — no imports are added and the
 * IR stays language-neutral.
 *
 * Only the top-level model declarations of each [LanguageFile] are annotated;
 * endpoint-internal structs live nested inside their endpoint `Namespace` and are
 * left untouched. Register on a Kotlin
 * [community.flock.wirespec.compiler.core.ir.emit.IrEmitter] built with `EmitShared(false)`, so
 * the runtime classes come from the wirespec-jvm dependency rather than being
 * re-emitted as source.
 */
public class KotlinxSerializationExtension : IrExtension {

    override fun extend(ir: IR, ast: AST): IR {
        val definitions = ast.modules.toList().flatMap { it.statements }
        val serialNames = definitions
            .filter { it is TypeDefinition || it is Refined }
            .associate { Name.of(it.identifier.value).pascalCase() to it.identifier.value }
        val refinedNames = definitions
            .filterIsInstance<Refined>()
            .map { Name.of(it.identifier.value).pascalCase() }
            .toSet()
        val enumNames = definitions
            .filterIsInstance<EnumDefinition>()
            .map { Name.of(it.identifier.value).pascalCase() }
            .toSet()
        val requiredFields = definitions
            .filterIsInstance<TypeDefinition>()
            .associate { Name.of(it.identifier.value).pascalCase() to it.requiredFields() }
        val unionSerializers = definitions
            .filterIsInstance<UnionDefinition>()
            .associate { Name.of(it.identifier.value).pascalCase() to it.serializer(requiredFields) }
        return ir.map { element ->
            if (element is LanguageFile) element.annotateSerializable(serialNames, refinedNames, enumNames, unionSerializers) else element
        }
    }

    private fun LanguageFile.annotateSerializable(
        serialNames: Map<String, String>,
        refinedNames: Set<String>,
        enumNames: Set<String>,
        unionSerializers: Map<String, RawElement>,
    ): LanguageFile = copy(
        elements = elements.flatMap { element ->
            when {
                element is Struct && element.name.pascalCase() in serialNames ->
                    listOf(
                        serializable,
                        serialName(serialNames.getValue(element.name.pascalCase())),
                        if (element.name.pascalCase() in refinedNames) element.copy(kind = Struct.Kind.VALUE_CLASS) else element,
                    )
                element is Enum && element.name.pascalCase() in enumNames ->
                    listOf(serializable, element)
                element is Union && element.name.pascalCase() in unionSerializers ->
                    listOf(serializableWith("${element.name.pascalCase()}Serializer"), element, unionSerializers.getValue(element.name.pascalCase()))
                else ->
                    listOf(element)
            }
        },
    )

    /** The fields JSON must have to be this type: a nullable field and a field with a default may be missing. */
    private fun TypeDefinition.requiredFields(): List<String> = shape.fields
        .filter { !it.reference.isNullable && it.defaultValue == null }
        .map { it.identifier.value }

    private fun UnionDefinition.serializer(requiredFields: Map<String, List<String>>): RawElement = Name.of(identifier.value).pascalCase().let { union ->
        RawElement(
            """
            |public object ${union}Serializer : $JSON.JsonContentPolymorphicSerializer<$union>($union::class) {
            |    override fun selectDeserializer(element: $JSON.JsonElement): $SERIALIZATION.DeserializationStrategy<$union> =
            |        (element as? $JSON.JsonObject)?.keys.orEmpty().let { keys ->
            |            when {
            |${entries.map { Name.of(it.value).pascalCase() }.joinToString("\n") { "                ${requiredFields[it].orEmpty().fitsIn()} -> $it.serializer()" }}
            |                else -> throw $SERIALIZATION.SerializationException("No member of $union fits ${'$'}element")
            |            }
            |        }
            |}
            """.trimMargin(),
        )
    }

    private fun List<String>.fitsIn(): String = "keys.containsAll(listOf<String>(${joinToString { "\"$it\"" }}))"

    private companion object {
        const val SERIALIZATION = "kotlinx.serialization"
        const val JSON = "$SERIALIZATION.json"

        val serializable = RawElement("@$SERIALIZATION.Serializable")
        fun serializableWith(serializer: String) = RawElement("@$SERIALIZATION.Serializable(with = $serializer::class)")
        fun serialName(name: String) = RawElement("@$SERIALIZATION.SerialName(\"$name\")")
    }
}
