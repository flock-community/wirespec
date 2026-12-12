package community.flock.wirespec.integration.rustserde.extension

import community.flock.wirespec.compiler.core.ir.Element
import community.flock.wirespec.compiler.core.ir.IR
import community.flock.wirespec.compiler.core.ir.Name
import community.flock.wirespec.compiler.core.ir.RawElement
import community.flock.wirespec.compiler.core.ir.Struct
import community.flock.wirespec.compiler.core.ir.extension.IrExtension
import community.flock.wirespec.compiler.core.ir.fieldList
import community.flock.wirespec.compiler.core.parse.ast.AST
import community.flock.wirespec.compiler.core.parse.ast.fields
import community.flock.wirespec.compiler.core.ir.File as LanguageFile
import community.flock.wirespec.compiler.core.parse.ast.Type as TypeDefinition

/**
 * Leaves an optional field without a value out of the JSON that [RustSerdeExtension] writes, instead of writing it as
 * `null`, as the TypeScript emitter does. A missing field still reads as `None`.
 *
 * On the JVM, the serializer the user configures decides this, such as Jackson's `NON_NULL`. `serde_json` has no such
 * setting: only an attribute on the field can, so it is an extension of its own. Register it together with
 * [RustSerdeExtension]: without serde's derive, the attribute does not compile.
 */
public class RustSerdeSkipNoneExtension : IrExtension {

    override fun extend(ir: IR, ast: AST): IR = ast.modules.flatMap { it.statements }
        .filterIsInstance<TypeDefinition>()
        .associateBy { Name.of(it.identifier.value).pascalCase() }
        .let { types -> ir.map { element -> (element as? LanguageFile)?.takeIf { it.isModel() }?.withAbsentOptionalsLeftOut(types) ?: element } }

    private fun LanguageFile.withAbsentOptionalsLeftOut(types: Map<String, TypeDefinition>): LanguageFile = copy(
        elements = elements.map { element -> (element as? Struct)?.let { struct -> types[struct.name.pascalCase()]?.let { struct.withOptionalsSkipped(it) } } ?: element },
    )

    // The emitter lists the fields of a struct in the order of the definition.
    private fun Struct.withOptionalsSkipped(type: TypeDefinition): Struct = fieldList()
        .zip(type.shape.fields) { field, definition -> field.takeIf { definition.reference.isNullable } }
        .filterNotNull()
        .let { optionals -> copy(fields = fields.flatMap { if (it in optionals) listOf(SKIP_NONE, it) else listOf(it) }) }

    private companion object {
        val SKIP_NONE: Element = RawElement("#[serde(default, skip_serializing_if = \"Option::is_none\")]")
    }
}
