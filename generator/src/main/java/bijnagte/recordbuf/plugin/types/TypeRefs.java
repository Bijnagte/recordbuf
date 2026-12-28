package bijnagte.recordbuf.plugin.types;

import bijnagte.recordbuf.codegen.source.TypeRef;
import java.util.List;

/**
 * Shared {@link TypeRef} constants for the fully-qualified names the source mappers (and the model
 * loader, for field types) emit.
 *
 * <p>Centralised in the generator module's {@code types} package so the recordbuf-runtime,
 * well-known-type, and Avro-bridge FQNs — plus the common {@code java.*}/{@code
 * com.google.protobuf} types several mappers reference — are declared once and are never leaked
 * into the generic {@link bijnagte.recordbuf.codegen} module, which owns only the language-level
 * boxed primitives on {@code TypeRef} itself.
 *
 * <p>Each constant is a shared, immutable {@link TypeRef.Named}; because the two-phase collector is
 * idempotent, reusing a constant across mappers collapses to a single import per type.
 */
public final class TypeRefs {
  private TypeRefs() {}

  // --- recordbuf runtime helpers (bijnagte.recordbuf.runtime.*) ---
  public static final TypeRef PENDING_MERGES =
      TypeRef.of("bijnagte.recordbuf.runtime.PendingMerges");
  public static final TypeRef SIZE_CACHE = TypeRef.of("bijnagte.recordbuf.runtime.SizeCache");
  public static final TypeRef UNKNOWNS = TypeRef.of("bijnagte.recordbuf.runtime.Unknowns");
  public static final TypeRef UNKNOWNS_COLLECTOR =
      TypeRef.of("bijnagte.recordbuf.runtime.Unknowns.Collector");
  public static final TypeRef UNKNOWNS_REWRITER =
      TypeRef.of("bijnagte.recordbuf.runtime.Unknowns.Rewriter");
  public static final TypeRef UNRECOGNIZED_ENUM =
      TypeRef.of("bijnagte.recordbuf.runtime.UnrecognizedEnum");
  public static final TypeRef UNRECOGNIZED_MEMBER =
      TypeRef.of("bijnagte.recordbuf.runtime.UnrecognizedMember");
  public static final TypeRef.Named UNKNOWN_CHECKS =
      TypeRef.named("bijnagte.recordbuf.runtime", "UnknownChecks");
  public static final TypeRef PROTOBUF_ENUM = TypeRef.of("bijnagte.recordbuf.runtime.ProtobufEnum");
  public static final TypeRef ENUM_ENTRY = TypeRef.of("bijnagte.recordbuf.runtime.EnumEntry");
  public static final TypeRef MAP_KEY = TypeRef.of("bijnagte.recordbuf.runtime.MapKey");
  public static final TypeRef RUNTIME_API = TypeRef.of("bijnagte.recordbuf.runtime.RuntimeApi");
  public static final TypeRef DECODE_SCOPE = TypeRef.of("bijnagte.recordbuf.runtime.DecodeScope");
  public static final TypeRef UNKNOWN_FIELDS =
      TypeRef.of("bijnagte.recordbuf.runtime.UnknownFields");
  public static final TypeRef PROTOBUF_JAVA_STRINGS =
      TypeRef.of("bijnagte.recordbuf.runtime.ProtobufJavaStrings");
  public static final TypeRef PROTOBUF_JAVA_ENUMS =
      TypeRef.of("bijnagte.recordbuf.runtime.ProtobufJavaEnums");
  public static final TypeRef UNKNOWN_FIELDS_BUILDER =
      TypeRef.named("bijnagte.recordbuf.runtime", "UnknownFields").sub("Builder");
  public static final TypeRef CODEC_DEFAULTS =
      TypeRef.of("bijnagte.recordbuf.runtime.CodecDefaults");
  public static final TypeRef WIRE = TypeRef.of("bijnagte.recordbuf.runtime.Wire");
  public static final TypeRef FORMAT_REGISTRY =
      TypeRef.of("bijnagte.recordbuf.runtime.format.FormatRegistry");
  public static final TypeRef CODED_OUTPUT_STREAM =
      TypeRef.of("com.google.protobuf.CodedOutputStream");
  public static final TypeRef CODED_INPUT_STREAM =
      TypeRef.of("com.google.protobuf.CodedInputStream");
  public static final TypeRef BYTES = TypeRef.of("bijnagte.recordbuf.runtime.Bytes");
  public static final TypeRef PROTOBUF_MESSAGE =
      TypeRef.of("bijnagte.recordbuf.runtime.ProtobufMessage");
  public static final TypeRef UNWRAPABLE = TypeRef.of("bijnagte.recordbuf.runtime.Unwrapable");

