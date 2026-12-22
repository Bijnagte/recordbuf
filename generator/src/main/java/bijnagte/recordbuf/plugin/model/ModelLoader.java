package bijnagte.recordbuf.plugin.model;

import bijnagte.recordbuf.codegen.source.JavaKeywords;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.FieldShape.ElementShape;
import bijnagte.recordbuf.plugin.types.ProtoScalar;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import bijnagte.recordbuf.plugin.types.WellKnownType;
import bijnagte.recordbuf.plugin.types.WellKnownTypes;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumDescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumValueDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldOptions;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileOptions;
import com.google.protobuf.DescriptorProtos.MethodDescriptorProto;
import com.google.protobuf.DescriptorProtos.ServiceDescriptorProto;
import com.google.protobuf.DescriptorProtos.SourceCodeInfo;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import org.jspecify.annotations.Nullable;

/**
 * Builds a {@link ProtoFile} model from a {@link FileDescriptorProto}.
 *
 * <p>Scope for type resolution is computed by walking the proto tree manually: a field of type
 * "Foo" inside message {@code a.B.C} resolves against {@code a.B.C.Foo}, {@code a.B.Foo}, {@code
 * a.Foo}, and {@code Foo}.
 *
 * <p>Real {@code oneof{...}} groups are routed out of a message's flat fields into {@link Oneof}
 * entries on {@link Message#oneofs()} (each becomes one nested sealed interface on the generated
 * record), while a proto3-{@code optional} scalar/enum's synthetic oneof is skipped and its member
 * stays a top-level field.
 */
public final class ModelLoader {

  /** Java names a record component cannot take; see {@link #requireFreeComponentName}. */
  private static final Set<String> TAKEN_COMPONENT_NAMES =
      Set.of(
          "builder",
          "clone",
          "finalize",
          "getClass",
          "hashCode",
          "notify",
          "notifyAll",
          "toBuilder",
          "toByteArray",
          "toString",
          "wait");

  private final FileTable table;
  private final String javaPkgOf; // java package of the file being loaded, computed outside

  // Leading doc comments (raw, un-escaped text) keyed by the element's location path in the
  // FileDescriptorProto's source_code_info tree. Populated by load() for the file being loaded;
  // the writers HTML-escape at emit time, so the model stores the user's raw text. Empty by
  // default so the nested load* helpers (which read it) never dereference null.
  private Map<List<Integer>, String> commentPaths = Map.of();
  // Per-file Jackson toggle, ON by default. An absent recordbuf.jackson enables the Jackson JSON
  // surface; only an explicit false opts this file out. A per-field or oneof Jackson knob on an
  // opted-out file fails loud.
  private boolean jacksonEnabled = true;
  // The name of the file being loaded, for error messages. Set by load().
  private String fileName = "";
  // The file's carrier_java_annotation values, converted once by load() for every message.
  private List<JavaAnnotation> carrierAnnotations = List.of();
  private final Relations relations;

  // Option names used in error messages.
  private static final String KEY_JAVA_TYPE = "recordbuf.key_java_type";
  private static final String VALUE_JAVA_TYPE = "recordbuf.value_java_type";
  private static final String CONSTRAINTS = "recordbuf.constraints";
  private static final String JAVA_ANNOTATION = "recordbuf.java_annotation";
  private static final String ONEOF_JAVA_ANNOTATION = "recordbuf.oneof_java_annotation";
  private static final String FIELD_JAVA_ANNOTATION = "recordbuf.field_java_annotation";
  private static final String CARRIER_JAVA_ANNOTATION = "recordbuf.carrier_java_annotation";
  private static final String FLATTEN = "recordbuf.flatten";

  public ModelLoader(FileTable table, String javaPackageForThisFile) {
    this.table = table;
    this.javaPkgOf = javaPackageForThisFile;
    this.relations = new Relations(table);
  }

  public ProtoFile load(FileDescriptorProto descriptor) {
    FileDescriptorProto fdp = ProtoOptions.resolve(descriptor);
    FileOptions options = fdp.getOptions();
    // Index leading comments by source_code_info path up front, so each nested load* helper can
    // attach its target's comment. The file-level location (path []) is never looked up.
    this.commentPaths = indexComments(fdp);
    this.fileName = fdp.getName();
    Boolean jackson = ProtoOptions.jackson(options);
    this.jacksonEnabled = jackson == null || jackson;
    this.carrierAnnotations =
        javaAnnotations(
            CARRIER_JAVA_ANNOTATION,
            "file \"" + fileName + "\"",
            ProtoOptions.carrierJavaAnnotations(options));
    List<Message> topMsgs = new ArrayList<>();
    for (int i = 0; i < fdp.getMessageTypeCount(); i++) {
      DescriptorProto m = fdp.getMessageType(i);
      topMsgs.add(loadMessage(m, /* protoScope= */ scopeRoot(fdp), /* basePath= */ path(4, i)));
    }
    List<Enum> topEnums = new ArrayList<>();
    for (int i = 0; i < fdp.getEnumTypeCount(); i++) {
      EnumDescriptorProto e = fdp.getEnumType(i);
      topEnums.add(loadEnum(e, path(5, i)));
    }
    return ProtoFile.builder()
        .fileName(fdp.getName())
        .protoPackage(fdp.getPackage())
        .javaPackage(javaPkgOf)
        .javaMultipleFiles(fdp.getOptions().getJavaMultipleFiles())
        .messages(topMsgs)
        .enums(topEnums)
        .jackson(jacksonEnabled)
        .featureOptions(featureOptions(options))
        .serviceRequestTypes(serviceRequestTypes(fdp))
        .services(loadServices(fdp))
        .viewNaming(ProtoOptions.viewNaming(options))
        .build();
  }

  private static Map<Feature, Boolean> featureOptions(FileOptions options) {
    Map<Feature, Boolean> explicit = new EnumMap<>(Feature.class);
    for (Feature feature : Feature.values()) {
      Boolean value = feature.fileOption(options);
      if (value != null) {
        explicit.put(feature, value);
      }
    }
    return explicit;
  }

  /**
   * The file's {@code service} declarations for the gRPC bridge. A message type resolves to its
   * generated record through the {@link FileTable}, a well-known type to its native type; a
   * well-known type with no native type ({@code Any}, {@code Struct}, ...) has no Java type, and
   * the bridge fails on it only when it generates stubs for the file.
   */
  private List<Service> loadServices(FileDescriptorProto fdp) {
    List<Service> services = new ArrayList<>();
    for (int i = 0; i < fdp.getServiceCount(); i++) {
      ServiceDescriptorProto service = fdp.getService(i);
      List<Integer> servicePath = path(6, i);
      List<Service.Rpc> rpcs = new ArrayList<>();
      for (int j = 0; j < service.getMethodCount(); j++) {
        MethodDescriptorProto method = service.getMethod(j);
        rpcs.add(
            new Service.Rpc(
                method.getName(),
                Service.Kind.of(method.getClientStreaming(), method.getServerStreaming()),
                rpcMessageType(method.getInputType()),
                rpcMessageType(method.getOutputType()),
                commentAtPath(child(servicePath, 2, j))));
      }
      String fullName =
          fdp.getPackage().isEmpty()
              ? service.getName()
              : fdp.getPackage() + "." + service.getName();
      services.add(
          Service.builder()
              .name(service.getName())
              .fullName(fullName)
              .comment(commentAtPath(servicePath))
              .rpcs(rpcs)
              .build());
    }
    return List.copyOf(services);
  }

