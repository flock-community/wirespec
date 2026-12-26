package community.flock.wirespec.emitters.python

import arrow.core.NonEmptyList
import arrow.core.toNonEmptyListOrNull
import community.flock.wirespec.compiler.core.emit.DEFAULT_GENERATED_PACKAGE_STRING
import community.flock.wirespec.compiler.core.emit.EmitShared
import community.flock.wirespec.compiler.core.emit.FileExtension
import community.flock.wirespec.compiler.core.emit.Keywords
import community.flock.wirespec.compiler.core.emit.LanguageEmitter.Companion.firstToUpper
import community.flock.wirespec.compiler.core.emit.PackageName
import community.flock.wirespec.compiler.core.emit.importReferences
import community.flock.wirespec.compiler.core.emit.plus
import community.flock.wirespec.compiler.core.parse.ast.Channel
import community.flock.wirespec.compiler.core.parse.ast.Definition
import community.flock.wirespec.compiler.core.parse.ast.Endpoint
import community.flock.wirespec.compiler.core.parse.ast.Enum
import community.flock.wirespec.compiler.core.parse.ast.FieldIdentifier
import community.flock.wirespec.compiler.core.parse.ast.Identifier
import community.flock.wirespec.compiler.core.parse.ast.Model
import community.flock.wirespec.compiler.core.parse.ast.Module
import community.flock.wirespec.compiler.core.parse.ast.Reference
import community.flock.wirespec.compiler.core.parse.ast.Refined
import community.flock.wirespec.compiler.core.parse.ast.Rpc
import community.flock.wirespec.compiler.core.parse.ast.Type
import community.flock.wirespec.compiler.core.parse.ast.Union
import community.flock.wirespec.compiler.utils.Logger
import community.flock.wirespec.compiler.core.ir.converter.convert
import community.flock.wirespec.compiler.core.ir.converter.convertToGenerator
import community.flock.wirespec.compiler.core.ir.ConstructorStatement
import community.flock.wirespec.compiler.core.ir.Element
import community.flock.wirespec.compiler.core.ir.File
import community.flock.wirespec.compiler.core.ir.Name
import community.flock.wirespec.compiler.core.ir.RawExpression
import community.flock.wirespec.compiler.core.ir.Type as LanguageType
import community.flock.wirespec.compiler.core.ir.VariableReference
import community.flock.wirespec.compiler.core.ir.collectCustomTypeNames
import community.flock.wirespec.compiler.core.ir.import
import community.flock.wirespec.compiler.core.ir.raw
import community.flock.wirespec.compiler.core.ir.transform
import community.flock.wirespec.compiler.core.ir.transformChildren
import community.flock.wirespec.compiler.core.ir.emit.IrEmitter
import community.flock.wirespec.compiler.core.ir.emit.placeInModule
import community.flock.wirespec.compiler.core.ir.emit.prependImports
import community.flock.wirespec.compiler.core.ir.generator.Generator
import community.flock.wirespec.compiler.core.ir.generator.PythonGenerator
import community.flock.wirespec.compiler.core.ir.transformer.SanitizationConfig
import community.flock.wirespec.compiler.core.ir.transformer.sanitizeEnumEntries
import community.flock.wirespec.compiler.core.ir.transformer.sanitizeFieldName
import community.flock.wirespec.compiler.core.ir.transformer.sanitizeNames
import community.flock.wirespec.compiler.core.ir.transformer.sanitizeParameterName
import community.flock.wirespec.compiler.core.ir.transformer.sortKey

