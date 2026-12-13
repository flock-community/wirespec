package community.flock.wirespec.emitters.rust

import community.flock.wirespec.compiler.core.ir.Case
import community.flock.wirespec.compiler.core.ir.ConstructorStatement
import community.flock.wirespec.compiler.core.ir.Expression
import community.flock.wirespec.compiler.core.ir.FieldCall
import community.flock.wirespec.compiler.core.ir.File
import community.flock.wirespec.compiler.core.ir.FunctionCall
import community.flock.wirespec.compiler.core.ir.Literal
import community.flock.wirespec.compiler.core.ir.LiteralList
import community.flock.wirespec.compiler.core.ir.LiteralMap
import community.flock.wirespec.compiler.core.ir.Name
import community.flock.wirespec.compiler.core.ir.NullCheck
import community.flock.wirespec.compiler.core.ir.NullableMap
import community.flock.wirespec.compiler.core.ir.NullableOf
import community.flock.wirespec.compiler.core.ir.RawExpression
import community.flock.wirespec.compiler.core.ir.Statement
import community.flock.wirespec.compiler.core.ir.Transformer
import community.flock.wirespec.compiler.core.ir.TypeDescriptor
import community.flock.wirespec.compiler.core.ir.transform
import community.flock.wirespec.compiler.core.ir.transformChildren
import community.flock.wirespec.compiler.core.ir.transformer
import community.flock.wirespec.compiler.core.parse.ast.Endpoint
import community.flock.wirespec.compiler.core.parse.ast.Field
import community.flock.wirespec.compiler.core.parse.ast.fields
import community.flock.wirespec.compiler.core.ir.Type as LanguageType

/**
 * A `Bytes` body is the body of the raw request or response as it is: it does not go through the body (de)serializer,
 * so one written for a format such as JSON never gets it. The raw message gets a `Content-Type` with the media type of
 * the body, unless the contract declares that header: then the caller chooses it.
 */
internal fun File.withBytesBodies(endpoint: Endpoint): File = endpoint.responses
    .distinctBy { it.status }
    .associateBy { Name.of("Response${it.status.replaceFirstChar(Char::uppercaseChar)}").pascalCase() }
    .let { responses ->
        transform {
            case { case, transformer -> case.response(responses)?.let(case::withBytesWritten) ?: case.transformChildren(transformer) }
            statementAndExpression { statement, transformer ->
                when {
                    statement is ConstructorStatement && statement.isRaw("RawRequest") -> statement.withBytesWritten(endpoint.requests.first().content, endpoint.headers.fields)
                    statement is NullableMap && statement.body.isBytes("deserialize_body") -> statement.readBytes()
                    else -> statement.transformChildren(transformer)
                }
            }
        }
    }

private fun Case.response(responses: Map<String, Endpoint.Response>): Endpoint.Response? = (type as? LanguageType.Custom)?.name?.pascalCase()?.let(responses::get)

private fun Case.withBytesWritten(response: Endpoint.Response): Case = writtenBytes(response.content, response.headers.fields).let { transformer -> copy(body = body.map(transformer::transformStatement)) }

private fun writtenBytes(content: Endpoint.Content?, headers: List<Field>): Transformer = transformer {
    statementAndExpression { statement, transformer ->
        if (statement is ConstructorStatement && statement.isRaw("RawResponse")) statement.withBytesWritten(content, headers) else statement.transformChildren(transformer)
    }
}

private fun ConstructorStatement.isRaw(name: String): Boolean = (type as? LanguageType.Custom)?.name?.pascalCase()?.endsWith(name) == true

private val bodyArgument = Name.of("body")

private val headersArgument = Name.of("headers")

private fun ConstructorStatement.withBytesWritten(content: Endpoint.Content?, headers: List<Field>): ConstructorStatement = bytesSerialization()
    ?.let { serialization -> copy(namedArguments = namedArguments + (bodyArgument to serialization.bytes()) + defaultContentType(serialization, content, headers)) }
    ?: this

private fun ConstructorStatement.bytesSerialization(): FunctionCall? = ((namedArguments[bodyArgument] as? NullableOf)?.expression as? FunctionCall)?.takeIf { it.isBytes("serialize_body") }

/** The `Content-Type` of a `Bytes` body, unless the contract declares the header for the caller to set. */
private fun ConstructorStatement.defaultContentType(serialization: FunctionCall, content: Endpoint.Content?, headers: List<Field>): Map<Name, Expression> = content
    ?.takeIf { headers.none(Field::isContentType) }
    ?.let { mapOf(headersArgument to namedArguments.getValue(headersArgument).withContentType(serialization.contentType(it.bytesMediaType()))) }
    .orEmpty()

private fun Expression.isBytes(function: String): Boolean = this is FunctionCall && name.snakeCase() == function && arguments[Name.of("type")].isBytes()

private fun Expression?.isBytes(): Boolean = (this as? TypeDescriptor)?.type.let { it == LanguageType.Bytes || it == LanguageType.Nullable(LanguageType.Bytes) }

private fun FunctionCall.isOfNullable(): Boolean = (arguments[Name.of("type")] as? TypeDescriptor)?.type is LanguageType.Nullable

private val FunctionCall.value: Expression get() = arguments.getValue(Name.of("value"))

/** The raw body is optional, so an optional `Bytes` body is one already. */
private fun FunctionCall.bytes(): Expression = if (isOfNullable()) value else NullableOf(value)

/** An optional `Bytes` body without a value has no `Content-Type`. */
private fun FunctionCall.contentType(mediaType: String): Expression = LiteralList(listOf(Literal(mediaType, LanguageType.String)), LanguageType.String).let { header ->
    if (isOfNullable()) NullCheck(expression = value, body = header, alternative = null) else NullableOf(header)
}

/** The body of a raw message, read as it is. An optional `Bytes` body is the raw body, which is optional. */
private fun NullableMap.readBytes(): Statement = (expression as FieldCall).let { raw ->
    when {
        (body as FunctionCall).isOfNullable() -> raw
        else -> FunctionCall(receiver = raw, name = Name.of("ok_or"), arguments = mapOf(Name.of("error") to RawExpression("$ERROR::MissingBody"))).orReturnError()
    }
}

private fun Field.isContentType(): Boolean = identifier.value.equals(CONTENT_TYPE, ignoreCase = true)

private const val CONTENT_TYPE = "Content-Type"

/**
 * The parser gives every body of a `.ws` contract the media type `application/json`, a `Bytes` body as well. An OpenAPI
 * contract can give a media range with a wildcard, which is no `Content-Type`.
 */
private fun Endpoint.Content.bytesMediaType(): String = type.takeUnless { it == "application/json" || '*' in it } ?: "application/octet-stream"

/** The headers go through the `parameters` function, which leaves out a header without a value. */
private fun Expression.withContentType(header: Expression): Expression = when {
    this is LiteralMap -> FunctionCall(
        name = Name.of("parameters"),
        arguments = mapOf(Name.of("entries") to LiteralMap(values.mapValues { NullableOf(it.value) } + (CONTENT_TYPE to header), keyType = LanguageType.String, valueType = LanguageType.Nullable(valueType))),
    )
    this is FunctionCall && name.snakeCase() == "parameters" -> copy(
        arguments = arguments.mapValues { (_, entries) -> (entries as LiteralMap).let { it.copy(values = it.values + (CONTENT_TYPE to header)) } },
    )
    else -> this
}
