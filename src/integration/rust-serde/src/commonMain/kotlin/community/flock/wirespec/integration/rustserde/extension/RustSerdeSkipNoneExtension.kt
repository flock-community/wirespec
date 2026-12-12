package community.flock.wirespec.integration.rustserde.extension

import community.flock.wirespec.compiler.core.ir.Element
import community.flock.wirespec.compiler.core.ir.Field
import community.flock.wirespec.compiler.core.ir.IR
import community.flock.wirespec.compiler.core.ir.RawElement
import community.flock.wirespec.compiler.core.ir.Struct
import community.flock.wirespec.compiler.core.ir.Type
import community.flock.wirespec.compiler.core.ir.extension.IrExtension
import community.flock.wirespec.compiler.core.parse.ast.AST
import community.flock.wirespec.compiler.core.ir.File as LanguageFile

/**
 * Leaves an optional field without a value out of the JSON that [RustSerdeExtension] writes, instead of writing it as
 * `null`, as the TypeScript emitter does. A missing field still reads as `None`.
 *
 * On the JVM, the serializer the user configures decides this, such as Jackson's `NON_NULL`. `serde_json` has no such
 * setting: only an attribute on the field can, so it is an extension of its own. Register it together with
 * [RustSerdeExtension]: without serde's derive, the attribute does not compile.
 */
public class RustSerdeSkipNoneExtension : IrExtension {

    override fun extend(ir: IR, ast: AST): IR = ir.map { element -> (element as? LanguageFile)?.takeIf { it.isModel() }?.withAbsentOptionalsLeftOut() ?: element }

    private fun LanguageFile.withAbsentOptionalsLeftOut(): LanguageFile = copy(elements = elements.map { it.withOptionalsSkipped() })

    private fun Element.withOptionalsSkipped(): Element = (this as? Struct)?.run { copy(fields = fields.flatMap { it.withSkipNone() }) } ?: this

    private fun Element.withSkipNone(): List<Element> = if (this is Field && type is Type.Nullable) listOf(SKIP_NONE, this) else listOf(this)

    private companion object {
        val SKIP_NONE: Element = RawElement("#[serde(default, skip_serializing_if = \"Option::is_none\")]")
    }
}