  private Service.MessageType rpcMessageType(String rawType) {
    String fqn = rawType.startsWith(".") ? rawType.substring(1) : rawType;
    WellKnownType wkt = WellKnownTypes.resolve(fqn);
    if (wkt != null) {
      return new Service.MessageType(fqn, wkt.isDynamic() ? null : wkt.javaType(), wkt);
    }
    return new Service.MessageType(fqn, referenceType(fqn), null);
  }

  /**
   * The proto FQN (no leading dot) of the request type of every rpc in the file's services, in
   * declaration order and de-duplicated. A well-known request type maps to a scalar, not an input
   * object, so it is skipped.
   */
  private static List<String> serviceRequestTypes(FileDescriptorProto fdp) {
    Set<String> requestTypes = new LinkedHashSet<>();
    for (ServiceDescriptorProto service : fdp.getServiceList()) {
      for (MethodDescriptorProto method : service.getMethodList()) {
        String raw = method.getInputType();
        String fqn = raw.startsWith(".") ? raw.substring(1) : raw;
        if (WellKnownTypes.resolve(fqn) == null) {
          requestTypes.add(fqn);
        }
      }
    }
    return List.copyOf(requestTypes);
  }

  /** The two-element source_code_info path to a top-level message/enum by (fieldNumber, index). */
  private static List<Integer> path(int fieldNumber, int index) {
    return List.of(fieldNumber, index);
  }

  /** Extend a location path one level: the child's fieldNumber and its index within the parent. */
  private static List<Integer> child(List<Integer> parent, int fieldNumber, int index) {
    List<Integer> c = new ArrayList<>(parent.size() + 2);
    c.addAll(parent);
    c.add(fieldNumber);
    c.add(index);
    return c;
  }

  /**
   * Index each {@code source_code_info} location's {@code leading_comments} by its path, skipping
   * locations with no (non-blank) leading comment. {@code leading_detached_comments} is ignored (a
   * detached block does not immediately precede its declaration, matching native).
   */
  private static Map<List<Integer>, String> indexComments(FileDescriptorProto fdp) {
    Map<List<Integer>, String> map = new LinkedHashMap<>();
    for (SourceCodeInfo.Location loc : fdp.getSourceCodeInfo().getLocationList()) {
      if (!loc.hasLeadingComments()) {
        continue;
      }
      String c = loc.getLeadingComments();
      if (c.isBlank()) {
        continue;
      }
      map.put(List.copyOf(loc.getPathList()), c);
    }
    return map;
  }

  /** The raw leading comment for a location path, or {@code null} when none was captured. */
  @Nullable
  private String commentAtPath(List<Integer> p) {
    return commentPaths.get(p);
  }

  private static String scopeRoot(FileDescriptorProto fdp) {
    return fdp.getPackage();
  }

  // --- messages ---

  private Message loadMessage(DescriptorProto m, String protoScope, List<Integer> basePath) {
    // Top-level messages are named in the file's java package; nested messages chain off their
    // parent's type via sub() (the enclosing chain, generics dropped).
    return loadMessageWithParent(
        m, TypeRef.named(javaPkgOf, JavaNames.cap(m.getName())), protoScope, basePath);
  }

