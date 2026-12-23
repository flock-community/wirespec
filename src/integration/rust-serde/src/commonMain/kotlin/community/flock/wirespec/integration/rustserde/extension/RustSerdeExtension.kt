package community.flock.wirespec.integration.rustserde.extension

import community.flock.wirespec.compiler.core.ir.Element
import community.flock.wirespec.compiler.core.ir.Enum
import community.flock.wirespec.compiler.core.ir.Field
import community.flock.wirespec.compiler.core.ir.Function
import community.flock.wirespec.compiler.core.ir.IR
import community.flock.wirespec.compiler.core.ir.Import
import community.flock.wirespec.compiler.core.ir.Interface
import community.flock.wirespec.compiler.core.ir.Main
import community.flock.wirespec.compiler.core.ir.Name
import community.flock.wirespec.compiler.core.ir.Namespace
import community.flock.wirespec.compiler.core.ir.Package
import community.flock.wirespec.compiler.core.ir.RawElement
import community.flock.wirespec.compiler.core.ir.Struct
import community.flock.wirespec.compiler.core.ir.Union
import community.flock.wirespec.compiler.core.ir.extension.IrExtension
import community.flock.wirespec.compiler.core.ir.fieldList
import community.flock.wirespec.compiler.core.parse.ast.AST
import community.flock.wirespec.compiler.core.parse.ast.Model
import community.flock.wirespec.compiler.core.parse.ast.Reference
import community.flock.wirespec.compiler.core.parse.ast.Refined
import community.flock.wirespec.compiler.core.parse.ast.fields
import community.flock.wirespec.compiler.core.ir.File as LanguageFile
import community.flock.wirespec.compiler.core.parse.ast.Enum as EnumDefinition
import community.flock.wirespec.compiler.core.parse.ast.Type as TypeDefinition
import community.flock.wirespec.compiler.core.parse.ast.Union as UnionDefinition

/**
 * Makes the generated Rust models serializable with [serde](https://serde.rs), in the JSON form of the contract:
 *
 * - a type derives `Serialize` and `Deserialize`, and every field is renamed to its Wirespec name: `item_id` is
 *   written as `itemId`;
 * - a refined type derives them as `#[serde(transparent)]`, so it is written as the value it wraps;
 * - `Bytes` are written as a base64 string, like Jackson does, also in a list or a dict;
 * - an enum is written as its label, the Wirespec name of the entry;
 * - a union derives them as `#[serde(untagged)]`: a member is written as it is, without a property that names it,
 *   like the TypeScript emitter does. Reading takes the first member of the union that the JSON fits.
 *
 * In the shared `wirespec` module, `BodySerializer` and `BodyDeserializer` get a serde bound on the body, so one
 * implementation can hand every body to a serde data format such as `serde_json`. So do the functions that write and
 * read a parameter without a text form with them. The module also gets the functions that write and read base64.
 *
 * The attributes are fully qualified and no import is added: the crate that holds the generated code only needs the
 * `serde` crate with its `derive` feature. Register on a Rust
 * [community.flock.wirespec.compiler.core.ir.emit.IrEmitter].
 */
public class RustSerdeExtension : IrExtension {

    override fun extend(ir: IR, ast: AST): IR = ast.modules.flatMap { it.statements }
        .filterIsInstance<Model>()
        .associateBy { Name.of(it.identifier.value).pascalCase() }
        .let { models -> ir.map { element -> (element as? LanguageFile)?.withSerde(models) ?: element } }

    private fun LanguageFile.withSerde(models: Map<String, Model>): LanguageFile = when {
        isModel() -> copy(elements = elements.flatMap { it.withSerde(models) })
        isSharedModule() -> copy(elements = elements.map { it.withSerdeBodies() } + BASE64)
        else -> this
    }

    // An endpoint has structs of its own, and one of them can share its name with a model. Only a file in the model
    // directory declares a model.
    private fun LanguageFile.isModel(): Boolean = name.value().substringBeforeLast('/', "").substringAfterLast('/') == MODEL_DIRECTORY

    private fun LanguageFile.isSharedModule(): Boolean = name.value().substringAfterLast('/') == SHARED_MODULE

    private fun Element.withSerde(models: Map<String, Model>): List<Element> = when (this) {
        is Struct -> when (val model = models[name.pascalCase()]) {
            is TypeDefinition -> listOf(DERIVE, withWirespecFieldNames(model))
            is Refined -> listOf(DERIVE, TRANSPARENT, withBase64Value(model))
            is EnumDefinition, is UnionDefinition, null -> listOf(this)
        }

        is Union -> if (name.pascalCase() in models) listOf(DERIVE, UNTAGGED, this) else listOf(this)
        is Enum -> if (name.pascalCase() in models && entries.isNotEmpty()) listOf(this, labelSerialization()) else listOf(this)
        is Package, is Import, is Function, is Namespace, is Interface, is Main, is LanguageFile, is Field, is RawElement -> listOf(this)
    }

