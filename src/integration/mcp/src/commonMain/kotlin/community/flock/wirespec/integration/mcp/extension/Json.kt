package community.flock.wirespec.integration.mcp.extension

/** An object of JSON values; a member without a value is left out. */
internal fun jsonObject(vararg members: Pair<String, String?>): String = jsonObject(members.toList())

internal fun jsonObject(members: List<Pair<String, String?>>): String = members
    .mapNotNull { (name, value) -> value?.let { "${name.toJson()}:$it" } }
    .joinToString(",", "{", "}")

internal fun List<String>.toJsonArray(): String = joinToString(",", "[", "]")

internal fun String.toJson(): String = map { char ->
    when {
        char == '"' -> "\\\""
        char == '\\' -> "\\\\"
        char == '\n' -> "\\n"
        char == '\r' -> "\\r"
        char == '\t' -> "\\t"
        char < ' ' -> "\\u" + char.code.toString(16).padStart(4, '0')
        else -> char.toString()
    }
}.joinToString("", "\"", "\"")