  private Message loadMessageWithParent(
      DescriptorProto m, TypeRef.Named type, String protoScope, List<Integer> basePath) {
    if (ProtoOptions.hasProtobufJava(m.getOptions())) {
      throw new IllegalStateException(
          "recordbuf.protobuf_java is set on message \""
              + m.getName()
              + "\" in file \""
              + fileName
              + "\"; use the run-wide proto_mode parameter instead");
    }
    // Real oneof members are routed out of the flat fields list, grouped by their raw oneofIndex.
    // A proto3-optional scalar or enum also carries a synthetic oneofIndex, but its member stays a
    // top-level field: a real oneof member is exactly hasOneofIndex() && !proto3Optional().
    Map<Integer, List<Field>> oneofMembersByIndex = new LinkedHashMap<>();
    List<Field> fields = new ArrayList<>();
    for (int i = 0; i < m.getFieldCount(); i++) {
      // Map-entry fields are not surfaced; the parent's map field stands for them. The raw index i
      // is what source_code_info locations key on, so it is used even when skipping.
      if (isMapEntryDescriptor(m)) {
        continue;
      }
      FieldDescriptorProto raw = m.getField(i);
      Field f = loadField(m, raw, protoScope, child(basePath, 2, i));
      if (raw.hasOneofIndex() && !raw.getProto3Optional()) {
        if (!f.javaAnnotations().isEmpty()) {
          throw new IllegalStateException(
              FIELD_JAVA_ANNOTATION
                  + " is set on oneof member \""
                  + m.getName()
                  + "."
                  + raw.getName()
                  + "\" but the option does not apply to a oneof member; annotate the oneof with "
                  + ONEOF_JAVA_ANNOTATION);
        }
        if (f.flatten()) {
          throw flattenMisuse(f, "a oneof member cannot be flattened");
        }
        // Group by oneofIndex. Top-level fields stay in declaration order in the flat list.
        oneofMembersByIndex.computeIfAbsent(raw.getOneofIndex(), k -> new ArrayList<>()).add(f);
      } else {
        fields.add(f);
      }
    }
    fields = maybeExpandMaps(fields, m, protoScope);
    // Only record components: a oneof member of one of these names compiles.
    fields.forEach(f -> requireFreeComponentName("field", f.name(), f.javaName(), m.getName()));
    // Constraint applicability needs the final field shape, so it runs once maps are expanded (a
    // map is a repeated message field until then). Oneof members are checked alongside.
    fields.forEach(ModelLoader::requireApplicableConstraints);
    fields.forEach(ModelLoader::requireApplicableFlatten);
    oneofMembersByIndex
        .values()
        .forEach(ms -> ms.forEach(ModelLoader::requireApplicableConstraints));

    // One entry per real oneof_decl, in declaration order. A proto3-optional scalar or enum is a
    // synthetic oneof whose only member stays top-level, so it has no routed members and is
    // skipped.
    // A real oneof always has routed members, since proto3 rejects empty groups. protobuf-java does
    // not expose the synthetic flag, so the routed-member test stands in for it.
    List<Oneof> oneofs = new ArrayList<>();
    for (int oi = 0; oi < m.getOneofDeclCount(); oi++) {
      List<Field> members = oneofMembersByIndex.get(oi);
      if (members == null || members.isEmpty()) {
        continue;
      }
      var od = m.getOneofDecl(oi);
      String jsonOneof = ProtoOptions.jsonOneof(od.getOptions());
      if (jsonOneof != null && !jacksonEnabled) {
        throw new IllegalStateException(
            "recordbuf.json_oneof is set on oneof \""
                + od.getName()
                + "\" but the file opts out of the Jackson surface (recordbuf.jackson = false)");
      }
      requireUsableJavaName("oneof", od.getName(), JavaNames.camel(od.getName()), m.getName());
      requireFreeComponentName("oneof", od.getName(), JavaNames.camel(od.getName()), m.getName());
      String ifaceName = JavaNames.cap(JavaNames.camel(od.getName()));
      requireUsableInterfaceName(m, type, od.getName(), ifaceName);
      TypeRef.Named ifaceRef = type.sub(ifaceName);
      oneofs.add(
          Oneof.builder()
              .name(od.getName())
              .iface(ifaceRef)
              .descriptor(od)
              .parentDescriptor(m)
              .members(members)
              .jsonOneof(jsonOneof)
              .javaAnnotations(
                  javaAnnotations(
                      ONEOF_JAVA_ANNOTATION,
                      "oneof \"" + m.getName() + "." + od.getName() + "\"",
                      ProtoOptions.javaAnnotations(od.getOptions())))
              .build());
    }

    List<Message> nestedMsgs = new ArrayList<>();
    for (int j = 0; j < m.getNestedTypeCount(); j++) {
      DescriptorProto nested = m.getNestedType(j); // raw index: source_code_info keys on it
      if (isMapEntryDescriptor(nested)) {
        continue; // don't surface Entry records
      }
      nestedMsgs.add(
          loadMessageWithParent(
              nested,
              type.sub(JavaNames.cap(nested.getName())),
              protoScopeForNested(m, protoScope),
              child(basePath, 3, j)));
    }
    List<Enum> nestedEnums = new ArrayList<>();
    for (int j = 0; j < m.getEnumTypeCount(); j++) {
      EnumDescriptorProto nested = m.getEnumType(j); // raw index: source_code_info keys on it
      nestedEnums.add(loadEnum(nested, child(basePath, 4, j)));
    }
    requireUniqueJavaNames(m.getName(), fields, oneofs);
    Relations.requireUniqueEdges(m.getName(), fields);
    EntityKey entity = ProtoOptions.entity(m.getOptions());
    if (entity != null) {
      relations.requireValidEntity(m, entity);
    }

    return Message.builder()
        .name(m.getName())
        .type(type)
        .fields(fields)
        .nestedMessages(nestedMsgs)
        .nestedEnums(nestedEnums)
        .oneofs(oneofs)
        .deprecated(m.getOptions().getDeprecated())
        .comment(commentAtPath(basePath))
        .interfaces(ProtoOptions.interfaces(m.getOptions()))
        .entity(entity)
        .graphqlUsage(ProtoOptions.graphqlUsage(m.getOptions()))
        .javaAnnotations(
            javaAnnotations(
                JAVA_ANNOTATION,
                "message \"" + m.getName() + "\"",
                ProtoOptions.javaAnnotations(m.getOptions())))
        .carrierAnnotations(carrierAnnotations)
        .view(ProtoOptions.view(m.getOptions()))
        .build();
  }

  /** Converts the values of one annotation option, failing on the first invalid one. */
  private static List<JavaAnnotation> javaAnnotations(
      String option, String element, List<recordbuf.JavaAnnotation> values) {
    List<JavaAnnotation> annotations = new ArrayList<>(values.size());
    for (int i = 0; i < values.size(); i++) {
      annotations.add(JavaAnnotation.from(option, element, i + 1, values.get(i)));
    }
    return List.copyOf(annotations);
  }

  /**
   * Fails generation when a field or oneof would become a record component named by a Java reserved
   * word ({@code default}, {@code package}, ...): the component name is spliced into the generated
   * source as an identifier, so the output could not compile.
   */
  private void requireUsableJavaName(
      String kind, String protoName, String javaName, String messageName) {
    if (JavaKeywords.isReserved(javaName)) {
      throw new IllegalArgumentException(
          fileName
              + ": message "
              + messageName
              + ": "
              + kind
              + " \""
              + protoName
              + "\" maps to the Java name \""
              + javaName
              + "\", a reserved word in Java; rename the "
              + kind
              + " (a field keeps its JSON name through json_name)");
    }
  }

  /**
   * Fails generation when a field or oneof would become a record component whose name the record
   * already uses: a component Java forbids (JLS 8.10.3), or one whose accessor would clash with a
   * generated no-argument method. The record writer checks the carrier components.
   */
  private void requireFreeComponentName(
      String kind, String protoName, String javaName, String messageName) {
    if (TAKEN_COMPONENT_NAMES.contains(javaName)) {
      throw new IllegalArgumentException(
          fileName
              + ": message "
              + messageName
              + ": "
              + kind
              + " \""
              + protoName
              + "\" maps to the Java name \""
              + javaName
              + "\", which the generated record already uses; rename the "
              + kind
              + " (a field keeps its JSON name through json_name)");
    }
  }

  /**
   * Fails generation when a oneof's sealed interface, nested in the record, would take a name Java
   * does not allow there: that of the record or a record enclosing it (JLS 8.1), of a nested
   * message or enum, or of the record's {@code Builder}.
   */
  private void requireUsableInterfaceName(
      DescriptorProto owner, TypeRef.Named type, String oneofName, String ifaceName) {
    String enclosing = type.fqn().substring(javaPkgOf.isEmpty() ? 0 : javaPkgOf.length() + 1);
    boolean taken =
        ifaceName.equals("Builder")
            || Arrays.asList(enclosing.split("\\.")).contains(ifaceName)
            || owner.getNestedTypeList().stream()
                .anyMatch(n -> JavaNames.cap(n.getName()).equals(ifaceName))
            || owner.getEnumTypeList().stream()
                .anyMatch(e -> JavaNames.cap(e.getName()).equals(ifaceName));
    if (taken) {
      throw new IllegalArgumentException(
          fileName
              + ": message "
              + owner.getName()
              + ": oneof \""
              + oneofName
              + "\" needs a nested Java interface named \""
              + ifaceName
              + "\", which clashes with a message, enum or Builder of the same name;"
              + " rename the oneof");
    }
  }

  /**
   * Fails generation when two fields of one message share a Java name. protoc rejects a JSON-name
   * clash, but not a clash after {@link JavaNames#component(String)} lowers an upper-case start
   * (for example {@code FieldName8} and {@code fieldName8}). Oneof members count too: they are
   * fields of the message.
   */
  private static void requireUniqueJavaNames(
      String messageName, List<Field> fields, List<Oneof> oneofs) {
    List<Field> all = new ArrayList<>(fields);
    for (Oneof oneof : oneofs) {
      all.addAll(oneof.members());
    }
    Map<String, Field> byJavaName = new LinkedHashMap<>();
    for (Field f : all) {
      Field earlier = byJavaName.putIfAbsent(f.javaName(), f);
      if (earlier != null) {
        throw new IllegalStateException(
            "message "
                + messageName
                + ": fields \""
                + earlier.name()
                + "\" and \""
                + f.name()
                + "\" both map to the Java name \""
                + f.javaName()
                + "\"; rename one of them");
      }
    }
  }