  /**
   * {@code Unwrapable<valueType>} — the {@code implements} clause of a generated oneof wrapper
   * record: {@link #UNWRAPABLE} with the member's concrete value type as the type argument.
   */
  public static TypeRef unwrapableOf(TypeRef valueType) {
    return new TypeRef.Named(
        "bijnagte.recordbuf.runtime", List.of(), "Unwrapable", List.of(valueType));
  }

  public static final TypeRef BYTE_ARRAY_OUTPUT_STREAM =
      TypeRef.named("java.io", "ByteArrayOutputStream");

  // --- well-known-type codec helper (bijnagte.recordbuf.runtime.wkt.Wkt) ---
  public static final TypeRef WKT = TypeRef.of("bijnagte.recordbuf.runtime.wkt.Wkt");

  // --- well-known-type protobuf-java conversions (runtime.wkt.ProtobufJavaWkt) ---
  public static final TypeRef PROTOBUF_JAVA_WKT =
      TypeRef.of("bijnagte.recordbuf.runtime.wkt.ProtobufJavaWkt");

  // --- well-known-type native Java types (the types WellKnownTypes entries resolve to) ---
  public static final TypeRef INSTANT = TypeRef.named("java.time", "Instant");
  public static final TypeRef DURATION = TypeRef.named("java.time", "Duration");
  public static final TypeRef FIELD_MASK = TypeRef.of("bijnagte.recordbuf.runtime.FieldMask");
  public static final TypeRef EMPTY = TypeRef.of("bijnagte.recordbuf.runtime.Empty");

  // --- Jackson databind node types (the Jackson JSON surface for dynamic WKT fields) ---
  public static final TypeRef OBJECT_NODE =
      TypeRef.named("tools.jackson.databind.node", "ObjectNode");
  public static final TypeRef ARRAY_NODE =
      TypeRef.named("tools.jackson.databind.node", "ArrayNode");
  public static final TypeRef JSON_NODE = TypeRef.named("tools.jackson.databind", "JsonNode");
  public static final TypeRef NULL_NODE = TypeRef.named("tools.jackson.databind.node", "NullNode");

  /**
   * The type of the record's {@code jsonExtras} component (the retained unknown JSON properties —
   * the Jackson any-getter/any-setter surface on a {@code recordbuf.jackson} file).
   */
  public static final TypeRef JSON_NODE_MAP =
      TypeRef.named("java.util", "Map", List.of(TypeRef.STRING, JSON_NODE));

  // --- Jackson node<->wire conversion for dynamic WKT fields (:recordbuf-json) ---
  public static final TypeRef DYNAMIC_WKT = TypeRef.of("bijnagte.recordbuf.json.DynamicWkt");

  /** The flat-oneof member selection a jackson record's JSON creator calls (:recordbuf-json). */
  public static final TypeRef JSON_OMIT_DEFAULT =
      TypeRef.of("bijnagte.recordbuf.json.JsonOmitDefault");

  public static final TypeRef JSON_ONEOF_ALIAS =
      TypeRef.of("bijnagte.recordbuf.json.JsonOneof.Alias");

  public static final TypeRef JSON_ONEOF_DISCRIMINATOR =
      TypeRef.of("bijnagte.recordbuf.json.JsonOneof.Discriminator");

  public static final TypeRef JSON_ONEOF = TypeRef.of("bijnagte.recordbuf.json.JsonOneof");

  /** Reads a oneof with inline members (:recordbuf-json). */
  public static final TypeRef INLINE_ONEOF = TypeRef.of("bijnagte.recordbuf.json.InlineOneof");

  public static final TypeRef INLINE_ONEOF_MEMBERS =
      TypeRef.of("bijnagte.recordbuf.json.InlineOneof.Members");

  public static final TypeRef INLINE_ONEOF_DISCRIMINATOR =
      TypeRef.of("bijnagte.recordbuf.json.InlineOneof.Discriminator");

  public static final TypeRef INLINE_ONEOF_FIELDS =
      TypeRef.of("bijnagte.recordbuf.json.InlineOneof.Fields");

  /** {@code java.util.Objects}. */
  public static final TypeRef OBJECTS = TypeRef.named("java.util", "Objects");

  /** The bounded violation collector generated constructors and decoders report through. */
  public static final TypeRef VIOLATION_COLLECTOR =
      TypeRef.of("bijnagte.recordbuf.runtime.validation.ViolationCollector");

  /** The ConstraintViolationException generated code throws and decode arms catch. */
  public static final TypeRef RECORD_VIOLATION_EXCEPTION =
      TypeRef.of("bijnagte.recordbuf.runtime.validation.RecordViolationException");

