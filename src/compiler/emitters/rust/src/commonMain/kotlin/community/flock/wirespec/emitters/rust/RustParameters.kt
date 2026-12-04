package community.flock.wirespec.emitters.rust

import community.flock.wirespec.compiler.core.ir.Element
import community.flock.wirespec.compiler.core.ir.Expression
import community.flock.wirespec.compiler.core.ir.FunctionCall
import community.flock.wirespec.compiler.core.ir.LiteralMap
import community.flock.wirespec.compiler.core.ir.Name
import community.flock.wirespec.compiler.core.ir.NullCheck
import community.flock.wirespec.compiler.core.ir.NullableMap
import community.flock.wirespec.compiler.core.ir.NullableOf
import community.flock.wirespec.compiler.core.ir.transform
import community.flock.wirespec.compiler.core.ir.transformChildren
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