  private static String protoScopeForNested(DescriptorProto m, String protoScope) {
    return protoScope.isBlank() ? m.getName() : protoScope + "." + m.getName();
  }

  /**
   * Walk the field list of a message and turn "repeated FooEntry" fields with map_entry=true into
   * Field(K,V) MAP fields.
   */
  private List<Field> maybeExpandMaps(
      List<Field> fields, DescriptorProto owner, String protoScope) {
    List<Field> result = new ArrayList<>(fields.size());
    for (Field f : fields) {
      FieldShape shape = f.shape();
      if (shape instanceof FieldShape.Map) {
        result.add(f); // already a map — keep
        continue;
      }
      // Only a generated message can be a map entry; a well-known type is looked up as before.
      String messageFqn =
          switch (shape) {
            case FieldShape.Message message -> message.protoFqn();
            case FieldShape.Wkt wkt -> wkt.wkt().fqn();
            case FieldShape.Scalar _, FieldShape.Enum _, FieldShape.Map _ -> null;
          };
      // The map key/value format options are not part of a non-map shape: read them off the
      // descriptor.
      FieldOptions options = rawFieldOptions(owner, f);
      if (messageFqn == null) {
        rejectMapJavaTypes(f, options);
        result.add(f);
        continue;
      }
      // Look up the field's message type in the owner's nested types.
      DescriptorProto entry = findNestedMessage(owner, messageFqn);
      if (entry != null && entry.getOptions().getMapEntry() && entry.getFieldCount() == 2) {
        result.add(buildMapField(f, options, entry, protoScope));
        continue;
      }
      rejectMapJavaTypes(f, options);
      result.add(f);
    }
    return result;
  }

  private static FieldOptions rawFieldOptions(DescriptorProto owner, Field f) {
    for (FieldDescriptorProto raw : owner.getFieldList()) {
      if (raw.getNumber() == f.number()) {
        return raw.getOptions();
      }
    }
    throw new IllegalStateException(
        "field " + f.name() + " has no descriptor in message " + owner.getName());
  }

  private static @Nullable DescriptorProto findNestedMessage(
      DescriptorProto owner, String typeUrl) {
    // typeUrl may be a fully-qualified proto FQN or just a short name. We
    // only care about the last segment because the Entry message is always
    // a direct nested type of `owner`.
    String shortName = shortName(typeUrl);
    for (DescriptorProto nested : owner.getNestedTypeList()) {
      if (nested.getName().equalsIgnoreCase(shortName)) {
        return nested;
      }
    }
    return null;
  }

  private static String shortName(String typeUrl) {
    int dot = typeUrl.lastIndexOf('.');
    String s = dot < 0 ? typeUrl : typeUrl.substring(dot + 1);
    return s.startsWith(".") ? s.substring(1) : s;
  }

  private Field buildMapField(
      Field synthetic, FieldOptions options, DescriptorProto entry, String protoScope) {
    // entry.field(0) = key, entry.field(1) = value
    FieldDescriptorProto keyP = entry.getField(0);
    FieldDescriptorProto valP = entry.getField(1);
    // Store the proto type name (e.g. "int32", "string") for a scalar key or value, not the Java
    // type. The codec needs it to pick the wire scalar: int32, uint32 and sint32 are all int in
    // Java but differ on the wire. A message or enum value is stored as its resolved proto FQN.
    String keyProtoType = mapMemberProtoType(keyP, typeScope(entry, protoScope));
    String valProtoType = mapMemberProtoType(valP, typeScope(entry, protoScope));
    String keyJavaType = ProtoOptions.keyJavaType(options);
    String valueJavaType = ProtoOptions.valueJavaType(options);
    if (keyJavaType != null && !"string".equals(keyProtoType)) {
      throw new IllegalStateException(
          KEY_JAVA_TYPE
              + " is set on field \""
              + synthetic.name()
              + "\" but the option applies only to a map with `string` keys (the key is "
              + keyProtoType
              + ")");
    }
    if (valueJavaType != null && !(isScalar(valP.getType()) && "string".equals(valProtoType))) {
      throw new IllegalStateException(
          VALUE_JAVA_TYPE
              + " is set on field \""
              + synthetic.name()
              + "\" but the option applies only to a map with `string` values (the value is "
              + valProtoType
              + ")");
    }
    // The map keeps the synthetic field's name, comment and deprecation: those come from the field
    // loadField already built, not from defaults.
    return Field.builder()
        .name(synthetic.name())
        .javaName(synthetic.javaName())
        .number(synthetic.number())
        .label(FieldLabel.OPTIONAL)
        .shape(
            new FieldShape.Map(
                new FieldShape.Scalar(ProtoScalar.of(keyProtoType), keyJavaType),
                mapValueShape(valP.getType(), valProtoType, valueJavaType)))
        .type(
            TypeRefs.MAP.withGenerics(
                keyJavaType != null ? TypeRef.of(keyJavaType) : TypeRef.boxedFor(keyProtoType),
                valueJavaType != null
                    ? TypeRef.of(valueJavaType)
                    : mapValueType(valP.getType(), valProtoType)))
        .comment(synthetic.comment())
        .deprecated(synthetic.deprecated())
        .jacksonFormat(synthetic.jacksonFormat())
        .jsonName(synthetic.jsonName())
        .constraints(synthetic.constraints())
        .javaAnnotations(synthetic.javaAnnotations())
        .flatten(synthetic.flatten())
        .build();
  }

  /** A map key/value format option on a field that is not a map is an authoring error. */
  private static void rejectMapJavaTypes(Field f, FieldOptions options) {
    if (ProtoOptions.keyJavaType(options) != null) {
      throw new IllegalStateException(
          KEY_JAVA_TYPE + " is set on field \"" + f.name() + "\" which is not a map");
    }
    if (ProtoOptions.valueJavaType(options) != null) {
      throw new IllegalStateException(
          VALUE_JAVA_TYPE + " is set on field \"" + f.name() + "\" which is not a map");
    }
  }

  /**
   * The Java type of a map entry's value, resolved the way a singular field's type is: a message or
   * enum to the referenced type, {@code bytes} to the runtime {@code Bytes}, a scalar to its boxed
   * type. {@code valueProtoType} is the value's proto scalar name or resolved type FQN.
   */
  private TypeRef mapValueType(FieldDescriptorProto.Type valueType, String valueProtoType) {
    if (isScalar(valueType)) {
      return scalarReference(ProtoScalar.of(valueProtoType));
    }
    return referenceType(valueProtoType);
  }

