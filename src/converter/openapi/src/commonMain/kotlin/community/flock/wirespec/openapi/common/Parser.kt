package community.flock.wirespec.openapi.common

import arrow.core.nonEmptyListOf
import community.flock.kotlinx.openapi.bindings.OpenAPIModel
import community.flock.kotlinx.openapi.bindings.OpenAPIV20Reference
import community.flock.kotlinx.openapi.bindings.Operation
import community.flock.kotlinx.openapi.bindings.Path
import community.flock.kotlinx.openapi.bindings.PathItem
import community.flock.kotlinx.openapi.bindings.ResponseOrReference
import community.flock.kotlinx.openapi.bindings.StatusCode
import community.flock.wirespec.compiler.core.ModuleContent
import community.flock.wirespec.compiler.core.emit.LanguageEmitter.Companion.firstToUpper
import community.flock.wirespec.compiler.core.parse.ParseOptions
import community.flock.wirespec.compiler.core.parse.ast.AST
import community.flock.wirespec.compiler.core.parse.ast.Annotation
import community.flock.wirespec.compiler.core.parse.ast.Definition
import community.flock.wirespec.compiler.core.parse.ast.Endpoint
import community.flock.wirespec.compiler.core.parse.ast.Module
import community.flock.wirespec.compiler.core.parse.ast.Reference
import community.flock.wirespec.compiler.core.parse.ast.SpecAnnotation
import community.flock.wirespec.compiler.core.parse.ast.Statements
import community.flock.wirespec.compiler.core.parse.ast.StringFormat
import community.flock.wirespec.compiler.core.validate.Validator
import community.flock.wirespec.converter.common.withValidEnumDefaults
import kotlinx.serialization.json.Json
import community.flock.kotlinx.openapi.bindings.Reference as OpenAPIReference

internal fun jsonDefault(strict: Boolean) = Json {
    prettyPrint = true
    ignoreUnknownKeys = !strict
}

/** [openApiParser] reads the definitions of a document and its metadata, which become `@spec:` annotations. */
internal fun parseOpenApi(moduleContent: ModuleContent, openApiParser: (String) -> Pair<Statements, List<Annotation>>): AST = openApiParser(moduleContent.content).let { (statements, spec) ->
    AST(
        modules = nonEmptyListOf(
            Module(
                fileUri = moduleContent.fileUri,
                statements = statements.map { it.withValidEnumDefaults(statements) },
                annotations = emptyList(),
            ),
        ),
        annotations = spec.map { SpecAnnotation(moduleContent.fileUri, it) },
    )
}.let { ast ->
    Validator.validate(ParseOptions(), ast).fold(
        { errors -> error(errors.joinToString("; ") { it.message }) },
        { it },
    )
}

internal fun PathItem.toOperationList() = Endpoint.Method.entries
    .associateWith {
        when (it) {
            Endpoint.Method.GET -> get
            Endpoint.Method.POST -> post
            Endpoint.Method.PUT -> put
            Endpoint.Method.DELETE -> delete
            Endpoint.Method.OPTIONS -> options
            Endpoint.Method.HEAD -> head
            Endpoint.Method.PATCH -> patch
            Endpoint.Method.TRACE -> trace
        }
    }
    .filterNotNullValues()

internal fun String.isParam() = startsWith('{') && endsWith('}')

internal fun OpenAPIModel.flatMapRequests(f: FlattenRequest.() -> List<Definition>) = paths.orEmpty()
    .flatMap { (path, pathItem) ->
        pathItem.toOperationList()
            .map { (method, operation) ->
                FlattenRequest(path = path, pathItem = pathItem, method = method, operation = operation)
            }
    }
    .flatMap(f)

internal data class FlattenRequest(
    val path: Path,
    val pathItem: PathItem,
    val method: Endpoint.Method,
    val operation: Operation,
)

internal fun OpenAPIModel.flatMapResponses(f: FlattenResponse.() -> List<Definition>) = paths.orEmpty()
    .flatMap { (path, pathItem) ->
        pathItem.toOperationList()
            .flatMap { (method, operation) ->
                operation.responses.orEmpty()
                    .map { (statusCode, response) ->
                        FlattenResponse(
                            path = path,
                            pathItem = pathItem,
                            method = method,
                            operation = operation,
                            statusCode = statusCode,
                            response = response,
                        )
                    }
            }
    }
    .flatMap(f)

internal data class FlattenResponse(
    val path: Path,
    val pathItem: PathItem,
    val method: Endpoint.Method,
    val operation: Operation,
    val statusCode: StatusCode,
    val response: ResponseOrReference,
)

internal fun Path.toName(): String = value
    .split("/")
    .drop(1)
    .filter { it.isNotBlank() }
    .joinToString("") {
        when (it.isParam()) {
            true -> className(it.substring(1, it.length - 1))
            false -> className(it)
        }
    }

/**
 * A `string` schema as a Wirespec String: its `pattern` as a regex literal, which ends at the first `/` that is not
 * escaped and cannot span lines, or else its `format` when that is one of the [StringFormat]s.
 */
internal fun stringType(pattern: String?, format: String?): Reference.Primitive.Type.String = Reference.Primitive.Type.String(
    pattern?.takeIf { '\n' !in it && '\r' !in it }?.let { Reference.Primitive.Type.Constraint.RegExp("/${it.escapeSlashes()}/") }
        ?: format?.let(StringFormat::of)?.regExp,
)

private fun String.escapeSlashes(): String = Regex("\\\\.|/").replace(this) { if (it.value == "/") "\\/" else it.value }

internal fun Reference.toIterable(isNullable: Boolean) = Reference.Iterable(reference = this, isNullable = isNullable)

internal fun Reference.toDict(isNullable: Boolean) = Reference.Dict(reference = this, isNullable = isNullable)

internal fun OpenAPIReference.getReference() = ref.value.split("/").let {
    when (this) {
        is OpenAPIV20Reference -> it.getOrNull(2)
        else -> it.getOrNull(3)
    }
} ?: error("Wrong reference: ${ref.value}")

internal fun Operation.toName() = operationId?.let { className(it) }

internal fun String.sanitize() = this
    .split(".", " ", "-")
    .mapIndexed { index, s -> if (index > 0) s.firstToUpper() else s }
    .joinToString("")
    .asSequence()
    .filter { it.isLetterOrDigit() || it in listOf('_') }
    .joinToString("")
