package bijnagte.recordbuf.plugin.model;

import bijnagte.recordbuf.codegen.source.TypeRef;
import com.google.protobuf.DescriptorProtos.EnumOptions;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldOptions;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileOptions;
import com.google.protobuf.DescriptorProtos.MessageOptions;
import com.google.protobuf.DescriptorProtos.OneofOptions;
import com.google.protobuf.ExtensionRegistry;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.JavaFeaturesProto;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import recordbuf.FieldConstraints;
import recordbuf.JsonOneofStyle;
import recordbuf.PatternConstraint;
import recordbuf.PatternFlag;
import recordbuf.RecordbufOptions;
import recordbuf.SealedOptions;
import recordbuf.SizeConstraint;
import recordbuf.ViewOptions;

/**
 * Reads the recordbuf options ({@code recordbuf_options.proto}) off descriptor options as typed
 * extensions. A descriptor parsed without the recordbuf extensions registered carries them as
 * unknown fields; {@link #resolve} re-parses it so the extensions are visible.
 */
public final class ProtoOptions {

  private static final ExtensionRegistry REGISTRY = newRegistry();

  private ProtoOptions() {}

  private static ExtensionRegistry newRegistry() {
    ExtensionRegistry registry = ExtensionRegistry.newInstance();
    RecordbufOptions.registerAllExtensions(registry);
    JavaFeaturesProto.registerAllExtensions(registry);
    return registry;
  }

  /** The registry holding every recordbuf extension, for parsing a request or descriptor set. */
  public static ExtensionRegistry registry() {
    return REGISTRY;
  }

  /**
   * {@code fdp} re-parsed with the recordbuf extensions registered, so its options expose them
   * through {@code getExtension}.
   */
  public static FileDescriptorProto resolve(FileDescriptorProto fdp) {
    try {
      return FileDescriptorProto.parseFrom(fdp.toByteString(), REGISTRY);
    } catch (InvalidProtocolBufferException e) {
      throw new IllegalStateException("cannot re-read descriptor " + fdp.getName(), e);
    }
  }

  // --- file options ---

  /** The declared {@code carrier_java_annotation} values, in declaration order. */
  static List<recordbuf.JavaAnnotation> carrierJavaAnnotations(FileOptions o) {
    return o.getExtension(RecordbufOptions.carrierJavaAnnotation);
  }

  /** The {@code view_naming} rule, or {@code null} when absent. An explicit empty part is kept. */
  static @Nullable ViewNaming viewNaming(FileOptions o) {
    if (!o.hasExtension(RecordbufOptions.viewNaming)) {
      return null;
    }
    recordbuf.ViewNaming n = o.getExtension(RecordbufOptions.viewNaming);
    return new ViewNaming(
        n.hasPrefix() ? n.getPrefix() : null, n.hasSuffix() ? n.getSuffix() : null);
  }

  // --- message and enum options ---

  /** The declared {@code java_annotation} values, in declaration order. */
  static List<recordbuf.JavaAnnotation> javaAnnotations(MessageOptions o) {
    return o.getExtension(RecordbufOptions.javaAnnotation);
  }

  /** The declared {@code java_interface} types, de-duplicated in declaration order. */
  static List<TypeRef> interfaces(MessageOptions o) {
    return typeRefs(o.getExtension(RecordbufOptions.javaInterface));
  }

  /** The declared {@code java_enum_interface} types, de-duplicated in declaration order. */
  static List<TypeRef> interfaces(EnumOptions o) {
    return typeRefs(o.getExtension(RecordbufOptions.javaEnumInterface));
  }

  private static List<TypeRef> typeRefs(List<String> fqns) {
    return new LinkedHashSet<>(fqns).stream().map(TypeRef::of).toList();
  }

  /**
   * The tag of the removed {@code recordbuf.protobuf_java} message-option extension (string,
   * length-delimited). It is no longer declared, so a descriptor carrying it keeps it as an unknown
   * field; the loader rejects it with a pointer to {@code proto_mode}.
   */
  static final int PROTOBUF_JAVA_TAG = 50002;

  /** Whether the message options carry the removed {@code recordbuf.protobuf_java} extension. */
  static boolean hasProtobufJava(MessageOptions o) {
    return o.getUnknownFields().hasField(PROTOBUF_JAVA_TAG);
  }

