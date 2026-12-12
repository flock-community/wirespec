package community.flock.wirespec.emitters.rust

import community.flock.wirespec.compiler.core.ir.Element
import community.flock.wirespec.compiler.core.ir.IR
import community.flock.wirespec.compiler.core.ir.RawElement
import community.flock.wirespec.compiler.core.ir.Type
import community.flock.wirespec.compiler.core.ir.extension.IrExtension
import community.flock.wirespec.compiler.core.ir.transform
import community.flock.wirespec.compiler.core.parse.ast.AST

internal const val SEND = " + Send"

internal const val SYNC = " + Sync"

/**
 * Generates futures that are not `Send`: `Handler`, `Call`, an RPC `Service` and `Transportation` return
 * `impl Future<Output = ..>`, and the clients no longer ask for a `Sync` serialization or transportation. Use it for a
 * single-threaded runtime, such as wasm in the browser, or a transport that holds an `Rc`. Such a future cannot be
 * spawned on a multi-threaded runtime. Register on a [RustEmitter].
 */
public class RustLocalFuturesExtension : IrExtension {

    override fun extend(ir: IR, ast: AST): IR = ir.map { it.withLocalFutures() }

    private fun Element.withLocalFutures(): Element = transform {
        matching { type: Type.Custom -> type.copy(name = type.name.copy(parts = type.name.parts.map { it.removeSuffix(SEND) })) }
        matchingElements { raw: RawElement -> RawElement(raw.code.withoutBounds()) }
    }

    /**
     * The clients and `Transportation` are raw code in [RustEmitter], so their bounds are removed from the text, spelled
     * exactly as the emitter writes them. Other `Send` and `Sync` bounds, such as those of `AnyValue`, stay.
     */
    private fun String.withoutBounds(): String = this
        .replace("Serialization$SYNC", "Serialization")
        .replace("Transportation$SYNC", "Transportation")
        .replace(">$SEND;", ">;")
}