  /** The Jackson×Avro envelope's {@code payload} host (:recordbuf-json). */
  public static final TypeRef JSON_PAYLOAD = TypeRef.of("bijnagte.recordbuf.json.JsonPayload");

  // --- Avro interop bridge (bijnagte.recordbuf.avro.*) ---
  public static final TypeRef EXACT_MICROS = TypeRef.of("bijnagte.recordbuf.avro.ExactMicros");
  public static final TypeRef WKT_AVRO_BRIDGE =
      TypeRef.of("bijnagte.recordbuf.avro.wkt.WktAvroBridge");

  // --- common Java / protobuf types ---
  public static final TypeRef.Named LIST = TypeRef.named("java.util", "List");
  public static final TypeRef.Named SET = TypeRef.named("java.util", "Set");
  public static final TypeRef.Named ARRAY_LIST = TypeRef.named("java.util", "ArrayList");
  public static final TypeRef.Named MAP = TypeRef.named("java.util", "Map");
  public static final TypeRef.Named HASH_MAP = TypeRef.named("java.util", "HashMap");
  public static final TypeRef.Named LINKED_HASH_MAP = TypeRef.named("java.util", "LinkedHashMap");
  public static final TypeRef BYTE_BUFFER = TypeRef.named("java.nio", "ByteBuffer");
  public static final TypeRef ARRAYS = TypeRef.of("java.util.Arrays");
  public static final TypeRef BYTE_STRING = TypeRef.of("com.google.protobuf.ByteString");

  /**
   * The boxed reference-type form of a scalar {@link TypeRef} for contexts that need a reference
   * type — most importantly a oneof value record, whose {@code value()} accessor must covariantly
   * override {@code Unwrapable<Object>#value()} (a primitive return would not). Primitives map to
   * their {@code java.lang} boxed siblings; every other type passes through unchanged.
   */
  public static TypeRef boxed(TypeRef t) {
    return switch (t) {
      case TypeRef.Primitive p ->
          switch (p) {
            case INT -> TypeRef.named("java.lang", "Integer");
            case LONG -> TypeRef.named("java.lang", "Long");
            case FLOAT -> TypeRef.named("java.lang", "Float");
            case DOUBLE -> TypeRef.named("java.lang", "Double");
            case BOOLEAN -> TypeRef.named("java.lang", "Boolean");
            case SHORT -> TypeRef.named("java.lang", "Short");
            case BYTE -> TypeRef.named("java.lang", "Byte");
            case CHAR -> TypeRef.named("java.lang", "Character");
            case VOID -> TypeRef.named("java.lang", "Void");
          };
      default -> t;
    };
  }

  /** The runtime wire-type enum (the trailer's wireType member). */
  public static final TypeRef WIRE_TYPE = TypeRef.of("bijnagte.recordbuf.runtime.WireType");

  /** The runtime unknown-field carrier entry (number, wireType, value). */
  public static final TypeRef UNKNOWN_FIELD = TypeRef.of("bijnagte.recordbuf.runtime.UnknownField");

  /** The runtime date carrier. */
  public static final TypeRef DATE = TypeRef.of("bijnagte.recordbuf.runtime.Date");

  // --- Jakarta Bean Validation (jakarta.validation.*) ---
  public static final TypeRef VALID = TypeRef.of("jakarta.validation.Valid");
  public static final TypeRef NOT_NULL = TypeRef.of("jakarta.validation.constraints.NotNull");
  public static final TypeRef NOT_BLANK = TypeRef.of("jakarta.validation.constraints.NotBlank");
  public static final TypeRef NOT_EMPTY = TypeRef.of("jakarta.validation.constraints.NotEmpty");
  public static final TypeRef SIZE = TypeRef.of("jakarta.validation.constraints.Size");
  public static final TypeRef UNIQUE_ITEMS =
      TypeRef.of("bijnagte.recordbuf.runtime.validation.UniqueItems");
  public static final TypeRef MIN = TypeRef.of("jakarta.validation.constraints.Min");
  public static final TypeRef MAX = TypeRef.of("jakarta.validation.constraints.Max");
  public static final TypeRef PATTERN = TypeRef.of("jakarta.validation.constraints.Pattern");
  public static final TypeRef PATTERN_FLAG =
      TypeRef.named("jakarta.validation.constraints", "Pattern").sub("Flag");
  public static final TypeRef EMAIL = TypeRef.of("jakarta.validation.constraints.Email");
  public static final TypeRef POSITIVE = TypeRef.of("jakarta.validation.constraints.Positive");
  public static final TypeRef PAST = TypeRef.of("jakarta.validation.constraints.Past");
  public static final TypeRef FUTURE = TypeRef.of("jakarta.validation.constraints.Future");
}