  private static ElementShape mapValueShape(
      FieldDescriptorProto.Type valueType, String valueProtoType, @Nullable String formatJavaType) {
    return switch (valueType) {
      case TYPE_MESSAGE, TYPE_GROUP -> messageShape(valueProtoType);
      case TYPE_ENUM -> new FieldShape.Enum(valueProtoType);
      default -> new FieldShape.Scalar(ProtoScalar.of(valueProtoType), formatJavaType);
    };
  }

  /** A well-known type is its own shape; every other message is a generated one. */
  private static ElementShape messageShape(String protoFqn) {
    WellKnownType wkt = WellKnownTypes.resolve(protoFqn);
    return wkt != null ? new FieldShape.Wkt(wkt) : new FieldShape.Message(protoFqn);
  }

  /**
   * The proto type name of a map entry's key/value field: the bare scalar name (e.g. "int32",
   * "string") for scalars, or the resolved proto FQN for a message/enum value.
   */
  private String mapMemberProtoType(FieldDescriptorProto f, String protoScope) {
    if (isScalar(f.getType())) {
      return scalarTypeName(f.getType());
    }
    return resolveType(f.getTypeName(), protoScope);
  }

  private static String typeScope(DescriptorProto entry, String protoScope) {
    // The entry message's own scope: protoScope + "." + entry.name().
    return join(protoScope, entry.getName());
  }

  /** Resolve a proto type name into a fully-qualified proto FQN. */
  private String resolveType(String raw, String protoScope) {
    if (raw == null || raw.isBlank()) {
      return raw;
    }
    if (raw.startsWith(".")) {
      return raw.substring(1);
    }
    // Innermost enclosing scope first, then each outer scope, then the root.
    List<String> scopes = new ArrayList<>();
    String[] parts = protoScope.split("\\.");
    scopes.add(protoScope);
    for (int i = parts.length; i > 0; i--) {
      scopes.add(String.join(".", Arrays.copyOfRange(parts, 0, i)));
    }
    scopes.add("");
    for (String sc : scopes) {
      String cand = sc.isEmpty() ? raw : sc + "." + raw;
      if (table.javaFqn(cand) != null) {
        return cand;
      }
    }
    // Not declared in the request: fall back to the innermost scope.
    return protoScope.isEmpty() ? raw : protoScope + "." + raw;
  }

  // --- enums ---

  /**
   * Builds an enum's constants. Values that upper-case to the same constant name share a number
   * (protoc enforces this, and only under {@code allow_alias}), so they become one constant at the
   * first value's position. The other spellings are recorded as its aliases, which Jackson reads.
   */
  private Enum loadEnum(EnumDescriptorProto e, List<Integer> basePath) {
    Map<String, List<Integer>> valueIndexesByConstant = new LinkedHashMap<>();
    for (int i = 0; i < e.getValueCount(); i++) {
      valueIndexesByConstant
          .computeIfAbsent(JavaNames.snakeUpper(e.getValue(i).getName()), k -> new ArrayList<>())
          .add(i);
    }
    List<Enum.EnumConstant> cs = new ArrayList<>();
    for (Map.Entry<String, List<Integer>> group : valueIndexesByConstant.entrySet()) {
      String constantName = group.getKey();
      List<Integer> indexes = group.getValue();
      EnumValueDescriptorProto first = e.getValue(indexes.get(0));
      List<String> aliases =
          indexes.size() == 1
              ? List.of()
              : indexes.stream()
                  .map(i -> e.getValue(i).getName())
                  .filter(spelling -> !spelling.equals(constantName))
                  .toList();
      cs.add(
          Enum.EnumConstant.builder()
              .name(constantName)
              .number(first.getNumber())
              .deprecated(first.getOptions().getDeprecated())
              .comment(commentAtPath(child(basePath, 2, indexes.get(0))))
              .aliases(aliases)
              .build());
    }
    return Enum.builder()
        .name(e.getName())
        .constants(cs)
        .deprecated(e.getOptions().getDeprecated())
        .comment(commentAtPath(basePath))
        .interfaces(ProtoOptions.interfaces(e.getOptions()))
        .build();
  }

  // --- fields ---

  private Field loadField(
      DescriptorProto owner, FieldDescriptorProto f, String protoScope, List<Integer> path) {
    String javaName = JavaNames.component(f.getName());
    requireUsableJavaName("field", f.getName(), javaName, owner.getName());
    FieldLabel label = label(f.getLabel());

    String typeUrl =
        switch (f.getType()) {
          case TYPE_MESSAGE, TYPE_GROUP, TYPE_ENUM -> resolveType(f.getTypeName(), protoScope);
          default -> scalarTypeName(f.getType());
        };

    Object defaultVal = extractDefault(f);
    // proto3Optional carries only the optional keyword. Presence is decided by Field.isNullable(),
    // which also treats singular messages as present and repeated or map fields as always
    // defaulted.
    // The label must not be folded in: in proto3 every singular field is LABEL_OPTIONAL, so that
    // would
    // mark plain scalars as present-able.
    boolean proto3Opt = f.getProto3Optional();
    // Per-field temporal rendering for a Timestamp or Duration (recordbuf.jackson_format).
    JacksonTemporalFormat jacksonFormat = ProtoOptions.jacksonFormat(f.getOptions());
    if (jacksonFormat != null && !jacksonEnabled) {
      throw new IllegalStateException(
          "recordbuf.jackson_format is set on field \""
              + f.getName()
              + "\" but the file opts out of the Jackson surface (recordbuf.jackson = false)");
    }
    // (recordbuf.json_ignored) was removed in v0.4.0; its tag (50007) is reserved. A descriptor
    // built against an older recordbuf_options.proto still carries it as an unknown field, so fail
    // loud with the migration story instead of silently dropping the setting.
    if (f.getOptions().getUnknownFields().hasField(50007)) {
      throw new IllegalStateException(
          "recordbuf.json_ignored was removed in v0.4.0: field \""
              + f.getName()
              + "\" still sets it. The field is on every surface now; remove the option and, if it"
              + " held a secret, move it to a separate message");
    }
    // json_name is validated against the file's Jackson toggle; it defaults to the proto3 JSON
    // mapping (the camelCased field name) when the option is absent.
    String jsonNameOpt = ProtoOptions.jsonName(f.getOptions());
    if (!jsonNameOpt.isEmpty() && !jacksonEnabled) {
      throw new IllegalStateException(
          "recordbuf.json_name is set on field \""
              + f.getName()
              + "\" but the file opts out of the Jackson surface (recordbuf.jackson = false)");
    }
    // A string field (singular or repeated) may hold a named Java type (recordbuf.java_type). Oneof
    // members take the same path; the oneof's own presence stays on the oneof component.
    String javaType = ProtoOptions.javaType(f.getOptions());
    if (javaType != null && javaType.isEmpty()) {
      throw new IllegalStateException(
          "recordbuf.java_type is set on field \""
              + f.getName()
              + "\" with an empty value; it must name a fully-qualified Java type");
    }
    String mapKeyJavaType = ProtoOptions.keyJavaType(f.getOptions());
    String mapValueJavaType = ProtoOptions.valueJavaType(f.getOptions());
    requireNonEmptyMapJavaType(f.getName(), KEY_JAVA_TYPE, mapKeyJavaType);
    requireNonEmptyMapJavaType(f.getName(), VALUE_JAVA_TYPE, mapValueJavaType);
    ElementShape element = elementShape(f.getType(), typeUrl, javaType);
    if (javaType != null
        && !(element instanceof FieldShape.Scalar scalar && scalar.proto() == ProtoScalar.STRING)) {
      String shape =
          switch (element) {
            case FieldShape.Scalar scalar -> scalar.proto().protoName();
            case FieldShape.Enum _ -> "enum";
            case FieldShape.Message _, FieldShape.Wkt _ -> "message";
          };
      throw new IllegalStateException(
          "recordbuf.java_type is set on field \""
              + f.getName()
              + "\" but the option applies only to `string` fields (the field is "
              + shape
              + ")");
    }
    String jsonName = !jsonNameOpt.isEmpty() ? jsonNameOpt : JavaNames.camel(f.getName());
    // recordbuf.ref is validated whether or not a bridge is on, because a relationship is model
    // metadata.
    Relations.RefOption refOption = ProtoOptions.ref(f.getOptions());
    Ref ref =
        refOption == null
            ? null
            : relations.resolveRef(owner, f, refOption, resolveType(refOption.type(), protoScope));
    return Field.builder()
        .name(f.getName())
        .javaName(javaName)
        .number(f.getNumber())
        .label(label)
        .shape(element)
        .type(fieldType(element, typeUrl, label, proto3Opt, javaType))
        .proto3Optional(proto3Opt)
        .defaultValue(defaultVal)
        .comment(commentAtPath(path))
        .deprecated(f.getOptions().getDeprecated())
        .jacksonFormat(jacksonFormat)
        .jsonName(jsonName)
        .unpacked(
            label == FieldLabel.REPEATED
                && f.getOptions().hasPacked()
                && !f.getOptions().getPacked())
        .constraints(ProtoOptions.fieldConstraints(f))
        .ref(ref)
        .javaAnnotations(
            javaAnnotations(
                FIELD_JAVA_ANNOTATION,
                "field \"" + owner.getName() + "." + f.getName() + "\"",
                ProtoOptions.javaAnnotations(f.getOptions())))
        .flatten(ProtoOptions.flatten(f.getOptions()))
        .build();
  }

