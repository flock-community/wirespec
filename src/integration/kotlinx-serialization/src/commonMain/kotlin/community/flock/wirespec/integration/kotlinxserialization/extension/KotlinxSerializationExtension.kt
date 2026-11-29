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
import community.flock.wirespec.compiler.core.ir.File as LanguageFile
import community.flock.wirespec.compiler.core.parse.ast.Enum as EnumDefinition
import community.flock.wirespec.compiler.core.parse.ast.Type as TypeDefinition
import community.flock.wirespec.compiler.core.parse.ast.Union as UnionDefinition

/**
 * Adds kotlinx.serialization annotations to every generated model declaration:
 *
 * - records and refined types get `@Serializable` + `@SerialName("<wirespec name>")`
 * - enums get `@Serializable`
 * - unions get `@Serializable(with = <Union>Serializer::class)`, and that serializer is emitted next to the union. A
 *   plain `@Serializable` on a sealed interface writes the name of the member into a `type` property. The serializer
 *   writes a member as it is, without a property that names it, like the TypeScript emitter does. Reading takes the
 *   first member of the union that the JSON fits, so it only reads JSON.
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
        val unionNames = definitions
            .filterIsInstance<UnionDefinition>()
            .map { Name.of(it.identifier.value).pascalCase() }
            .toSet()
        val enumNames = definitions
            .filterIsInstance<EnumDefinition>()
            .map { Name.of(it.identifier.value).pascalCase() }
            .toSet()
        return ir.map { element ->
            if (element is LanguageFile) element.annotateSerializable(serialNames, refinedNames, unionNames, enumNames) else element
        }
    }

    private fun LanguageFile.annotateSerializable(
        serialNames: Map<String, String>,
        refinedNames: Set<String>,
        unionNames: Set<String>,
        enumNames: Set<String>,
    ): LanguageFile = copy(
        elements = elements.flatMap { element ->
            when {
                element is Struct && element.name.pascalCase() in serialNames ->
                    listOf(
                        serializable,
                        serialName(serialNames.getValue(element.name.pascalCase())),
                        if (element.name.pascalCase() in refinedNames) element.copy(kind = Struct.Kind.VALUE_CLASS) else element,
                    )
                element is Union && element.name.pascalCase() in unionNames ->
                    listOf(serializableWith(element.serializerName()), element, element.serializer())
                element is Enum && element.name.pascalCase() in enumNames ->
                    listOf(serializable, element)
                else ->
                    listOf(element)
            }
        },
    )

    private fun Union.serializerName(): String = "${name.pascalCase()}Serializer"

    private fun Union.memberNames(): List<String> = members.map { it.name.pascalCase() }

    private fun Union.serializer(): RawElement = name.pascalCase().let { union ->
        RawElement(
            """
            |public object ${serializerName()} : $SERIALIZATION.KSerializer<$union> {
            |    override val descriptor: $SERIALIZATION.descriptors.SerialDescriptor =
            |        $SERIALIZATION.descriptors.buildClassSerialDescriptor("$union")
            |    override fun serialize(encoder: $SERIALIZATION.encoding.Encoder, value: $union): Unit = when (value) {
            |${memberNames().joinToString("\n") { "        is $it -> encoder.encodeSerializableValue($SERIALIZATION.serializer<$it>(), value)" }}
            |    }
            |    override fun deserialize(decoder: $SERIALIZATION.encoding.Decoder): $union =
            |        (decoder as? $SERIALIZATION.json.JsonDecoder ?: throw $SERIALIZATION.SerializationException("A $union is only read from JSON"))
            |            .let { input ->
            |                input.decodeJsonElement().let { element ->
            |                    sequenceOf<$SERIALIZATION.DeserializationStrategy<$union>>(${memberNames().joinToString { "$SERIALIZATION.serializer<$it>()" }})
            |                        .firstNotNullOfOrNull { runCatching { input.json.decodeFromJsonElement(it, element) }.getOrNull() }
            |                        ?: throw $SERIALIZATION.SerializationException("No member of $union fits ${'$'}element")
            |                }
            |            }
            |}
            """.trimMargin(),
        )
    }

    private companion object {
        const val SERIALIZATION = "kotlinx.serialization"

        val serializable = RawElement("@$SERIALIZATION.Serializable")
        fun serializableWith(serializer: String) = RawElement("@$SERIALIZATION.Serializable(with = $serializer::class)")
        fun serialName(name: String) = RawElement("@$SERIALIZATION.SerialName(\"$name\")")
    }
}
