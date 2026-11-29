package community.flock.wirespec.integration.jackson.extension

import community.flock.wirespec.compiler.core.ir.Field
import community.flock.wirespec.compiler.core.ir.IR
import community.flock.wirespec.compiler.core.ir.Name
import community.flock.wirespec.compiler.core.ir.RawElement
import community.flock.wirespec.compiler.core.ir.Struct
import community.flock.wirespec.compiler.core.ir.Union
import community.flock.wirespec.compiler.core.ir.extension.IrExtension
import community.flock.wirespec.compiler.core.parse.ast.AST
import community.flock.wirespec.compiler.core.ir.File as LanguageFile
import community.flock.wirespec.compiler.core.parse.ast.Type as TypeDefinition

/**
 * Adds Jackson annotations to every generated model declaration so the emitted
 * classes (de)serialize correctly without registering a custom Jackson module:
 *
 * - record fields get `@JsonProperty("<wirespec name>")`, preserving the original
 *   field name even when the emitter has to sanitize a reserved keyword.
 * - unions get `@JsonTypeInfo(use = DEDUCTION)`: a member is written as it is, without a
 *   property that names it, like the TypeScript emitter does. Reading takes the member
 *   whose fields the JSON has. Subtypes are resolved from the sealed hierarchy that both
 *   the Java (`permits`) and Kotlin (`sealed interface`) emitters generate.
 *
 * The annotations are emitted fully qualified against `com.fasterxml.jackson.annotation`
 * (shared by Jackson 2 and 3) and use only syntax that is valid in **both** Java and
 * Kotlin, so the same extension instance can be registered on either emitter. Field
 * annotations are injected as [RawElement]s directly in front of the [Field] they
 * annotate; the generators render any raw element that precedes a field as that field's
 * annotation. No imports are added and the IR stays language-neutral.
 *
 * Only the top-level model declarations of each [LanguageFile] are annotated;
 * endpoint-internal structs live nested inside their endpoint `Namespace` and are
 * left untouched. Register on a Java or Kotlin
 * [community.flock.wirespec.compiler.core.ir.emit.IrEmitter] built with `EmitShared(false)`, so the
 * runtime classes come from the wirespec-jvm dependency rather than being re-emitted as
 * source.
 */
public class JacksonExtension : IrExtension {

    override fun extend(ir: IR, ast: AST): IR {
        val recordNames = ast.modules.asSequence()
            .flatMap { it.statements }
            .filterIsInstance<TypeDefinition>()
            .map { it.identifier.value }
            .map(Name::of)
            .map { it.pascalCase() }
            .toSet()
        return ir.map { (it as? LanguageFile)?.annotate(recordNames) ?: it }
    }

    private fun LanguageFile.annotate(recordNames: Set<String>): LanguageFile = copy(
        elements = elements.flatMap { element ->
            when (element) {
                is Union -> listOf(jsonTypeInfo, element)
                is Struct -> listOf(if (element.name.pascalCase() in recordNames) element.annotateFields() else element)
                else -> listOf(element)
            }
        },
    )

    private fun Struct.annotateFields(): Struct = copy(
        fields = fields.flatMap { element ->
            if (element is Field) listOf(jsonProperty(element.name.value()), element) else listOf(element)
        },
    )

    private companion object {
        private const val ANNOTATION = "com.fasterxml.jackson.annotation"

        fun jsonProperty(name: String) = RawElement("@$ANNOTATION.JsonProperty(\"$name\")")

        val jsonTypeInfo = RawElement("@$ANNOTATION.JsonTypeInfo(use = $ANNOTATION.JsonTypeInfo.Id.DEDUCTION)\n")
    }
}