public open class PythonEmitter(
    private val packageName: PackageName = PackageName(DEFAULT_GENERATED_PACKAGE_STRING),
    private val emitShared: EmitShared = EmitShared()
) : IrEmitter {

    override val generator: Generator = PythonGenerator

    override val extension: FileExtension = FileExtension.Python

    private val sanitizationConfig: SanitizationConfig by lazy {
        SanitizationConfig(
            reservedKeywords = reservedKeywords,
            escapeKeyword = { "_$it" },
            fieldNameCase = { name ->
                val sanitized = if (name.parts.size > 1) name.camelCase() else name.value()
                Name(listOf(sanitized))
            },
            parameterNameCase = { name -> Name(listOf(name.camelCase())) },
            sanitizeSymbol = { it.sanitizeFirstIsDigit() },
            extraStatementTransforms = { stmt, tr ->
                when (stmt) {
                    is ConstructorStatement -> ConstructorStatement(
                        type = tr.transformType(stmt.type),
                        namedArguments = stmt.namedArguments
                            .map { (k, v) -> sanitizationConfig.sanitizeFieldName(k) to tr.transformExpression(v) }
                            .toMap(),
                    )

                    is VariableReference -> VariableReference(sanitizationConfig.sanitizeParameterName(stmt.name))

                    else -> stmt.transformChildren(tr)
                }
            },
        )
    }

    /**
     * In an endpoint, a request and a response have an `__init__`, which takes parameters. Every other class is a dataclass,
     * whose arguments are its fields: those keep a capital, as in `Authorization`.
     */
    private val endpointSanitizationConfig: SanitizationConfig by lazy {
        sanitizationConfig.copy(
            extraStatementTransforms = { stmt, tr ->
                when {
                    stmt is ConstructorStatement && stmt.type.isRequestOrResponse() -> ConstructorStatement(
                        type = tr.transformType(stmt.type),
                        namedArguments = stmt.namedArguments
                            .map { (k, v) -> sanitizationConfig.sanitizeParameterName(k) to tr.transformExpression(v) }
                            .toMap(),
                    )

                    else -> sanitizationConfig.extraStatementTransforms?.invoke(stmt, tr) ?: stmt.transformChildren(tr)
                }
            },
        )
    }

    private fun LanguageType.isRequestOrResponse() = this is LanguageType.Custom && requestOrResponse.matches(name.value().substringAfterLast('.'))

    private val requestOrResponse = Regex("Request|Response\\d+")

    private val sharedSource = """
        |from __future__ import annotations
        |
        |import enum
        |from abc import ABC, abstractmethod
        |from dataclasses import dataclass
        |from typing import Any, Callable, Generic, Optional, Type, TypeVar
        |
        |T = TypeVar('T')
        |V = TypeVar('V')
        |
        |
        |def _raise(msg: str) -> Any:
        |    raise Exception(msg)
        |
        |
    """.trimMargin()

    override fun emitShared(): File? {
        val source = PackageName("shared").convert().replaceReflectInNonGenericStructFields()
        return if (emitShared.value) {
            File(
                Name.of(packageName.toDir() + "wirespec"),
                listOf(raw(sharedSource + PythonGenerator.generate(source))),
            )
        } else {
            null
        }
    }

    override fun emit(module: Module, logger: Logger): NonEmptyList<File> {
        val statements = module.statements.sortedBy { it.sortKey() }.toNonEmptyListOrNull()!!
        val emitted = super.emit(module.copy(statements = statements), logger)

        fun emitInitImport(def: Definition) = import(".${def.identifier.sanitize()}", def.identifier.sanitize())
        val hasEndpoints = module.statements.any { it is Endpoint }

        val init = File(
            Name.of(packageName.toDir() + "__init__"),
            buildList {
                add(import(".", "model"))
                add(import(".", "endpoint"))
                if (hasEndpoints) add(import(".", "client"))
                add(import(".", "wirespec"))
            }
        )
        val initEndpoint = File(
            Name.of(packageName.toDir() + "endpoint/" + "__init__"),
            module.statements.filterIsInstance<Endpoint>().map(::emitInitImport)
        )
        val initModel = File(
            Name.of(packageName.toDir() + "model/" + "__init__"),
            module.statements.filterIsInstance<Model>().map(::emitInitImport)
        )
        val initClient = if (hasEndpoints) listOf(
            File(Name.of(packageName.toDir() + "client/" + "__init__"), emptyList())
        ) else emptyList()
        val parentInits = packageName.value.split(".")
            .dropLast(1)
            .runningFold("") { acc, segment -> if (acc.isEmpty()) segment else "$acc/$segment" }
            .drop(1)
            .map { File(Name.of("$it/__init__"), emptyList()) }

        return if (emitShared.value)
            emitted + init + initEndpoint + initModel + initClient + parentInits
        else
            emitted + init + parentInits
    }

    override fun emit(definition: Definition, module: Module, logger: Logger): File {
        val file = super.emit(definition, module, logger)
        return file
            .prependImports(buildImports("..wirespec"))
            .placeInModule(packageName = packageName, definition = definition)
    }

    override fun emitGenerator(definition: Definition, module: Module): File? {
        val generatorFile = when (definition) {
            is Type -> definition.convertToGenerator(module)
            is Enum -> definition.convertToGenerator()
            is Refined -> definition.convertToGenerator()
            is Union -> definition.convertToGenerator()
            else -> return null
        }
        val sanitized = generatorFile.sanitizeNames(sanitizationConfig)
        val generatorOwnName = "${definition.identifier.value}Generator"
        val customNames = sanitized.collectCustomTypeNames()
            .asSequence()
            .filterNot { it.startsWith("Wirespec.") || it == "Wirespec" }
            .filterNot { it == generatorOwnName }
            .map { it.substringBefore('<') }
            .distinct()
            .toList()
        val generatorRefs = mutableSetOf<String>()
        sanitized.transform {
            expression { expr, t ->
                if (expr is RawExpression && expr.code.endsWith("Generator") && expr.code != generatorOwnName) {
                    generatorRefs.add(expr.code)
                }
                expr.transformChildren(t)
            }
        }
        val generatorImports = (customNames.filter { it.endsWith("Generator") } + generatorRefs)
            .distinct()
            .map { import(".$it", it) }
        val modelImports = customNames
            .filterNot { it.endsWith("Generator") }
            .map { import("..model.$it", it) }
        return sanitized
            .prependImports(buildImports("..wirespec") + modelImports + generatorImports)
            .placeInModule(packageName = packageName, subPackage = "generator")
    }

    override fun emit(type: Type, module: Module): File {
        val typeImports = (type.importReferences() + type.extends.filterIsInstance<Reference.Custom>()).distinctBy { it.value }
            .map { import(".${it.value}", it.value) }
        return type.convert()
            .sanitizeNames(sanitizationConfig)
            .prependImports(typeImports.takeIf { it.isNotEmpty() })
    }

    override fun emit(enum: Enum, module: Module): File = enum
        .convert()
        .sanitizeEnumEntries(sanitizeEntry = { it.sanitizeEnum().sanitizeKeywords() })
        .sanitizeNames(sanitizationConfig)

    override fun emit(union: Union): File =
        union.convert()
            .sanitizeNames(sanitizationConfig)

    override fun emit(refined: Refined): File = refined
        .convert()
        .replaceRefinedFunctions(refined)
        .sanitizeNames(sanitizationConfig)

    override fun emit(endpoint: Endpoint): File {
        val endpointImports = endpoint.importReferences().distinctBy { it.value }
            .map { import("..model.${it.value}", it.value) }
        return endpoint.convert()
            .splitEndpointStructsToModuleLevel()
            .let { it.copy(elements = endpointImports + it.elements) }
            .snakeCaseHandlerAndCallMethods()
            .sanitizeNames(endpointSanitizationConfig)
    }

    override fun emit(channel: Channel): File =
        channel.convert()
            .sanitizeNames(sanitizationConfig)

    override fun emit(rpc: Rpc): File {
        val rpcImports = rpc.importReferences().distinctBy { it.value }
            .map { import("..model.${it.value}", it.value) }
        return rpc.convert()
            .let { it.copy(elements = rpcImports + it.elements) }
            .sanitizeNames(sanitizationConfig)
    }

    override fun emitEndpointClient(endpoint: Endpoint): File {
        val modelImports = endpoint.importReferences().distinctBy { it.value }
            .map { import("..model.${it.value}", it.value) }
        val endpointImport = import("..endpoint.${endpoint.identifier.value}", "*")
        val endpointName = endpoint.identifier.value

        val file = super.emitEndpointClient(endpoint)
            .sanitizeNames(endpointSanitizationConfig)
            .addSelfReceiverToClientFields()
            .snakeCaseClientFunctions()
            .flattenEndpointTypeRefs(endpointName)

        val subPackageName = packageName + "client"
        return File(
            name = Name.of(subPackageName.toDir() + file.name.pascalCase()),
            elements = buildImports("..wirespec") +
                    modelImports +
                    listOf(endpointImport) +
                    file.elements
        )
    }

    override fun emitClient(endpoints: List<Endpoint>, logger: Logger): File {
        val modelImports = endpoints.flatMap { it.importReferences() }.distinctBy { it.value }
            .map { import(".model.${it.value}", it.value) }
        val endpointImports = endpoints.map { import(".endpoint.${it.identifier.value}", "*") }
        val clientImports =
            endpoints.map { import(".client.${it.identifier.value}Client", "${it.identifier.value}Client") }
        val allImports = modelImports + endpointImports + clientImports
        val endpointNames = endpoints.map { it.identifier.value }

        val file = super.emitClient(endpoints, logger)
            .sanitizeNames(endpointSanitizationConfig)
            .addSelfReceiverToClientFields()
            .snakeCaseClientFunctions()
            .let { f -> endpointNames.fold(f) { acc, name -> acc.flattenEndpointTypeRefs(name) } }

        return File(
            name = Name.of(packageName.toDir() + file.name.pascalCase()),
            elements = buildImports(".wirespec") +
                    allImports +
                    file.elements
        )
    }

    private fun Identifier.sanitize(): String = value
        .split(".", " ")
        .mapIndexed { index, s -> if (index > 0) s.firstToUpper() else s }
        .joinToString("")
        .filter { it.isLetterOrDigit() || it == '_' }
        .sanitizeFirstIsDigit()
        .let { if (this is FieldIdentifier) it.sanitizeKeywords() else it }

    private fun String.sanitizeFirstIsDigit() = if (firstOrNull()?.isDigit() == true) "_$this" else this

    private fun String.sanitizeKeywords() = if (this in reservedKeywords) "_$this" else this

    private fun String.sanitizeEnum() = split("-", ", ", ".", " ", "//").joinToString("_")
        .sanitizeFirstIsDigit()

    private fun buildImports(wirespecPath: String): List<Element> = listOf(
        import("__future__", "annotations"),
        import("", "re"),
        import("abc", "ABC"),
        import("abc", "abstractmethod"),
        import("dataclasses", "dataclass"),
        import("typing", "Any"),
        import("typing", "Generic"),
        import("typing", "List"),
        import("typing", "Optional"),
        import("", "enum"),
        import(wirespecPath, "T"),
        import(wirespecPath, "Wirespec"),
        import(wirespecPath, "_raise"),
    )

    public companion object : Keywords by PythonGenerator

}