  /** The {@code entity} key, or {@code null} when absent. */
  static @Nullable EntityKey entity(MessageOptions o) {
    if (!o.hasExtension(RecordbufOptions.entity)) {
      return null;
    }
    recordbuf.EntityKey e = o.getExtension(RecordbufOptions.entity);
    return new EntityKey(e.getKey(), e.getResolvable());
  }

  /** The {@code view} declaration, or {@code null} when absent. */
  static @Nullable ViewDeclaration view(MessageOptions o) {
    if (!o.hasExtension(RecordbufOptions.view)) {
      return null;
    }
    ViewOptions v = o.getExtension(RecordbufOptions.view);
    return new ViewDeclaration(v.hasName() ? v.getName() : null);
  }

  static MessageUsage usage(MessageOptions o) {
    return switch (o.getExtension(RecordbufOptions.usage)) {
      case RECORDBUF_USAGE_DEFAULT -> MessageUsage.DEFAULT;
      case RECORDBUF_USAGE_OUTPUT -> MessageUsage.OUTPUT;
      case RECORDBUF_USAGE_INPUT -> MessageUsage.INPUT;
      case RECORDBUF_USAGE_BOTH -> MessageUsage.BOTH;
    };
  }

  // --- oneof options ---

  /** The declared {@code oneof_java_annotation} values, in declaration order. */
  static List<recordbuf.JavaAnnotation> javaAnnotations(OneofOptions o) {
    return o.getExtension(RecordbufOptions.oneofJavaAnnotation);
  }

  static @Nullable String jsonOneof(OneofOptions o) {
    return o.hasExtension(RecordbufOptions.jsonOneof)
        ? o.getExtension(RecordbufOptions.jsonOneof)
        : null;
  }

  /** The message's {@code recordbuf.sealed} option, or {@code null} when it is not set. */
  static @Nullable SealedDeclaration sealed(MessageOptions o) {
    if (!o.hasExtension(RecordbufOptions.sealed)) {
      return null;
    }
    SealedOptions option = o.getExtension(RecordbufOptions.sealed);
    Map<String, String> names = new LinkedHashMap<>();
    option.getVariantList().forEach(v -> names.put(v.getMember(), v.getName()));
    return new SealedDeclaration(
        option.getOneof(), option.hasOtherName() ? option.getOtherName() : null, names);
  }

  /** Whether the oneof asks for its message members inline in JSON. */
  static boolean inlineInJson(OneofOptions o) {
    return o.getExtension(RecordbufOptions.jsonOneofStyle)
        == JsonOneofStyle.RECORDBUF_JSON_ONEOF_STYLE_INLINE;
  }

  // --- field options ---

  /** The declared {@code field_java_annotation} values, in declaration order. */
  static List<recordbuf.JavaAnnotation> javaAnnotations(FieldOptions o) {
    return o.getExtension(RecordbufOptions.fieldJavaAnnotation);
  }

  /** Whether the field sets {@code flatten}; {@code false} when absent. */
  static boolean flatten(FieldOptions o) {
    return o.hasExtension(RecordbufOptions.flatten);
  }

  /**
   * Whether the field sets {@code flatten = {nullable: true}}: its view is optional. {@code false}
   * when {@code flatten} is absent.
   */
  static boolean flattenNullable(FieldOptions o) {
    return flatten(o) && o.getExtension(RecordbufOptions.flatten).getNullable();
  }

  /** The {@code json_name}, or {@code ""} when absent. */
  static String jsonName(FieldOptions o) {
    return o.getExtension(RecordbufOptions.jsonName);
  }

  /** The {@code json_alias} names, in declaration order. */
  static List<String> jsonAliases(FieldOptions o) {
    return o.getExtension(RecordbufOptions.jsonAlias);
  }

  static boolean jsonOmitDefault(FieldOptions o) {
    return o.getExtension(RecordbufOptions.jsonOmitDefault);
  }

  /** The {@code java_type}, or {@code null} when absent. An explicit empty value is kept. */
  static @Nullable String javaType(FieldOptions o) {
    return o.hasExtension(RecordbufOptions.javaType)
        ? o.getExtension(RecordbufOptions.javaType)
        : null;
  }

  static @Nullable String keyJavaType(FieldOptions o) {
    return o.hasExtension(RecordbufOptions.keyJavaType)
        ? o.getExtension(RecordbufOptions.keyJavaType)
        : null;
  }

  static @Nullable String valueJavaType(FieldOptions o) {
    return o.hasExtension(RecordbufOptions.valueJavaType)
        ? o.getExtension(RecordbufOptions.valueJavaType)
        : null;
  }