    // The emitter writes a field in snake case, so the Wirespec name comes from the definition: both list the fields
    // in the same order.
    private fun Struct.withWirespecFieldNames(type: TypeDefinition): Struct = copy(
        fields = fieldList().zip(type.shape.fields) { field, definition -> listOf(rename(definition.identifier.value)) + definition.reference.base64Attributes() + field }.flatten(),
    )

    private fun Struct.withBase64Value(refined: Refined): Struct = copy(fields = refined.reference.base64Attributes() + fields)

    // Serde reads an absent field as `None` by itself, but not when the field has functions of its own.
    private fun Reference.base64Attributes(): List<Element> = when {
        !hasBytes() -> emptyList()
        isNullable -> listOf(BASE64_FIELD, DEFAULT)
        else -> listOf(BASE64_FIELD)
    }

    private fun Reference.hasBytes(): Boolean = when (this) {
        is Reference.Iterable -> reference.hasBytes()
        is Reference.Dict -> reference.hasBytes()
        is Reference.Primitive -> type is Reference.Primitive.Type.Bytes
        is Reference.Any, is Reference.Custom, is Reference.Unit -> false
    }

    private fun Enum.labelSerialization(): RawElement = name.pascalCase().let { enum ->
        RawElement(
            """
            impl serde::Serialize for $enum {
                fn serialize<S: serde::Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error> {
                    serializer.serialize_str(self.label())
                }
            }
            impl<'de> serde::Deserialize<'de> for $enum {
                fn deserialize<D: serde::Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
                    <String as serde::Deserialize>::deserialize(deserializer)?.parse().map_err(serde::de::Error::custom)
                }
            }
            """.trimIndent(),
        )
    }

    /**
     * The Rust emitter hands the shared module over as source, not as IR, so the bounds are added in that source.
     * Without them a serializer gets a body it knows nothing about, and cannot pass it on to serde.
     */
    private fun Element.withSerdeBodies(): Element = (this as? RawElement)
        ?.let { RawElement(BODY_BOUNDS.entries.fold(it.code) { code, (unbound, bound) -> code.replace(unbound, bound) }) }
        ?: this