  private static ElementShape elementShape(
      FieldDescriptorProto.Type type, String typeUrl, @Nullable String javaType) {
    return switch (type) {
      case TYPE_MESSAGE, TYPE_GROUP -> messageShape(typeUrl);
      case TYPE_ENUM -> new FieldShape.Enum(typeUrl);
      default -> new FieldShape.Scalar(ProtoScalar.of(typeUrl), javaType);
    };
  }

  private static final Set<ProtoScalar> SIGNED_INTEGER_TYPES =
      EnumSet.of(
          ProtoScalar.INT32,
          ProtoScalar.INT64,
          ProtoScalar.SINT32,
          ProtoScalar.SINT64,
          ProtoScalar.SFIXED32,
          ProtoScalar.SFIXED64);
  private static final Set<ProtoScalar> SIGNED_NUMERIC_TYPES =
      EnumSet.of(
          ProtoScalar.INT32,
          ProtoScalar.INT64,
          ProtoScalar.SINT32,
          ProtoScalar.SINT64,
          ProtoScalar.SFIXED32,
          ProtoScalar.SFIXED64,
          ProtoScalar.FLOAT,
          ProtoScalar.DOUBLE);

  /**
   * Fails generation when a constraint does not fit the field's shape or, for {@code items}, {@code
   * keys} and {@code values}, the element's: a single value's constraint on a collection, a string
   * constraint on a non-string, a numeric one on a non-number, a temporal one on a non-Timestamp,
   * {@code valid} on a non-message, and malformed {@code size} or {@code pattern} parameters.
   */
  private static void requireApplicableConstraints(Field f) {
    Constraints c = f.constraints();
    if (c == null) {
      return;
    }
    FieldShape shape = f.shape();
    boolean map = shape instanceof FieldShape.Map;
    requireApplicableConstraints(f, "", c, shape, !f.isRepeated() && !map);
    if (c.items() != null) {
      if (map || !f.isRepeated()) {
        throw constraintMisuse(f, "items", "it applies only to a repeated field");
      }
      requireApplicableElement(f, "items", c.items(), shape);
    }
    if (c.keys() != null) {
      requireApplicableElement(f, "keys", c.keys(), requireMap(f, "keys").key());
    }
    if (c.values() != null) {
      requireApplicableElement(f, "values", c.values(), requireMap(f, "values").value());
    }
  }

  private static FieldShape.Map requireMap(Field f, String member) {
    if (f.shape() instanceof FieldShape.Map map) {
      return map;
    }
    throw constraintMisuse(f, member, "it applies only to a map field");
  }

  /** Checks the constraints on an element as those of a singular field of the element's type. */
  private static void requireApplicableElement(
      Field f, String member, Constraints c, FieldShape shape) {
    String prefix = member + ".";
    if (c.notNull()) {
      throw constraintMisuse(f, prefix + "not_null", "an element is always present");
    }
    if (c.valid()) {
      throw constraintMisuse(
          f, prefix + "valid", "valid on the field itself already cascades to its elements");
    }
    if (c.items() != null || c.keys() != null || c.values() != null) {
      throw constraintMisuse(f, member, "an element is not itself a repeated or map field");
    }
    requireApplicableConstraints(f, prefix, c, shape, true);
  }