  /** The {@code ref} option, or {@code null} when absent. */
  static Relations.@Nullable RefOption ref(FieldOptions o) {
    if (!o.hasExtension(RecordbufOptions.ref)) {
      return null;
    }
    recordbuf.Ref r = o.getExtension(RecordbufOptions.ref);
    return new Relations.RefOption(r.getType(), r.getEdge(), r.hasKey() ? r.getKey() : null);
  }

  /**
   * As {@link #fieldConstraints(FieldDescriptorProto)}, where a field the schema requires is {@code
   * not_null} too.
   */
  static @Nullable Constraints fieldConstraints(FieldDescriptorProto f, boolean required) {
    Constraints constraints = fieldConstraints(f);
    if (!required || (constraints != null && constraints.notNull())) {
      return constraints;
    }
    if (flattenNullable(f.getOptions())) {
      throw new IllegalStateException(
          "recordbuf.flatten sets nullable on field \""
              + f.getName()
              + "\", which the schema requires; drop one of them");
    }
    return constraints == null
        ? Constraints.builder().notNull(true).build()
        : ConstraintsBuilder.builder(constraints).notNull(true).build();
  }

  /**
   * The field's constraints as the model sees them: the {@code constraints} option, plus {@code
   * not_null} on a flattened singular message field that does not set {@code flatten = {nullable:
   * true}}, because a flattened view is required by default. {@code null} when none apply. Other
   * misuses of {@code flatten} are left to the loader, so a flattened scalar or repeated field gets
   * no implied constraint.
   *
   * @throws IllegalStateException when {@code flatten = {nullable: true}} and {@code not_null} are
   *     both set
   */
  static @Nullable Constraints fieldConstraints(FieldDescriptorProto f) {
    FieldOptions o = f.getOptions();
    Constraints declared = constraints(o);
    boolean flattenedMessage =
        flatten(o)
            && f.getType() == FieldDescriptorProto.Type.TYPE_MESSAGE
            && f.getLabel() != FieldDescriptorProto.Label.LABEL_REPEATED
            && !FieldFacts.isOneofMember(f);
    if (!flattenedMessage) {
      return declared;
    }
    if (flattenNullable(o)) {
      if (declared != null && declared.notNull()) {
        throw new IllegalStateException(
            "recordbuf.flatten sets nullable on field \""
                + f.getName()
                + "\", which also carries (recordbuf.constraints).not_null; drop one of them");
      }
      return declared;
    }
    return declared == null
        ? Constraints.builder().notNull(true).build()
        : ConstraintsBuilder.builder(declared).notNull(true).build();
  }

  /** The {@code constraints} option, or {@code null} when absent or empty. */
  static @Nullable Constraints constraints(FieldOptions o) {
    if (!o.hasExtension(RecordbufOptions.constraints)) {
      return null;
    }
    return constraints(o.getExtension(RecordbufOptions.constraints));
  }

  private static @Nullable Constraints constraints(FieldConstraints fc) {
    SizeConstraint size = fc.getSize();
    PatternConstraint pattern = fc.getPattern();
    List<Constraints.PatternFlag> flags = new ArrayList<>();
    for (PatternFlag flag : pattern.getFlagsList()) {
      Constraints.PatternFlag mapped =
          Constraints.PatternFlag.valueOf(flag.name().substring("RECORDBUF_PATTERN_".length()));
      if (!flags.contains(mapped)) {
        flags.add(mapped);
      }
    }
    Constraints c =
        Constraints.builder()
            .notNull(fc.getNotNull())
            .notBlank(fc.getNotBlank())
            .notEmpty(fc.getNotEmpty())
            .sizeMin(fc.hasSize() && size.hasMin() ? size.getMin() : null)
            .sizeMax(fc.hasSize() && size.hasMax() ? size.getMax() : null)
            .uniqueItems(fc.getUniqueItems())
            .min(fc.hasMin() ? fc.getMin() : null)
            .max(fc.hasMax() ? fc.getMax() : null)
            .pattern(fc.hasPattern() ? pattern.getRegexp() : null)
            .patternFlags(flags)
            .email(fc.getEmail())
            .positive(fc.getPositive())
            .past(fc.getPast())
            .future(fc.getFuture())
            .valid(fc.getValid())
            .items(fc.hasItems() ? constraints(fc.getItems()) : null)
            .keys(fc.hasKeys() ? constraints(fc.getKeys()) : null)
            .values(fc.hasValues() ? constraints(fc.getValues()) : null)
            .build();
    return c.any() ? c : null;
  }
}
