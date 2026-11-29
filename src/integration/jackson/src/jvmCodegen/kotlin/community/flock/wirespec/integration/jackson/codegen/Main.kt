package community.flock.wirespec.integration.jackson.codegen

import arrow.core.nonEmptyListOf
import community.flock.wirespec.compiler.core.ir.extension.applyExtensions
import community.flock.wirespec.compiler.test.codegen
import community.flock.wirespec.emitters.java.JavaEmitter
import community.flock.wirespec.emitters.kotlin.KotlinEmitter
import community.flock.wirespec.integration.jackson.extension.JacksonExtension

fun main(args: Array<String>) = codegen(args) {
    val models = wirespec("refined.ws", "todos.ws")
    val unions = wirespec("unions.ws")
    emit("java", models) { JavaEmitter(it) }
    emit("kotlin", models) { KotlinEmitter(it) }
    emit("java", unions) { JavaEmitter(it).applyExtensions(nonEmptyListOf(JacksonExtension())) }
    emit("kotlin", unions) { KotlinEmitter(it).applyExtensions(nonEmptyListOf(JacksonExtension())) }
}