  /**
   * Checks {@code c} against one shape.
   *
   * @param prefix what goes before a member's name in an error: empty for the field's own
   *     constraints, {@code items.} and the like for an element's
   * @param singular whether the constraints are on a single value rather than on a collection
   */
  private static void requireApplicableConstraints(
      Field f, String prefix, Constraints c, FieldShape shape, boolean singular) {
    boolean plainStringValue =
        singular
            && shape instanceof FieldShape.Scalar scalar
            && scalar.proto() == ProtoScalar.STRING
            && scalar.formatJavaType() == null;
    if (!singular) {
      String element = null;
      if (c.notNull()) {
        element = "not_null";
      } else if (c.notBlank()) {
        element = "not_blank";
      } else if (c.min() != null) {
        element = "min";
      } else if (c.max() != null) {
        element = "max";
      } else if (c.pattern() != null) {
        element = "pattern";
      } else if (c.email()) {
        element = "email";
      } else if (c.positive()) {
        element = "positive";
      } else if (c.past()) {
        element = "past";
      } else if (c.future()) {
        element = "future";
      }
      if (element != null) {
        throw constraintMisuse(
            f,
            element,
            "a repeated or map field takes only not_empty, size and valid; constrain what it holds"
                + " with items, or keys and values");
      }
    }
    if (c.notBlank() && !plainStringValue) {
      throw constraintMisuse(
          f, prefix + "not_blank", "it applies only to a singular `string` field");
    }
    if (c.pattern() != null && !plainStringValue) {
      throw constraintMisuse(f, prefix + "pattern", "it applies only to a singular `string` field");
    }
    if (c.email() && !plainStringValue) {
      throw constraintMisuse(f, prefix + "email", "it applies only to a singular `string` field");
    }
    if (c.notEmpty() && singular && !plainStringValue) {
      throw constraintMisuse(
          f, prefix + "not_empty", "it applies only to a `string`, repeated or map field");
    }
    if (c.hasSize() && singular && !plainStringValue) {
      throw constraintMisuse(
          f, prefix + "size", "it applies only to a `string`, repeated or map field");
    }
    boolean signedInteger =
        singular
            && shape instanceof FieldShape.Scalar integer
            && SIGNED_INTEGER_TYPES.contains(integer.proto());
    if (c.min() != null && !signedInteger) {
      throw constraintMisuse(f, prefix + "min", "it applies only to a signed integer field");
    }
    if (c.max() != null && !signedInteger) {
      throw constraintMisuse(f, prefix + "max", "it applies only to a signed integer field");
    }
    boolean signedNumeric =
        singular
            && shape instanceof FieldShape.Scalar number
            && SIGNED_NUMERIC_TYPES.contains(number.proto());
    if (c.positive() && !signedNumeric) {
      throw constraintMisuse(f, prefix + "positive", "it applies only to a signed numeric field");
    }
    boolean timestamp =
        singular && shape instanceof FieldShape.Wkt wkt && wkt.wkt() == WellKnownType.TIMESTAMP;
    if (c.past() && !timestamp) {
      throw constraintMisuse(
          f, prefix + "past", "it applies only to a google.protobuf.Timestamp field");
    }
    if (c.future() && !timestamp) {
      throw constraintMisuse(
          f, prefix + "future", "it applies only to a google.protobuf.Timestamp field");
    }
    if (c.valid() && !holdsMessage(shape)) {
      throw constraintMisuse(
          f,
          prefix + "valid",
          "it applies only to a message field, a repeated message or a map of messages");
    }
    Integer sizeMin = c.sizeMin();
    Integer sizeMax = c.sizeMax();
    if ((sizeMin != null && sizeMin < 0) || (sizeMax != null && sizeMax < 0)) {
      throw constraintMisuse(f, prefix + "size", "its bounds must not be negative");
    }
    if (sizeMin != null && sizeMax != null && sizeMin > sizeMax) {
      throw constraintMisuse(
          f, prefix + "size", "min (" + sizeMin + ") is greater than max (" + sizeMax + ")");
    }
    String pattern = c.pattern();
    if (pattern != null) {
      if (pattern.isEmpty()) {
        throw constraintMisuse(f, prefix + "pattern", "its regexp is empty");
      }
      try {
        Pattern.compile(pattern);
      } catch (PatternSyntaxException e) {
        throw constraintMisuse(
            f, prefix + "pattern", "its regexp does not compile: " + e.getDescription());
      }
    }
  }

  /** Whether a field of this shape holds messages: itself, or for a map its values. */
  private static boolean holdsMessage(FieldShape shape) {
    return switch (shape) {
      case FieldShape.Message _, FieldShape.Wkt _ -> true;
      case FieldShape.Scalar _, FieldShape.Enum _ -> false;
      case FieldShape.Map map -> holdsMessage(map.value());
    };
  }

  private static IllegalStateException constraintMisuse(Field f, String constraint, String why) {
    return new IllegalStateException(
        CONSTRAINTS + " " + constraint + " is set on field \"" + f.name() + "\" but " + why);
  }

  /**
   * Fails generation when {@code recordbuf.flatten} is set on a field that is not a singular
   * generated message: a repeated or map field, or a scalar, enum or well-known-type field. A oneof
   * member is rejected where the members are routed.
   */
  private static void requireApplicableFlatten(Field f) {
    if (!f.flatten()) {
      return;
    }
    switch (f.shape()) {
      case FieldShape.Map _ -> throw flattenMisuse(f, "a map field cannot be flattened");
      case FieldShape.Message _ -> {
        if (f.isRepeated()) {
          throw flattenMisuse(f, "a repeated field cannot be flattened");
        }
      }
      case FieldShape.Scalar scalar -> throw flattenNonMessage(f, scalar.proto().protoName());
      case FieldShape.Enum _ -> throw flattenNonMessage(f, "enum");
      case FieldShape.Wkt wkt -> throw flattenNonMessage(f, wkt.wkt().fqn());
    }
  }

  private static IllegalStateException flattenNonMessage(Field f, String kind) {
    return flattenMisuse(
        f, "it applies only to a singular message field (the field is " + kind + ")");
  }

  private static IllegalStateException flattenMisuse(Field f, String why) {
    return new IllegalStateException(FLATTEN + " is set on field \"" + f.name() + "\" but " + why);
  }

  private static void requireNonEmptyMapJavaType(
      String fieldName, String optionName, @Nullable String value) {
    if (value != null && value.isEmpty()) {
      throw new IllegalStateException(
          optionName
              + " is set on field \""
              + fieldName
              + "\" with an empty value; it must name a fully-qualified Java type");
    }
  }

  private static FieldLabel label(FieldDescriptorProto.Label raw) {
    return switch (raw) {
      case LABEL_OPTIONAL -> FieldLabel.OPTIONAL;
      case LABEL_REQUIRED -> FieldLabel.REQUIRED;
      case LABEL_REPEATED -> FieldLabel.REPEATED;
      default -> FieldLabel.OPTIONAL;
    };
  }

  // --- scalar / type helpers ---

  /** Returns the lowercased proto type name for a scalar, e.g. "int32". */
  static String scalarTypeName(FieldDescriptorProto.Type t) {
    // Strip the TYPE_ prefix of the protobuf enum constant.
    String n = t.name();
    if (n.startsWith("TYPE_")) {
      n = n.substring(5);
    }
    return n.toLowerCase(Locale.ROOT);
  }

  static boolean isScalar(FieldDescriptorProto.Type t) {
    return switch (t) {
      case TYPE_DOUBLE,
          TYPE_FLOAT,
          TYPE_INT32,
          TYPE_INT64,
          TYPE_UINT32,
          TYPE_UINT64,
          TYPE_SINT32,
          TYPE_SINT64,
          TYPE_FIXED32,
          TYPE_FIXED64,
          TYPE_SFIXED32,
          TYPE_SFIXED64,
          TYPE_BOOL,
          TYPE_STRING,
          TYPE_BYTES ->
          true;
      default -> false;
    };
  }

