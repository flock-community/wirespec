package community.flock.wirespec.emitters.rust

import community.flock.wirespec.compiler.core.ir.ArrayIndexCall
import community.flock.wirespec.compiler.core.ir.Element
import community.flock.wirespec.compiler.core.ir.Expression
import community.flock.wirespec.compiler.core.ir.FunctionCall
import community.flock.wirespec.compiler.core.ir.IR
import community.flock.wirespec.compiler.core.ir.Literal
import community.flock.wirespec.compiler.core.ir.LiteralList
import community.flock.wirespec.compiler.core.ir.LiteralMap
import community.flock.wirespec.compiler.core.ir.Name
import community.flock.wirespec.compiler.core.ir.NullCheck
import community.flock.wirespec.compiler.core.ir.NullableMap
import community.flock.wirespec.compiler.core.ir.NullableOf
import community.flock.wirespec.compiler.core.ir.VariableReference
import community.flock.wirespec.compiler.core.ir.converter.convert
import community.flock.wirespec.compiler.core.ir.extension.IrExtension
import community.flock.wirespec.compiler.core.ir.transform
import community.flock.wirespec.compiler.core.ir.transformChildren
import community.flock.wirespec.compiler.core.parse.ast.AST
import community.flock.wirespec.compiler.core.parse.ast.Enum
import community.flock.wirespec.compiler.core.parse.ast.Reference
import community.flock.wirespec.compiler.core.parse.ast.Refined
import community.flock.wirespec.compiler.core.ir.Type as LanguageType

/**
 * The queries and headers of a raw request or response go through the shared `parameters` function, which leaves out
 * an optional parameter without a value instead of writing it as a key with an empty list.
 */
internal fun <T : Element> T.withAbsentParametersLeftOut(): T = transform {
    statementAndExpression { statement, transformer ->
        when {
            statement is LiteralMap && statement.isOfParameters() -> FunctionCall(
                name = Name.of("parameters"),
                arguments = mapOf(
                    Name.of("entries") to statement.copy(
                        values = statement.values.mapValues { (_, value) -> value.orAbsent() },
                        valueType = LanguageType.Nullable(statement.valueType),
                    ),
                ),
            )
            else -> statement.transformChildren(transformer)
        }
    }
}

private fun LiteralMap.isOfParameters(): Boolean = values.isNotEmpty() && values.values.all { it.isParameterSerialization() || (it is NullableMap && it.body.isParameterSerialization()) }

private fun Expression.isParameterSerialization(): Boolean = this is FunctionCall && name.snakeCase() == "serialize_param"

private fun Expression.orAbsent(): Expression = when (this) {
    is NullableMap -> NullCheck(expression = expression, body = body, alternative = null)
    else -> NullableOf(this)
}

/**
 * A query parameter or header is written and read by the shared parameter functions, one value at a time, so a list
 * has a value per item. They write and read a value with `Display` and `FromStr`, until [BodyParameters] hands a value
 * without a text form to the body (de)serializer.
 */
internal fun <T : Element> T.withParameterFunctions(): T = transform {
    statementAndExpression { statement, transformer ->
        when {
            statement is NullCheck && statement.body.isParameterDeserialization() -> statement.toPresentParameter()
            statement is FunctionCall && statement.name.snakeCase() in parameterFunctions.keys -> statement.toParameterFunction()
            else -> statement.transformChildren(transformer)
        }
    }
}

private fun Expression.isParameterDeserialization(): Boolean = this is FunctionCall && name.snakeCase() == "deserialize_param"

/**
 * A single parameter with an empty list of values is absent, as it is when its key is missing. A list parameter with
 * an empty list of values is an empty list, and a transport may leave an empty list out, so a required list without
 * its key is empty as well.
 */
private fun NullCheck.toPresentParameter(): NullCheck = (body as FunctionCall).let { body ->
    when (val list = body.typeArguments.single() as? LanguageType.Array) {
        null -> copy(
            expression = FunctionCall(name = Name.of("present"), arguments = mapOf(Name.of("values") to expression)),
            body = body.toParameterFunction(expression.parameterName()),
        )
        else -> copy(
            body = body.toParameterFunction(expression.parameterName()),
            alternative = alternative?.let { LiteralList(values = emptyList(), type = list.elementType) },
        )
    }
}

private fun Expression.parameterName(): Expression? = ((this as? ArrayIndexCall)?.index as? Literal)

/** The lookup of a parameter, inside the `present` that leaves out an empty list of values. */
internal fun Expression.parameterLookup(): Expression = (this as? FunctionCall)
    ?.takeIf { it.name.snakeCase() == "present" }
    ?.arguments
    ?.values
    ?.single()
    ?: this

private val parameterFunctions = mapOf("serialize_param" to "write", "deserialize_param" to "read")

private fun FunctionCall.toParameterFunction(parameterName: Expression? = null): FunctionCall = typeArguments.single().let { type ->
    val elementType = (type as? LanguageType.Array)?.elementType
    FunctionCall(
        name = Name(listOf(parameterFunctions.getValue(name.snakeCase()), if (elementType == null) "param" else "params")),
        typeArguments = listOf(elementType ?: type),
        arguments = mapOf(
            Name.of("value") to arguments.getValue(Name.of("value")),
            Name.of("serialization") to (receiver ?: VariableReference(Name.of("serialization"))),
        ) + listOfNotNull(parameterName?.let { Name.of("name") to it }),
    )
}

internal val writtenParameterFunctions = setOf("write_param", "write_params")

internal val readParameterFunctions = setOf("read_param", "read_params")

/**
 * A refined type or an enum has a text form, and so does a primitive other than bytes. Any other parameter is written
 * and read by the body (de)serializer. The definition a parameter refers to can be in another file of the
 * specification, so this looks at the whole of it.
 */
internal object BodyParameters : IrExtension {
    override fun extend(ir: IR, ast: AST): IR = ast.modules
        .flatMap { it.statements }
        .filter { it is Refined || it is Enum }
        .map { Reference.Custom(it.identifier.value, isNullable = false).convert() }
        .toSet()
        .let { textTypes -> ir.map { it.withBodyParameters(textTypes) } }
}

private fun <T : Element> T.withBodyParameters(textTypes: Set<LanguageType>): T = transform {
    statementAndExpression { statement, transformer ->
        when {
            statement is FunctionCall && statement.isWithoutText(textTypes) -> statement.copy(name = Name(listOf(statement.name.parts.first(), "body") + statement.name.parts.drop(1)))
            else -> statement.transformChildren(transformer)
        }
    }
}

private fun FunctionCall.isWithoutText(textTypes: Set<LanguageType>): Boolean = name.snakeCase() in writtenParameterFunctions + readParameterFunctions && !typeArguments.single().hasText(textTypes)

private fun LanguageType.hasText(textTypes: Set<LanguageType>): Boolean = when (this) {
    LanguageType.String, LanguageType.Boolean, is LanguageType.Integer, is LanguageType.Number -> true
    is LanguageType.Custom -> this in textTypes
    LanguageType.Any, LanguageType.Bytes, LanguageType.Unit, LanguageType.Wildcard, LanguageType.Reflect,
    is LanguageType.Array, is LanguageType.Dict, is LanguageType.Nullable, is LanguageType.IntegerLiteral,
    is LanguageType.StringLiteral, is LanguageType.Function,
    -> false
}
