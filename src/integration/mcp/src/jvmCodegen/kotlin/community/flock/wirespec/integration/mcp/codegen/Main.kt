package community.flock.wirespec.integration.mcp.codegen

import arrow.core.nonEmptyListOf
import community.flock.wirespec.compiler.core.emit.FileExtension
import community.flock.wirespec.compiler.core.ir.extension.applyExtensions
import community.flock.wirespec.compiler.test.codegen
import community.flock.wirespec.emitters.kotlin.KotlinEmitter
import community.flock.wirespec.integration.mcp.extension.McpExtension

// The generated code compiles against the Wirespec of the runtime library, so the shared file is not emitted.
fun main(args: Array<String>) = codegen(args) {
    emit("kotlin", wirespec("petstore.ws")) { KotlinEmitter(it).applyExtensions(nonEmptyListOf(McpExtension(it, FileExtension.Kotlin))) }
}