  private static @Nullable Object extractDefault(FieldDescriptorProto f) {
    if (f.getType() == FieldDescriptorProto.Type.TYPE_STRING) {
      return f.hasDefaultValue() ? f.getDefaultValue() : "";
    }
    if (f.getType() == FieldDescriptorProto.Type.TYPE_BYTES) {
      return f.hasDefaultValue() ? f.getDefaultValue() : "";
    }
    if (f.getType() == FieldDescriptorProto.Type.TYPE_BOOL) {
      return f.hasDefaultValue() ? Boolean.parseBoolean(f.getDefaultValue()) : false;
    }
    return null;
  }

  private static boolean isMapEntryDescriptor(DescriptorProto m) {
    return m.getOptions().getMapEntry();
  }

  private static String join(String a, String b) {
    if (a == null || a.isBlank()) {
      return b == null ? "" : b;
    }
    if (b == null || b.isBlank()) {
      return a;
    }
    return a + "." + b;
  }

  // --- field Java-type derivation ---------------------------------------------

  /**
   * The field's Java type as a {@link TypeRef}: a scalar token maps to its primitive form (or its
   * boxed/reference form when the field carries presence); a message/enum to the referenced type's
   * fully-typed {@link TypeRef.Named}; a well-known type to its native Java type; a repeated field
   * to a list of its element type. A format field ({@code javaType} present) holds the verbatim
   * named type — or a list of it when repeated — with the wire staying the {@code string} token
   * ({@code typeUrl} is unchanged); a map field is a record component, so its value stays a string
   * — read it from the typeUrl token.
   */
  private TypeRef fieldType(
      ElementShape shape,
      String typeUrl,
      FieldLabel label,
      boolean proto3Optional,
      @Nullable String javaType) {
    if (javaType != null) {
      return label == FieldLabel.REPEATED
          ? TypeRefs.LIST.withGenerics(TypeRef.of(javaType))
          : TypeRef.of(javaType);
    }
    boolean presence = label != FieldLabel.REPEATED && proto3Optional;
    TypeRef element =
        switch (shape) {
          case FieldShape.Scalar s -> scalarElement(s.proto(), presence);
          case FieldShape.Message _, FieldShape.Enum _, FieldShape.Wkt _ -> referenceType(typeUrl);
        };
    if (label == FieldLabel.REPEATED) {
      // A list element is always a reference type (boxed scalar or the referenced class).
      TypeRef listElement =
          shape instanceof FieldShape.Scalar s ? scalarReference(s.proto()) : element;
      return TypeRefs.LIST.withGenerics(listElement);
    }
    return element;
  }

  /**
   * The reference form of a proto scalar: the boxed {@code java.lang.*} type, {@code String}, or
   * the runtime {@code Bytes} class.
   */
  static TypeRef scalarReference(ProtoScalar scalar) {
    return switch (scalar) {
      case INT32, UINT32, FIXED32, SFIXED32, SINT32 -> TypeRef.INTEGER;
      case INT64, UINT64, FIXED64, SFIXED64, SINT64 -> TypeRef.LONG;
      case FLOAT -> TypeRef.FLOAT;
      case DOUBLE -> TypeRef.DOUBLE;
      case BOOL -> TypeRef.BOOLEAN;
      case STRING -> TypeRef.STRING;
      case BYTES -> TypeRefs.BYTES;
    };
  }

  /**
   * The singular-scalar component form: the primitive keyword when the field carries no presence,
   * otherwise the reference form (a present-able component boxes).
   */
  private static TypeRef scalarElement(ProtoScalar scalar, boolean presence) {
    TypeRef reference = scalarReference(scalar);
    if (presence) {
      return reference;
    }
    return switch (scalar) {
      case INT32, UINT32, FIXED32, SFIXED32, SINT32 -> TypeRef.Primitive.INT;
      case INT64, UINT64, FIXED64, SFIXED64, SINT64 -> TypeRef.Primitive.LONG;
      case FLOAT -> TypeRef.Primitive.FLOAT;
      case DOUBLE -> TypeRef.Primitive.DOUBLE;
      case BOOL -> TypeRef.Primitive.BOOLEAN;
      case STRING, BYTES -> reference; // string/bytes are reference types either way
    };
  }

  /**
   * The Java type for a message/enum field: a well-known type's native Java type, otherwise the
   * referenced record/enum's fully-typed {@link TypeRef.Named} (its declaring java package plus
   * nesting chain, resolved through the {@link FileTable}).
   */
  private TypeRef referenceType(String typeUrl) {
    WellKnownType wkt = WellKnownTypes.resolve(typeUrl);
    if (wkt != null) {
      if (wkt.isDynamic()) {
        // The dynamic WKTs have no native Java type. They resolve only on a Jackson-enabled file,
        // where the component is the WKT's Jackson node type. With recordbuf.jackson = false,
        // generation fails. Any resolves like the rest of the family, as a JsonNode carrying
        // {typeUrl, value}.
        // NullValue is not supported: it is a zero-arity enum whose node would always be JSON null.
        if (wkt == WellKnownType.NULL_VALUE) {
          throw new IllegalStateException(
              "well-known type "
                  + typeUrl
                  + " is not supported"
                  + (jacksonEnabled
                      ? ""
                      : " (and the file opts out of the Jackson surface with recordbuf.jackson = false)"));
        }
        if (!jacksonEnabled) {
          throw new IllegalStateException(
              "well-known type "
                  + typeUrl
                  + " has no native Java type and the file opts out of the Jackson surface; "
                  + "remove the recordbuf.jackson = false opt-out to use it as a Jackson node");
        }
        return Objects.requireNonNull(
            wkt.nodeType(), "dynamic WKT " + typeUrl + " has no node type");
      }
      return Objects.requireNonNull(
          wkt.javaType(),
          "well-known type " + typeUrl + " has no native Java type; generation cannot proceed");
    }
    String javaFqn = table.javaFqn(typeUrl);
    if (javaFqn == null) {
      // The type is not declared in the request: anchor it in this file's java package so the
      // name still renders (a reference that will not resolve at compile time anyway).
      return namedFromFqn(join(javaPkgOf, typeUrl), javaPkgOf);
    }
    String pkg = table.javaPackageOf(javaFqn);
    return namedFromFqn(javaFqn, pkg == null ? javaPkgOf : pkg);
  }

  /**
   * Split a java FQN into a {@link TypeRef.Named}: the package, the enclosing-type chain (all but
   * the last segment), and the short name.
   */
  private static TypeRef.Named namedFromFqn(String fqn, String pkg) {
    String rest =
        !pkg.isEmpty() && fqn.startsWith(pkg + ".") ? fqn.substring(pkg.length() + 1) : fqn;
    String[] parts = rest.split("\\.");
    List<String> enclosing = Arrays.stream(parts, 0, parts.length - 1).toList();
    return new TypeRef.Named(pkg, enclosing, parts[parts.length - 1], List.of());
  }
}