    private companion object {
        const val MODEL_DIRECTORY = "model"
        const val SHARED_MODULE = "wirespec"

        val DERIVE = RawElement("#[derive(serde::Serialize, serde::Deserialize)]")
        val TRANSPARENT = RawElement("#[serde(transparent)]")
        val UNTAGGED = RawElement("#[serde(untagged)]")
        val DEFAULT = RawElement("#[serde(default)]")
        val BASE64_FIELD = RawElement("#[serde(with = \"bytes_as_base64\")]")

        // Generated code has no dependencies besides serde, so the encoding is written out.
        val BASE64 = RawElement(
            """
            pub mod bytes_as_base64 {
                use std::collections::HashMap;
                /// `Bytes`, or a nullable, list or dict of them. A binary data format gets the bytes as they are.
                pub trait Base64: Sized {
                    fn write<S: serde::Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error>;
                    fn read<'de, D: serde::Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error>;
                }
                pub fn serialize<T: Base64, S: serde::Serializer>(value: &T, serializer: S) -> Result<S::Ok, S::Error> {
                    value.write(serializer)
                }
                pub fn deserialize<'de, T: Base64, D: serde::Deserializer<'de>>(deserializer: D) -> Result<T, D::Error> {
                    T::read(deserializer)
                }
                struct Written<'a, T>(&'a T);
                impl<T: Base64> serde::Serialize for Written<'_, T> {
                    fn serialize<S: serde::Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error> {
                        self.0.write(serializer)
                    }
                }
                struct Read<T>(T);
                impl<'de, T: Base64> serde::Deserialize<'de> for Read<T> {
                    fn deserialize<D: serde::Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
                        T::read(deserializer).map(Read)
                    }
                }
                struct Binary;
                impl<'de> serde::de::Visitor<'de> for Binary {
                    type Value = Vec<u8>;
                    fn expecting(&self, formatter: &mut std::fmt::Formatter) -> std::fmt::Result {
                        formatter.write_str("bytes")
                    }
                    fn visit_bytes<E: serde::de::Error>(self, bytes: &[u8]) -> Result<Vec<u8>, E> {
                        Ok(bytes.to_vec())
                    }
                    fn visit_byte_buf<E: serde::de::Error>(self, bytes: Vec<u8>) -> Result<Vec<u8>, E> {
                        Ok(bytes)
                    }
                }
                impl Base64 for Vec<u8> {
                    fn write<S: serde::Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error> {
                        if serializer.is_human_readable() { serializer.serialize_str(&encode(self)) } else { serializer.serialize_bytes(self) }
                    }
                    fn read<'de, D: serde::Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
                        if !deserializer.is_human_readable() {
                            return deserializer.deserialize_byte_buf(Binary);
                        }
                        decode(&<String as serde::Deserialize>::deserialize(deserializer)?).ok_or_else(|| serde::de::Error::custom("not a base64 string"))
                    }
                }
                impl<T: Base64> Base64 for Option<T> {
                    fn write<S: serde::Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error> {
                        serde::Serialize::serialize(&self.as_ref().map(Written), serializer)
                    }
                    fn read<'de, D: serde::Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
                        <Option<Read<T>> as serde::Deserialize>::deserialize(deserializer).map(|value| value.map(|read| read.0))
                    }
                }
                impl<T: Base64> Base64 for Vec<T> {
                    fn write<S: serde::Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error> {
                        serializer.collect_seq(self.iter().map(Written))
                    }
                    fn read<'de, D: serde::Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
                        <Vec<Read<T>> as serde::Deserialize>::deserialize(deserializer).map(|values| values.into_iter().map(|read| read.0).collect())
                    }
                }
                impl<T: Base64> Base64 for HashMap<String, T> {
                    fn write<S: serde::Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error> {
                        serializer.collect_map(self.iter().map(|(key, value)| (key, Written(value))))
                    }
                    fn read<'de, D: serde::Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
                        <HashMap<String, Read<T>> as serde::Deserialize>::deserialize(deserializer).map(|values| values.into_iter().map(|(key, read)| (key, read.0)).collect())
                    }
                }
                const ALPHABET: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
                pub fn encode(bytes: &[u8]) -> String {
                    bytes.chunks(3).flat_map(|chunk| {
                        let bits = chunk.iter().zip([16, 8, 0]).fold(0, |bits, (byte, shift)| bits | u32::from(*byte) << shift);
                        [18, 12, 6, 0].into_iter().enumerate().map(move |(index, shift)| {
                            if index <= chunk.len() { char::from(ALPHABET[(bits >> shift) as usize & 63]) } else { '=' }
                        })
                    }).collect()
                }
                pub fn decode(text: &str) -> Option<Vec<u8>> {
                    let digits = text.trim_end_matches('=');
                    if text.len() % 4 != 0 || text.len() - digits.len() > 2 {
                        return None;
                    }
                    digits.as_bytes().chunks(4).map(|chunk| {
                        let bits = chunk.iter().zip([18, 12, 6, 0]).try_fold(0, |bits, (digit, shift)| Some(bits | value(*digit)? << shift))?;
                        Some(bits.to_be_bytes()[1..chunk.len()].to_vec())
                    }).collect::<Option<Vec<_>>>().map(|chunks| chunks.concat())
                }
                fn value(digit: u8) -> Option<u32> {
                    match digit {
                        b'A'..=b'Z' => Some(digit - b'A'),
                        b'a'..=b'z' => Some(digit - b'a' + 26),
                        b'0'..=b'9' => Some(digit - b'0' + 52),
                        b'+' => Some(62),
                        b'/' => Some(63),
                        _ => None,
                    }.map(u32::from)
                }
            }
            """.trimIndent(),
        )

        val BODY_BOUNDS = mapOf(
            "fn serialize_body<T: 'static>" to "fn serialize_body<T: serde::Serialize + 'static>",
            "fn deserialize_body<T: 'static>" to "fn deserialize_body<T: serde::de::DeserializeOwned + 'static>",
            "fn write_body_param<T: 'static>" to "fn write_body_param<T: serde::Serialize + 'static>",
            "fn write_body_params<T: 'static>" to "fn write_body_params<T: serde::Serialize + 'static>",
            "fn read_body_param<T: 'static>" to "fn read_body_param<T: serde::de::DeserializeOwned + 'static>",
            "fn read_body_params<T: 'static>" to "fn read_body_params<T: serde::de::DeserializeOwned + 'static>",
        )

        fun rename(name: String) = RawElement("#[serde(rename = \"${name.replace("\\", "\\\\").replace("\"", "\\\"")}\")]")
    }
}
