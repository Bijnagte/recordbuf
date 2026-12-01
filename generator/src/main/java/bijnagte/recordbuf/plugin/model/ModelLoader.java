package bijnagte.recordbuf.plugin.model;

import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import bijnagte.recordbuf.plugin.types.WellKnownTypes;
import com.google.protobuf.ByteString;
import com.google.protobuf.CodedInputStream;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumDescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumValueDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.MessageOptions;
import com.google.protobuf.DescriptorProtos.MethodDescriptorProto;
import com.google.protobuf.DescriptorProtos.ServiceDescriptorProto;
import com.google.protobuf.DescriptorProtos.SourceCodeInfo;
import com.google.protobuf.DescriptorProtos.UninterpretedOption;
import com.google.protobuf.UnknownFieldSet;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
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

  private final FileTable table;
  private final String javaPkgOf; // java package of the file being loaded, computed outside
  private final IdentityCases identity; // identity-subtype decisions for this generation run
  private String fileName = ""; // the file being loaded, set by load()

  // Leading doc comments (raw, un-escaped text) keyed by the element's location path in the
  // FileDescriptorProto's source_code_info tree. Populated by load() for the file being loaded;
  // the writers HTML-escape at emit time, so the model stores the user's raw text. Empty by
  // default so the nested load* helpers (which read it) never dereference null.
  private Map<List<Integer>, String> commentPaths = Map.of();
  // Per-file Jackson toggle (2026-11-20 plan, default ON): resolved in load() — an absent
  // recordbuf.jackson means the Jackson JSON surface is enabled, and only an explicit false opts
  // this file out; a per-field/oneof Jackson knob on an opted-out file fails loud against it.
  private boolean jacksonEnabled = true;
  private final Relations relations;

  // The three shipped proto extensions from src/main/proto/recordbuf_options.proto:
  //   (recordbuf.java_interface)        on MessageOptions, field 50000
  //   (recordbuf.java_enum_interface)   on EnumOptions,    field 50001
  //   (recordbuf.protobuf_java)         on MessageOptions, field 50002
  // Each resolved extension survives CodeGeneratorRequest serialization as an unknown field on
  // MessageOptions / EnumOptions at its assigned tag; we read it back by tag number rather than
  // by name (the plugin does not link the options .proto itself).
  private static final int MESSAGE_INTERFACE_TAG = 50000;
  private static final int ENUM_INTERFACE_TAG = 50001;
  private static final int MESSAGE_PROTOBUF_JAVA_TAG = 50002;
  // (recordbuf.avro) -- per-file enablement of the Avro bridge, an enum-typed FileOptions
  // extension; a resolved extension reaches us as a varint unknown field at this tag.
  private static final int FILE_AVRO_TAG = 50003;
  // Uninterpreted-option fallback names. This path is unreachable from a real protoc run for
  // these extensions (protoc errors on an unknown extension option it cannot resolve); it only
  // serves hand-constructed descriptors, so a matching name suffices.
  private static final String MESSAGE_INTERFACE_NAME = "recordbuf.java_interface";
  private static final String ENUM_INTERFACE_NAME = "recordbuf.java_enum_interface";
  private static final String MESSAGE_PROTOBUF_JAVA_NAME = "recordbuf.protobuf_java";
  private static final String FILE_AVRO_NAME = "recordbuf.avro";
  // (recordbuf.jackson) -- per-file enablement of the Jackson JSON surface (2026-11-20 Jackson
  // plan); a resolved extension reaches us as a varint unknown field at this tag.
  private static final int FILE_JACKSON_TAG = 50004;
  private static final String FILE_JACKSON_NAME = "recordbuf.jackson";
  // (recordbuf.jackson_format) -- per-field temporal rendering on a jackson-enabled file.
  private static final int FIELD_JACKSON_FORMAT_TAG = 50005;
  private static final String FIELD_JACKSON_FORMAT_NAME = "recordbuf.jackson_format";
  // (recordbuf.json_name) -- per-field JSON property name on a jackson-enabled file.
  private static final int FIELD_JSON_NAME_TAG = 50006;
  private static final String FIELD_JSON_NAME_NAME = "recordbuf.json_name";
  // (recordbuf.json_ignored) -- per-field exclusion from the JSON surface on a jackson-enabled
  // file.
  private static final int FIELD_JSON_IGNORED_TAG = 50007;
  private static final String FIELD_JSON_IGNORED_NAME = "recordbuf.json_ignored";
  // (recordbuf.java_type) -- per-field named Java type on a singular `string` field (a format
  // field): the record holds the named type, converted through the runtime format registry on
  // every surface.
  private static final int FIELD_JAVA_TYPE_TAG = 50010;
  private static final String FIELD_JAVA_TYPE_NAME = "recordbuf.java_type";
  // (recordbuf.key_java_type / recordbuf.value_java_type) -- the map twins of java_type: a named
  // Java type for the `string` key and/or `string` value of a map field.
  private static final int FIELD_KEY_JAVA_TYPE_TAG = 50011;
  private static final String FIELD_KEY_JAVA_TYPE_NAME = "recordbuf.key_java_type";
  private static final int FIELD_VALUE_JAVA_TYPE_TAG = 50012;
  private static final String FIELD_VALUE_JAVA_TYPE_NAME = "recordbuf.value_java_type";
  // (recordbuf.constraints) -- per-field Jakarta Bean Validation constraints.
  private static final int FIELD_CONSTRAINTS_TAG = 50013;
  private static final String FIELD_CONSTRAINTS_NAME = "recordbuf.constraints";
  // (recordbuf.json_oneof) -- per-oneof JSON discriminator name on a jackson-enabled file.
  private static final int ONEOF_JSON_ONEOF_TAG = 50008;
  private static final String ONEOF_JSON_ONEOF_NAME = "recordbuf.json_oneof";
  // (recordbuf.graphql) -- per-file enablement of the GraphQL bridge (a bool: absent falls through
  // to the `graphql` plugin flag, then off).
  private static final int FILE_GRAPHQL_TAG = 50014;
  private static final String FILE_GRAPHQL_NAME = "recordbuf.graphql";
  // (recordbuf.json_schema) -- per-file enablement of the JSON Schema bridge (a bool: absent falls
  // through to the `jsonschema` plugin flag, then off).
  private static final int FILE_JSON_SCHEMA_TAG = 50017;
  private static final String FILE_JSON_SCHEMA_NAME = "recordbuf.json_schema";
  // (recordbuf.avro_logical_types) -- per-file switch for Avro logical types for format fields (a
  // bool: absent falls through to the `avro_logical_types` plugin flag, then on; false opts out).
  private static final int FILE_AVRO_LOGICAL_TYPES_TAG = 50018;
  private static final String FILE_AVRO_LOGICAL_TYPES_NAME = "recordbuf.avro_logical_types";
  // (recordbuf.entity) -- per-message Federation entity key, an EntityKey message option.
  private static final int MESSAGE_ENTITY_TAG = 50015;
  // (recordbuf.ref) -- per-field relationship to another message's id, a Ref message option.
  private static final int FIELD_REF_TAG = 50016;
  private static final String FIELD_REF_NAME = "recordbuf.ref";
  private static final String MESSAGE_ENTITY_NAME = "recordbuf.entity";
  // (recordbuf.graphql_usage) -- per-message GraphQL usage, a GraphQlUsage enum message option.
  private static final int MESSAGE_GRAPHQL_USAGE_TAG = 50019;
  private static final String MESSAGE_GRAPHQL_USAGE_NAME = "recordbuf.graphql_usage";
  // (recordbuf.grpc) -- per-file switch for gRPC stub generation (a bool: absent falls through to
  // the `grpc` plugin flag, then on).
  private static final int FILE_GRPC_TAG = 50020;
  private static final String FILE_GRPC_NAME = "recordbuf.grpc";
  private static final String EMPTY_PROTOBUF_JAVA = "";

  public ModelLoader(FileTable table, String javaPackageForThisFile) {
    this(table, javaPackageForThisFile, IdentityCases.none(table));
  }

  public ModelLoader(FileTable table, String javaPackageForThisFile, IdentityCases identity) {
    this.table = table;
    this.javaPkgOf = javaPackageForThisFile;
    this.identity = identity;
    this.relations = new Relations(table);
  }

  public ProtoFile load(FileDescriptorProto fdp) {
    // Leading comments are looked up by the element's source_code_info location path; build the
    // index up front so every nested load* helper can attach a comment to its target. The
    // file-level location (path []) is deliberately NOT rendered here (D3: file-level dropped).
    this.fileName = fdp.getName();
    this.commentPaths = indexComments(fdp);
    this.jacksonEnabled =
        Optional.ofNullable(
                jacksonToggleFor(
                    fdp.getOptions().getUnknownFields(),
                    fdp.getOptions().getUninterpretedOptionList()))
            .orElse(true);
    List<Message> topMsgs = new ArrayList<>();
    for (int i = 0; i < fdp.getMessageTypeCount(); i++) {
      DescriptorProto m = fdp.getMessageType(i);
      topMsgs.add(loadMessage(m, /* protoScope= */ scopeRoot(fdp), /* basePath= */ path(4, i)));
    }
    List<Enum> topEnums = new ArrayList<>();
    for (int i = 0; i < fdp.getEnumTypeCount(); i++) {
      EnumDescriptorProto e = fdp.getEnumType(i);
      topEnums.add(loadEnum(e, TypeRef.named(javaPkgOf, JavaNames.cap(e.getName())), path(5, i)));
    }
    return ProtoFile.builder()
        .fileName(fdp.getName())
        .protoPackage(fdp.getPackage())
        .javaPackage(javaPkgOf)
        .messages(topMsgs)
        .enums(topEnums)
        .avroToggle(
            avroToggleFor(
                fdp.getOptions().getUnknownFields(), fdp.getOptions().getUninterpretedOptionList()))
        .jackson(jacksonEnabled)
        .graphqlToggle(
            graphqlToggleFor(
                fdp.getOptions().getUnknownFields(), fdp.getOptions().getUninterpretedOptionList()))
        .jsonSchemaToggle(
            fileBoolOption(
                fdp.getOptions().getUnknownFields(),
                fdp.getOptions().getUninterpretedOptionList(),
                FILE_JSON_SCHEMA_TAG,
                FILE_JSON_SCHEMA_NAME))
        .avroLogicalTypesToggle(
            fileBoolOption(
                fdp.getOptions().getUnknownFields(),
                fdp.getOptions().getUninterpretedOptionList(),
                FILE_AVRO_LOGICAL_TYPES_TAG,
                FILE_AVRO_LOGICAL_TYPES_NAME))
        .serviceRequestTypes(serviceRequestTypes(fdp))
        .grpcToggle(
            fileBoolOption(
                fdp.getOptions().getUnknownFields(),
                fdp.getOptions().getUninterpretedOptionList(),
                FILE_GRPC_TAG,
                FILE_GRPC_NAME))
        .services(loadServices(fdp))
        .build();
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
    WellKnownTypes.Entry wkt = WellKnownTypes.resolve(fqn);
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
        if (WellKnownTypes.resolve(fqn) == null) requestTypes.add(fqn);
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
      if (!loc.hasLeadingComments()) continue;
      String c = loc.getLeadingComments();
      if (c.isBlank()) continue;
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
    // Real oneof members are routed OUT of the flat fields() list and grouped by
    // their (raw) oneofIndex into Oneof entries (K1): a proto3 oneof{...} becomes
    // one nested sealed interface, and its members live only there. A proto3-optional
    // scalar/enum carries a SYNTHETIC oneofIndex (oneofDecl synthetic == true) whose
    // member must stay a top-level field, so a real oneof member is exactly
    // hasOneofIndex() && !proto3Optional().
    Map<Integer, List<Field>> oneofMembersByIndex = new LinkedHashMap<>();
    List<Field> fields = new ArrayList<>();
    for (int i = 0; i < m.getFieldCount(); i++) {
      // Skip the synthesized "Entry" fields inside map-entry messages:
      // they should never appear as fields of a user-declared message,
      // but defensively skip them anyway. `i` is the raw field index, which
      // is what source_code_info locations key on, so it is used even on skip.
      if (isMapEntryDescriptor(m)) {
        // skip — we represent maps as a single "map" Field on the parent
        continue;
      }
      FieldDescriptorProto raw = m.getField(i);
      Field f = loadField(m, raw, protoScope, child(basePath, 2, i));
      if (raw.hasOneofIndex() && !raw.getProto3Optional()) {
        // A real oneof member: group it on its oneofIndex (a top-level field is
        // not routed here, so its flat field list keeps its declaration order).
        oneofMembersByIndex.computeIfAbsent(raw.getOneofIndex(), k -> new ArrayList<>()).add(f);
      } else {
        fields.add(f);
      }
    }
    fields = maybeExpandMaps(fields, m, protoScope);
    // Constraint applicability needs the final field shape, so it runs once maps are expanded (a
    // map is a repeated message field until then). Oneof members are checked alongside.
    fields.forEach(ModelLoader::requireApplicableConstraints);
    oneofMembersByIndex
        .values()
        .forEach(ms -> ms.forEach(ModelLoader::requireApplicableConstraints));

    // A SINGULAR java_type field on a message that opts into the protobuf-java reference must be
    // `optional`: a bare proto3 string's reference getter returns "" for both "absent" and
    // "explicitly empty", so the Interop converter could not map absent to null without also
    // swallowing an explicit empty string, which a format field must fail loud on (R3). A repeated
    // format field needs no `optional`: the reference's repeated getter is always present.
    String refPkg =
        protobufJavaFor(
            m.getOptions().getUnknownFields(), m.getOptions().getUninterpretedOptionList());
    if (refPkg != null && !refPkg.isEmpty()) {
      for (Field f : fields) {
        if (f.javaType() != null && f.label() != FieldLabel.REPEATED && !f.proto3Optional()) {
          throw new IllegalStateException(
              "recordbuf.java_type is set on field \""
                  + f.name()
                  + "\" but the message opts into the protobuf-java reference"
                  + " (recordbuf.protobuf_java): a format field there must be declared `optional`,"
                  + " so the reference can tell absent from an explicitly empty string");
        }
      }
    }
    // One entry per REAL oneof_decl, in declaration order. A proto3-optional scalar/
    // enum is a *synthetic* oneof whose sole member carries proto3Optional == true and
    // therefore routed NO member here; its absence of routed members is the gate that
    // skips it (a real oneof group always has routed members, and proto3 rejects empty
    // groups). NOTE: protobuf-java 4.36.2 does not expose OneofDescriptorProto.synthetic,
    // so the "has routed members" test is used in place of a synthetic flag.
    List<Oneof> oneofs = new ArrayList<>();
    for (int oi = 0; oi < m.getOneofDeclCount(); oi++) {
      List<Field> members = oneofMembersByIndex.get(oi);
      if (members == null || members.isEmpty()) continue;
      var od = m.getOneofDecl(oi);
      String jsonOneof =
          jacksonOneofFor(
              od.getOptions().getUnknownFields(), od.getOptions().getUninterpretedOptionList());
      if (jsonOneof != null && !jacksonEnabled) {
        throw new IllegalStateException(
            "recordbuf.json_oneof is set on oneof \""
                + od.getName()
                + "\" but the file opts out of the Jackson surface (recordbuf.jackson = false)");
      }
      TypeRef.Named ifaceRef = type.sub(JavaNames.cap(JavaNames.camel(od.getName())));
      List<String> identityMembers =
          members.stream()
              .filter(f -> identity.isIdentity(fileName, ifaceRef, f))
              .map(Field::name)
              .toList();
      oneofs.add(
          Oneof.builder()
              .name(od.getName())
              .iface(ifaceRef)
              .descriptor(od)
              .parentDescriptor(m)
              .members(members)
              .jsonOneof(jsonOneof)
              .identityMembers(identityMembers)
              .build());
    }

    List<Message> nestedMsgs = new ArrayList<>();
    for (int j = 0; j < m.getNestedTypeCount(); j++) {
      DescriptorProto nested = m.getNestedType(j); // raw index: source_code_info keys on it
      if (isMapEntryDescriptor(nested)) continue; // don't surface Entry records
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
      nestedEnums.add(
          loadEnum(nested, type.sub(JavaNames.cap(nested.getName())), child(basePath, 4, j)));
    }
    requireUniqueJavaNames(m.getName(), fields, oneofs);
    Relations.requireUniqueEdges(m.getName(), fields);
    EntityKey entity = entityKeyFor(m.getOptions().getUnknownFields());
    if (entity != null) relations.requireValidEntity(m, entity);

    return Message.builder()
        .name(m.getName())
        .type(type)
        .fields(fields)
        .nestedMessages(nestedMsgs)
        .nestedEnums(nestedEnums)
        .oneofs(oneofs)
        .deprecated(m.getOptions().getDeprecated())
        .comment(commentAtPath(basePath))
        .interfaces(
            withIdentity(
                interfacesFor(
                    m.getOptions().getUnknownFields(),
                    m.getOptions().getUninterpretedOptionList(),
                    MESSAGE_INTERFACE_TAG,
                    MESSAGE_INTERFACE_NAME),
                identity.implementedBy(type.fqn())))
        .protobufJava(
            protobufJavaFor(
                m.getOptions().getUnknownFields(), m.getOptions().getUninterpretedOptionList()))
        .entity(entity)
        .graphqlUsage(graphqlUsageFor(m.getName(), m.getOptions()))
        .build();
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
      if (f.isMap()) {
        result.add(f); // already a map — keep
        continue;
      }
      if (!f.isMessage()) {
        rejectMapJavaTypes(f);
        result.add(f);
        continue;
      }
      // Look up the field's message type in the owner's nested types.
      DescriptorProto entry = findNestedMessage(owner, f.typeUrl());
      if (entry != null && entry.getOptions().getMapEntry() && entry.getFieldCount() == 2) {
        result.add(buildMapField(f, entry, protoScope));
        continue;
      }
      rejectMapJavaTypes(f);
      result.add(f);
    }
    return result;
  }

  private @Nullable DescriptorProto findNestedMessage(DescriptorProto owner, String typeUrl) {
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

  private Field buildMapField(Field synthetic, DescriptorProto entry, String protoScope) {
    // entry.field(0) = key, entry.field(1) = value
    FieldDescriptorProto keyP = entry.getField(0);
    FieldDescriptorProto valP = entry.getField(1);
    // Store the PROTO TYPE NAME (e.g. "int32"/"string"/"bool") for the scalar
    // key/value, not the Java type. The codec needs the proto name to pick the
    // right wire scalar (int32 vs uint32 vs sint32 are all "int" in Java but
    // differ on the wire); RecordSourceMapping boxes that name to the record component
    // type (e.g. Map<String, Integer>). A message/enum value (out of scope for
    // this family) is resolved to its proto FQN for later resolution.
    String keyProtoType = mapMemberProtoType(keyP, typeScope(entry, protoScope));
    String valProtoType = mapMemberProtoType(valP, typeScope(entry, protoScope));
    String keyJavaType = synthetic.mapKeyJavaType();
    String valueJavaType = synthetic.mapValueJavaType();
    if (keyJavaType != null && !"string".equals(keyProtoType)) {
      throw new IllegalStateException(
          FIELD_KEY_JAVA_TYPE_NAME
              + " is set on field \""
              + synthetic.name()
              + "\" but the option applies only to a map with `string` keys (the key is "
              + keyProtoType
              + ")");
    }
    if (valueJavaType != null && !(isScalar(valP.getType()) && "string".equals(valProtoType))) {
      throw new IllegalStateException(
          FIELD_VALUE_JAVA_TYPE_NAME
              + " is set on field \""
              + synthetic.name()
              + "\" but the option applies only to a map with `string` values (the value is "
              + valProtoType
              + ")");
    }
    // For maps, we keep the synthetic field's name but mark as MAP. The synthetic map field IS
    // the user's field (e.g. `map<string,int32> users = 1;`), so its comment/deprecation must
    // carry through from the field loadField already built -- not be re-defaulted to null/false.
    return Field.builder()
        .name(synthetic.name())
        .javaName(synthetic.javaName())
        .number(synthetic.number())
        .label(FieldLabel.OPTIONAL)
        .kind(FieldKind.MAP)
        .typeUrl(synthetic.typeUrl())
        .type(
            TypeRefs.MAP.withGenerics(
                keyJavaType != null ? TypeRef.of(keyJavaType) : TypeRef.boxedFor(keyProtoType),
                valueJavaType != null
                    ? TypeRef.of(valueJavaType)
                    : mapValueType(valP.getType(), valProtoType)))
        .mapKey(keyProtoType)
        .mapValue(valProtoType)
        .mapValueKind(mapValueKind(valP.getType()))
        .comment(synthetic.comment())
        .deprecated(synthetic.deprecated())
        .jacksonFormat(synthetic.jacksonFormat())
        .jsonName(synthetic.jsonName())
        .jsonIgnored(synthetic.jsonIgnored())
        .mapKeyJavaType(keyJavaType)
        .mapValueJavaType(valueJavaType)
        .constraints(synthetic.constraints())
        .build();
  }

  /** A map key/value format option on a field that is not a map is an authoring error. */
  private static void rejectMapJavaTypes(Field f) {
    if (f.mapKeyJavaType() != null) {
      throw new IllegalStateException(
          FIELD_KEY_JAVA_TYPE_NAME + " is set on field \"" + f.name() + "\" which is not a map");
    }
    if (f.mapValueJavaType() != null) {
      throw new IllegalStateException(
          FIELD_VALUE_JAVA_TYPE_NAME + " is set on field \"" + f.name() + "\" which is not a map");
    }
  }

  /**
   * The Java type of a map entry's value, resolved the way a singular field's type is: a message or
   * enum to the referenced type, {@code bytes} to the runtime {@code Bytes}, a scalar to its boxed
   * type. {@code valueProtoType} is the value's proto scalar name or resolved type FQN.
   */
  private TypeRef mapValueType(FieldDescriptorProto.Type valueType, String valueProtoType) {
    if (isScalar(valueType)) return scalarReference(valueProtoType);
    return referenceType(valueProtoType);
  }

  private static FieldKind mapValueKind(FieldDescriptorProto.Type valueType) {
    return switch (valueType) {
      case TYPE_MESSAGE, TYPE_GROUP -> FieldKind.MESSAGE;
      case TYPE_ENUM -> FieldKind.ENUM;
      default -> FieldKind.SCALAR;
    };
  }

  /**
   * The proto type name of a map entry's key/value field: the bare scalar name (e.g. "int32",
   * "string") for scalars, or the resolved proto FQN for a message/enum value.
   */
  private String mapMemberProtoType(FieldDescriptorProto f, String protoScope) {
    if (isScalar(f.getType())) return scalarTypeName(f.getType());
    return resolveType(f.getTypeName(), protoScope);
  }

  private static String typeScope(DescriptorProto entry, String protoScope) {
    // entry is nested in protoScope's enclosing; the typeUrl for the entry
    // itself lives at protoScope + "." + entry.name().
    return join(protoScope, entry.getName());
  }

  /** Resolve a proto type name into a fully-qualified proto FQN. */
  private String resolveType(String raw, String protoScope) {
    if (raw == null || raw.isBlank()) return raw;
    if (raw.startsWith(".")) return raw.substring(1);
    // Try scope-walking resolution. Outer-most first... actually inner-most
    // first per proto3 rules.
    List<String> scopes = new ArrayList<>();
    // Collect enclosing scopes from inner-most to outer-most.
    // We approximate: try parent (implied by caller's protoScope) and
    // progressively shorter prefixes.
    String[] parts = protoScope.split("\\.");
    scopes.add(protoScope);
    for (int i = parts.length; i > 0; i--) {
      scopes.add(String.join(".", Arrays.copyOfRange(parts, 0, i)));
    }
    scopes.add("");
    for (String sc : scopes) {
      String cand = sc.isEmpty() ? raw : sc + "." + raw;
      if (table.javaFqn(cand) != null) return cand;
    }
    // Last resort: relative to package root.
    return protoScope.isEmpty() ? raw : protoScope + "." + raw;
  }

  // --- enums ---

  /**
   * Builds an enum's constants. Values that upper-case to the same constant name share a number
   * (protoc enforces this, and only under {@code allow_alias}), so they become one constant at the
   * first value's position. The other spellings are recorded as its aliases, which Jackson reads.
   */
  private Enum loadEnum(EnumDescriptorProto e, TypeRef.Named type, List<Integer> basePath) {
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
        .interfaces(
            withIdentity(
                interfacesFor(
                    e.getOptions().getUnknownFields(),
                    e.getOptions().getUninterpretedOptionList(),
                    ENUM_INTERFACE_TAG,
                    ENUM_INTERFACE_NAME),
                identity.implementedBy(type.fqn())))
        .build();
  }

  /** The declared interfaces followed by the identity sealed interfaces, in that order. */
  private static List<TypeRef> withIdentity(
      List<TypeRef> declared, List<TypeRef.Named> sealedIfaces) {
    List<TypeRef> out = new ArrayList<>(declared);
    out.addAll(sealedIfaces);
    return List.copyOf(out);
  }

  // --- fields ---

  private Field loadField(
      DescriptorProto owner, FieldDescriptorProto f, String protoScope, List<Integer> path) {
    String javaName = JavaNames.component(f.getName());
    FieldLabel label = label(f.getLabel());

    FieldKind kind;
    String typeUrl = null;
    String mapKey = null, mapValue = null;

    switch (f.getType()) {
      case TYPE_MESSAGE, TYPE_GROUP -> {
        typeUrl = resolveType(f.getTypeName(), protoScope);
        kind = FieldKind.MESSAGE;
      }
      case TYPE_ENUM -> {
        typeUrl = resolveType(f.getTypeName(), protoScope);
        kind = FieldKind.ENUM;
      }
      default -> {
        kind = FieldKind.SCALAR;
        typeUrl = scalarTypeName(f.getType());
      }
    }

    Object defaultVal = extractDefault(f);
    // `proto3Optional` carries ONLY the `optional` keyword flag; presence is
    // decided by Field.isNullable() (which also treats singular messages as
    // present and repeated/map as always-defaulted). We must NOT fold the
    // label in here: in proto3 every singular field is LABEL_OPTIONAL, so
    // `proto3Optional || label == OPTIONAL` would wrongly mark plain scalars
    // as present-able (the root cause of the bogus Optional<int>).
    boolean proto3Opt = f.getProto3Optional();
    // The Jackson JSON-surface knob (2026-11-20 plan): the per-field temporal-format option.
    JacksonTemporalFormat jacksonFormat =
        jacksonFormatFor(
            f.getOptions().getUnknownFields(), f.getOptions().getUninterpretedOptionList());
    if (jacksonFormat != null && !jacksonEnabled) {
      throw new IllegalStateException(
          "recordbuf.jackson_format is set on field \""
              + f.getName()
              + "\" but the file opts out of the Jackson surface (recordbuf.jackson = false)");
    }
    // The per-field JSON-surface knobs (50006/50007), read from both option paths (mirrors the
    // jackson_format pair) and validated against the file toggle. jsonName defaults to the
    // proto3 JSON mapping (the camelCased field name) when the option is absent.
    String jsonNameOpt =
        jsonNameFor(f.getOptions().getUnknownFields(), f.getOptions().getUninterpretedOptionList());
    boolean jsonIgnored =
        jsonIgnoredFor(
            f.getOptions().getUnknownFields(), f.getOptions().getUninterpretedOptionList());
    if ((!jsonNameOpt.isEmpty() || jsonIgnored) && !jacksonEnabled) {
      throw new IllegalStateException(
          "recordbuf.json_name / recordbuf.json_ignored is set on field \""
              + f.getName()
              + "\" but the file opts out of the Jackson surface (recordbuf.jackson = false)");
    }
    // The per-field format option (recordbuf.java_type, 50010): a `string` field (singular or
    // repeated) opts into holding the named Java type (R1/R3). Oneof members ride the same path —
    // they are singular by definition and their options are read exactly like a top-level field's;
    // the oneof's own presence stays on the oneof component (KTD2).
    String javaType =
        javaTypeFor(f.getOptions().getUnknownFields(), f.getOptions().getUninterpretedOptionList());
    if (javaType != null && javaType.isEmpty()) {
      throw new IllegalStateException(
          "recordbuf.java_type is set on field \""
              + f.getName()
              + "\" with an empty value; it must name a fully-qualified Java type");
    }
    String mapKeyJavaType =
        stringOptionFor(
            f.getOptions().getUnknownFields(),
            f.getOptions().getUninterpretedOptionList(),
            FIELD_KEY_JAVA_TYPE_TAG,
            FIELD_KEY_JAVA_TYPE_NAME);
    String mapValueJavaType =
        stringOptionFor(
            f.getOptions().getUnknownFields(),
            f.getOptions().getUninterpretedOptionList(),
            FIELD_VALUE_JAVA_TYPE_TAG,
            FIELD_VALUE_JAVA_TYPE_NAME);
    requireNonEmptyMapJavaType(f.getName(), FIELD_KEY_JAVA_TYPE_NAME, mapKeyJavaType);
    requireNonEmptyMapJavaType(f.getName(), FIELD_VALUE_JAVA_TYPE_NAME, mapValueJavaType);
    if (javaType != null && (kind != FieldKind.SCALAR || !"string".equals(typeUrl))) {
      String shape =
          kind == FieldKind.SCALAR ? typeUrl : kind == FieldKind.ENUM ? "enum" : "message";
      throw new IllegalStateException(
          "recordbuf.java_type is set on field \""
              + f.getName()
              + "\" but the option applies only to `string` fields (the field is "
              + shape
              + ")");
    }
    String jsonName = !jsonNameOpt.isEmpty() ? jsonNameOpt : JavaNames.camel(f.getName());
    // The relationship option (recordbuf.ref, 50016): validated against the request whether or not
    // any bridge is on, because a relationship is model metadata.
    Relations.RefOption refOption = refOptionFor(f.getOptions().getUnknownFields(), f.getName());
    Ref ref =
        refOption == null
            ? null
            : relations.resolveRef(owner, f, refOption, resolveType(refOption.type(), protoScope));
    return Field.builder()
        .name(f.getName())
        .javaName(javaName)
        .number(f.getNumber())
        .label(label)
        .kind(kind)
        .typeUrl(typeUrl)
        .type(fieldType(kind, typeUrl, label, proto3Opt, javaType))
        .mapKey(mapKey)
        .mapValue(mapValue)
        .proto3Optional(proto3Opt)
        .defaultValue(defaultVal)
        .comment(commentAtPath(path))
        .deprecated(f.getOptions().getDeprecated())
        .jacksonFormat(jacksonFormat)
        .jsonName(jsonName)
        .jsonIgnored(jsonIgnored)
        .unpacked(
            label == FieldLabel.REPEATED
                && f.getOptions().hasPacked()
                && !f.getOptions().getPacked())
        .javaType(javaType)
        .mapKeyJavaType(mapKeyJavaType)
        .mapValueJavaType(mapValueJavaType)
        .constraints(constraintsFor(f.getOptions().getUnknownFields(), f.getName()))
        .ref(ref)
        .build();
  }

  /**
   * Read the per-field {@code recordbuf.constraints} option, or {@code null} when absent or empty.
   * The entries of the option field are merged as the wire format merges repeated occurrences of a
   * message field (later scalars win, repeated members accumulate), which is concatenating their
   * bytes. Uninterpreted options are not read: protoc always interprets this option when the
   * options import resolves.
   */
  @Nullable
  private static Constraints constraintsFor(UnknownFieldSet unknownFields, String fieldName) {
    UnknownFieldSet.Field entries = unknownFields.getField(FIELD_CONSTRAINTS_TAG);
    if (entries.getLengthDelimitedList().isEmpty()) return null;
    try {
      UnknownFieldSet set = UnknownFieldSet.parseFrom(concat(entries.getLengthDelimitedList()));
      Integer sizeMin = null;
      Integer sizeMax = null;
      UnknownFieldSet.Field sizeEntries = set.getField(4);
      if (!sizeEntries.getLengthDelimitedList().isEmpty()) {
        UnknownFieldSet size =
            UnknownFieldSet.parseFrom(concat(sizeEntries.getLengthDelimitedList()));
        Long min = lastVarint(size, 1);
        Long max = lastVarint(size, 2);
        sizeMin = min == null ? null : (int) (long) min;
        sizeMax = max == null ? null : (int) (long) max;
      }
      String pattern = null;
      List<Constraints.PatternFlag> flags = new ArrayList<>();
      UnknownFieldSet.Field patternEntries = set.getField(7);
      if (!patternEntries.getLengthDelimitedList().isEmpty()) {
        UnknownFieldSet p =
            UnknownFieldSet.parseFrom(concat(patternEntries.getLengthDelimitedList()));
        List<ByteString> regexps = p.getField(1).getLengthDelimitedList();
        pattern = regexps.isEmpty() ? "" : regexps.get(regexps.size() - 1).toStringUtf8();
        UnknownFieldSet.Field flagField = p.getField(2);
        for (long v : flagField.getVarintList()) addFlag(flags, v, fieldName);
        for (ByteString packed : flagField.getLengthDelimitedList()) {
          CodedInputStream in = packed.newCodedInput();
          while (!in.isAtEnd()) addFlag(flags, in.readRawVarint64(), fieldName);
        }
      }
      Constraints c =
          Constraints.builder()
              .notNull(lastBool(set, 1))
              .notBlank(lastBool(set, 2))
              .notEmpty(lastBool(set, 3))
              .sizeMin(sizeMin)
              .sizeMax(sizeMax)
              .min(lastVarint(set, 5))
              .max(lastVarint(set, 6))
              .pattern(pattern)
              .patternFlags(flags)
              .email(lastBool(set, 8))
              .positive(lastBool(set, 9))
              .past(lastBool(set, 10))
              .future(lastBool(set, 11))
              .valid(lastBool(set, 12))
              .build();
      return c.any() ? c : null;
    } catch (IOException e) {
      throw new IllegalStateException(
          FIELD_CONSTRAINTS_NAME + " on field \"" + fieldName + "\" is malformed: " + e, e);
    }
  }

  private static ByteString concat(List<ByteString> parts) {
    ByteString all = ByteString.EMPTY;
    for (ByteString part : parts) all = all.concat(part);
    return all;
  }

  private static @Nullable Long lastVarint(UnknownFieldSet set, int number) {
    List<Long> values = set.getField(number).getVarintList();
    return values.isEmpty() ? null : values.get(values.size() - 1);
  }

  private static boolean lastBool(UnknownFieldSet set, int number) {
    Long v = lastVarint(set, number);
    return v != null && v != 0;
  }

  private static void addFlag(List<Constraints.PatternFlag> flags, long number, String fieldName) {
    Constraints.PatternFlag[] all = Constraints.PatternFlag.values();
    if (number < 1 || number > all.length) {
      throw new IllegalStateException(
          FIELD_CONSTRAINTS_NAME
              + " on field \""
              + fieldName
              + "\" has an unknown pattern flag "
              + number);
    }
    Constraints.PatternFlag flag = all[(int) number - 1];
    if (!flags.contains(flag)) flags.add(flag);
  }

  private static final Set<String> SIGNED_INTEGER_TYPES =
      Set.of("int32", "int64", "sint32", "sint64", "sfixed32", "sfixed64");
  private static final Set<String> SIGNED_NUMERIC_TYPES =
      Set.of("int32", "int64", "sint32", "sint64", "sfixed32", "sfixed64", "float", "double");

  /**
   * Fails generation when a constraint does not fit the field's shape: element-level constraints on
   * a repeated or map field, a string constraint on a non-string, a numeric one on a non-number, a
   * temporal one on a non-Timestamp, {@code valid} on a non-message, and malformed {@code size} or
   * {@code pattern} parameters.
   */
  private static void requireApplicableConstraints(Field f) {
    Constraints c = f.constraints();
    if (c == null) return;
    boolean singular = !f.isRepeated() && !f.isMap();
    boolean plainString = singular && f.isScalar() && "string".equals(f.typeUrl());
    boolean plainStringValue = plainString && f.javaType() == null;
    if (!singular) {
      String element = null;
      if (c.notNull()) element = "not_null";
      else if (c.notBlank()) element = "not_blank";
      else if (c.min() != null) element = "min";
      else if (c.max() != null) element = "max";
      else if (c.pattern() != null) element = "pattern";
      else if (c.email()) element = "email";
      else if (c.positive()) element = "positive";
      else if (c.past()) element = "past";
      else if (c.future()) element = "future";
      if (element != null) {
        throw constraintMisuse(
            f,
            element,
            "element-level constraints are not supported; repeated and map fields take only"
                + " not_empty, size and valid");
      }
    }
    if (c.notBlank() && !plainStringValue) {
      throw constraintMisuse(f, "not_blank", "it applies only to a singular `string` field");
    }
    if (c.pattern() != null && !plainStringValue) {
      throw constraintMisuse(f, "pattern", "it applies only to a singular `string` field");
    }
    if (c.email() && !plainStringValue) {
      throw constraintMisuse(f, "email", "it applies only to a singular `string` field");
    }
    if (c.notEmpty() && singular && !plainStringValue) {
      throw constraintMisuse(
          f, "not_empty", "it applies only to a `string`, repeated or map field");
    }
    if (c.hasSize() && singular && !plainStringValue) {
      throw constraintMisuse(f, "size", "it applies only to a `string`, repeated or map field");
    }
    boolean signedInteger = singular && f.isScalar() && SIGNED_INTEGER_TYPES.contains(f.typeUrl());
    if (c.min() != null && !signedInteger) {
      throw constraintMisuse(f, "min", "it applies only to a signed integer field");
    }
    if (c.max() != null && !signedInteger) {
      throw constraintMisuse(f, "max", "it applies only to a signed integer field");
    }
    if (c.positive() && !(singular && f.isScalar() && SIGNED_NUMERIC_TYPES.contains(f.typeUrl()))) {
      throw constraintMisuse(f, "positive", "it applies only to a signed numeric field");
    }
    boolean timestamp =
        singular && f.isMessage() && "google.protobuf.Timestamp".equals(f.typeUrl());
    if (c.past() && !timestamp) {
      throw constraintMisuse(f, "past", "it applies only to a google.protobuf.Timestamp field");
    }
    if (c.future() && !timestamp) {
      throw constraintMisuse(f, "future", "it applies only to a google.protobuf.Timestamp field");
    }
    boolean messageShape = f.isMap() ? f.mapValueKind() == FieldKind.MESSAGE : f.isMessage();
    if (c.valid() && !messageShape) {
      throw constraintMisuse(
          f,
          "valid",
          "it applies only to a message field, a repeated message or a map of messages");
    }
    Integer sizeMin = c.sizeMin();
    Integer sizeMax = c.sizeMax();
    if ((sizeMin != null && sizeMin < 0) || (sizeMax != null && sizeMax < 0)) {
      throw constraintMisuse(f, "size", "its bounds must not be negative");
    }
    if (sizeMin != null && sizeMax != null && sizeMin > sizeMax) {
      throw constraintMisuse(
          f, "size", "min (" + sizeMin + ") is greater than max (" + sizeMax + ")");
    }
    String pattern = c.pattern();
    if (pattern != null) {
      if (pattern.isEmpty()) {
        throw constraintMisuse(f, "pattern", "its regexp is empty");
      }
      try {
        Pattern.compile(pattern);
      } catch (PatternSyntaxException e) {
        throw constraintMisuse(f, "pattern", "its regexp does not compile: " + e.getDescription());
      }
    }
  }

  private static IllegalStateException constraintMisuse(Field f, String constraint, String why) {
    return new IllegalStateException(
        FIELD_CONSTRAINTS_NAME
            + " "
            + constraint
            + " is set on field \""
            + f.name()
            + "\" but "
            + why);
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
    // The enum constants are TYPE_DOUBLE, TYPE_INT32, etc. — strip the
    // prefix to get the wire-level name.
    String n = t.name();
    if (n.startsWith("TYPE_")) n = n.substring(5);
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
    if (f.getType() == FieldDescriptorProto.Type.TYPE_STRING)
      return f.hasDefaultValue() ? f.getDefaultValue() : "";
    if (f.getType() == FieldDescriptorProto.Type.TYPE_BYTES)
      return f.hasDefaultValue() ? f.getDefaultValue() : "";
    if (f.getType() == FieldDescriptorProto.Type.TYPE_BOOL)
      return f.hasDefaultValue() ? Boolean.parseBoolean(f.getDefaultValue()) : false;
    return null;
  }

  private static boolean isMapEntryDescriptor(DescriptorProto m) {
    return m.getOptions().getMapEntry();
  }

  private static String join(String a, String b) {
    if (a == null || a.isBlank()) return b == null ? "" : b;
    if (b == null || b.isBlank()) return a;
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
      FieldKind kind,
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
        switch (kind) {
          case MESSAGE, ENUM -> referenceType(typeUrl);
          default -> scalarElement(typeUrl, presence);
        };
    if (label == FieldLabel.REPEATED) {
      // A list element is always a reference type (boxed scalar or the referenced class).
      TypeRef listElement = kind == FieldKind.SCALAR ? scalarReference(typeUrl) : element;
      return TypeRefs.LIST.withGenerics(listElement);
    }
    return element;
  }

  /**
   * The reference form of a proto scalar token: the boxed {@code java.lang.*} type, {@code String},
   * or the runtime {@code Bytes} class.
   */
  static TypeRef scalarReference(String typeUrl) {
    return switch (typeUrl) {
      case "int32", "uint32", "fixed32", "sfixed32", "sint32" -> TypeRef.INTEGER;
      case "int64", "uint64", "fixed64", "sfixed64", "sint64" -> TypeRef.LONG;
      case "float" -> TypeRef.FLOAT;
      case "double" -> TypeRef.DOUBLE;
      case "bool" -> TypeRef.BOOLEAN;
      case "string" -> TypeRef.STRING;
      case "bytes" -> TypeRefs.BYTES;
      default -> TypeRef.OBJECT;
    };
  }

  /**
   * The singular-scalar component form: the primitive keyword when the field carries no presence,
   * otherwise the reference form (a present-able component boxes).
   */
  private static TypeRef scalarElement(String typeUrl, boolean presence) {
    TypeRef reference = scalarReference(typeUrl);
    if (presence) return reference;
    return switch (typeUrl) {
      case "int32", "uint32", "fixed32", "sfixed32", "sint32" -> TypeRef.Primitive.INT;
      case "int64", "uint64", "fixed64", "sfixed64", "sint64" -> TypeRef.Primitive.LONG;
      case "float" -> TypeRef.Primitive.FLOAT;
      case "double" -> TypeRef.Primitive.DOUBLE;
      case "bool" -> TypeRef.Primitive.BOOLEAN;
      default -> reference; // string/bytes are reference types either way
    };
  }

  /**
   * The Java type for a message/enum field: a well-known type's native Java type, otherwise the
   * referenced record/enum's fully-typed {@link TypeRef.Named} (its declaring java package plus
   * nesting chain, resolved through the {@link FileTable}).
   */
  private TypeRef referenceType(String typeUrl) {
    WellKnownTypes.Entry wkt = WellKnownTypes.resolve(typeUrl);
    if (wkt != null) {
      if (wkt.isDynamic()) {
        // The dynamic family has no native Java type: it ONLY resolves on a jackson-enabled
        // file, where the component is the WKT's Jackson node type (the node table of the
        // 2026-11-20 Jackson plan). Opted out (recordbuf.jackson = false), the feature is absent
        // and generation fails loud (R11) with the option that would fix it.
        // Any resolves like the rest of the family (a JsonNode carrying {typeUrl, value}).
        // NullValue stays out of v1: it is a zero-arity enum whose node is always JSON null.
        if (typeUrl.endsWith(".NullValue")) {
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

  /**
   * Collect the typed Java interfaces ({@link TypeRef.Named} references) for a message/enum that
   * declared the matching proto option, de-duplicated but preserving declaration order. Prefers the
   * COMPILED path (a resolved extension reaches us as an unknown field at {@code tag}) and falls
   * back to uninterpreted options whose dotted name equals {@code uninterpretedName}. Returns an
   * empty list when none are declared.
   */
  private static List<TypeRef> interfacesFor(
      UnknownFieldSet unknownFields,
      List<UninterpretedOption> uninterpreted,
      int tag,
      String uninterpretedName) {
    LinkedHashMap<String, Boolean> ordered = new LinkedHashMap<>();
    // Compiled path: one length-delimited entry per declaration, in order (duplicates kept).
    UnknownFieldSet.Field f = unknownFields.getField(tag);
    for (ByteString value : f.getLengthDelimitedList()) {
      ordered.put(value.toStringUtf8(), Boolean.TRUE);
    }
    // Fallback path: only reachable from hand-constructed descriptors.
    for (UninterpretedOption opt : uninterpreted) {
      if (opt.hasStringValue() && optionName(opt).equals(uninterpretedName)) {
        ordered.put(opt.getStringValue().toStringUtf8(), Boolean.TRUE);
      }
    }
    List<TypeRef> result = new ArrayList<>(ordered.size());
    for (String fqn : ordered.keySet()) {
      result.add(TypeRef.of(fqn));
    }
    return result;
  }

  /** Reconstruct a {@code (pkg.name)} dotted option name from an uninterpreted option's parts. */
  private static String optionName(UninterpretedOption opt) {
    StringBuilder sb = new StringBuilder();
    for (UninterpretedOption.NamePart part : opt.getNameList()) {
      if (!sb.isEmpty()) {
        sb.append('.');
      }
      sb.append(part.getNamePart());
    }
    return sb.toString();
  }

  /**
   * Read the singular {@code recordbuf.protobuf_java} option value (the java_package that hosts the
   * equivalent protobuf-java reference) for a message, or <strong>empty</strong> when neither path
   * carries it. Prefers the COMPILED path (a resolved extension reaches us as an unknown field at
   * {@code 50002}); falls back to an uninterpreted option whose dotted name equals {@link
   * #MESSAGE_PROTOBUF_JAVA_NAME}. Returns {@code ""} on absence so the caller can tell "not opted
   * in" from "opted in with a blank package" without a null check.
   */
  private static String protobufJavaFor(
      UnknownFieldSet unknownFields, List<UninterpretedOption> uninterpreted) {
    UnknownFieldSet.Field f = unknownFields.getField(MESSAGE_PROTOBUF_JAVA_TAG);
    if (!f.getLengthDelimitedList().isEmpty()) {
      return f.getLengthDelimitedList().get(0).toStringUtf8();
    }
    for (UninterpretedOption opt : uninterpreted) {
      if (opt.hasStringValue() && optionName(opt).equals(MESSAGE_PROTOBUF_JAVA_NAME)) {
        return opt.getStringValue().toStringUtf8();
      }
    }
    return EMPTY_PROTOBUF_JAVA;
  }

  /**
   * Read this file's {@code recordbuf.avro} control into the model's {@link AvroToggle}, or {@link
   * AvroToggle#NEUTRAL} when neither path carries it. Prefers the COMPILED path (a resolved
   * enum-typed file-option extension reaches us as a varint unknown field at {@code 50003}); falls
   * back to an uninterpreted option whose dotted name equals {@link #FILE_AVRO_NAME} (the only path
   * for a hand-constructed descriptor). An enum value of {@code RECORDBUF_AVRO_NONE}(0) -- or any
   * absent/unrecognized value -- maps to {@link AvroToggle#NEUTRAL} (the per-file option is unset,
   * so the global flag / built-in default decide); {@code RECORDBUF_AVRO_ON}(1) → {@link
   * AvroToggle#ON}, {@code RECORDBUF_AVRO_OFF}(2) → {@link AvroToggle#OFF}.
   */
  private static AvroToggle avroToggleFor(
      UnknownFieldSet unknownFields, List<UninterpretedOption> uninterpreted) {
    UnknownFieldSet.Field f = unknownFields.getField(FILE_AVRO_TAG);
    if (!f.getVarintList().isEmpty()) {
      return avroFromInt(f.getVarintList().get(0));
    }
    for (UninterpretedOption opt : uninterpreted) {
      if (optionName(opt).equals(FILE_AVRO_NAME) && opt.hasPositiveIntValue()) {
        return avroFromInt(opt.getPositiveIntValue());
      }
    }
    return AvroToggle.NEUTRAL;
  }

  /**
   * Read this file's {@code recordbuf.jackson} bool option, or {@code null} when neither path
   * carries it (the caller applies the default: ON — an absent option enables the Jackson surface,
   * an explicit {@code false} opts this file out). Prefers the compiled path (a resolved extension
   * reaches us as a varint unknown field at {@code 50004}); falls back to an uninterpreted option
   * whose dotted name equals {@link #FILE_JACKSON_NAME}.
   */
  @Nullable
  private static Boolean jacksonToggleFor(
      UnknownFieldSet unknownFields, List<UninterpretedOption> uninterpreted) {
    UnknownFieldSet.Field f = unknownFields.getField(FILE_JACKSON_TAG);
    if (!f.getVarintList().isEmpty()) {
      return f.getVarintList().get(0) != 0;
    }
    for (UninterpretedOption opt : uninterpreted) {
      if (optionName(opt).equals(FILE_JACKSON_NAME) && opt.hasStringValue()) {
        // An uninterpreted bool option is a string literal ("true"/"false").
        return Boolean.parseBoolean(opt.getStringValue().toStringUtf8());
      }
    }
    return null;
  }

  /**
   * Read the per-field {@code recordbuf.json_name} option, or <strong>empty</strong> when absent
   * (the caller defaults it to the proto3 JSON mapping, mirroring {@link #protobufJavaFor}'s
   * empty-on-absence contract).
   */
  static String jsonNameFor(FieldDescriptorProto f) {
    return jsonNameFor(
        f.getOptions().getUnknownFields(), f.getOptions().getUninterpretedOptionList());
  }

  private static String jsonNameFor(
      UnknownFieldSet unknownFields, List<UninterpretedOption> uninterpreted) {
    UnknownFieldSet.Field f = unknownFields.getField(FIELD_JSON_NAME_TAG);
    if (!f.getLengthDelimitedList().isEmpty()) {
      return f.getLengthDelimitedList().get(0).toStringUtf8();
    }
    for (UninterpretedOption opt : uninterpreted) {
      if (opt.hasStringValue() && optionName(opt).equals(FIELD_JSON_NAME_NAME)) {
        return opt.getStringValue().toStringUtf8();
      }
    }
    return EMPTY_PROTOBUF_JAVA;
  }

  /**
   * Read the per-field {@code recordbuf.json_ignored} bool, or {@code false} when absent. Mirrors
   * {@link #jacksonToggleFor}'s two-path shape.
   */
  static boolean jsonIgnoredFor(FieldDescriptorProto f) {
    return jsonIgnoredFor(
        f.getOptions().getUnknownFields(), f.getOptions().getUninterpretedOptionList());
  }

  private static boolean jsonIgnoredFor(
      UnknownFieldSet unknownFields, List<UninterpretedOption> uninterpreted) {
    UnknownFieldSet.Field f = unknownFields.getField(FIELD_JSON_IGNORED_TAG);
    if (!f.getVarintList().isEmpty()) {
      return f.getVarintList().get(0) != 0;
    }
    for (UninterpretedOption opt : uninterpreted) {
      if (optionName(opt).equals(FIELD_JSON_IGNORED_NAME) && opt.hasStringValue()) {
        return Boolean.parseBoolean(opt.getStringValue().toStringUtf8());
      }
    }
    return false;
  }

  /**
   * Read the per-field {@code recordbuf.java_type} option, or {@code null} when absent. An
   * explicitly empty value is NOT normalized to absent — the caller fails loud on it (R3).
   */
  @Nullable
  static String javaTypeFor(FieldDescriptorProto f) {
    return javaTypeFor(
        f.getOptions().getUnknownFields(), f.getOptions().getUninterpretedOptionList());
  }

  @Nullable
  private static String javaTypeFor(
      UnknownFieldSet unknownFields, List<UninterpretedOption> uninterpreted) {
    return stringOptionFor(unknownFields, uninterpreted, FIELD_JAVA_TYPE_TAG, FIELD_JAVA_TYPE_NAME);
  }

  /**
   * Read a per-field string option by tag (or, uncompiled, by name), or {@code null} when absent.
   * An explicitly empty value is NOT normalized to absent.
   */
  @Nullable
  private static String stringOptionFor(
      UnknownFieldSet unknownFields,
      List<UninterpretedOption> uninterpreted,
      int tag,
      String name) {
    UnknownFieldSet.Field f = unknownFields.getField(tag);
    if (!f.getLengthDelimitedList().isEmpty()) {
      return f.getLengthDelimitedList().get(0).toStringUtf8();
    }
    for (UninterpretedOption opt : uninterpreted) {
      if (opt.hasStringValue() && optionName(opt).equals(name)) {
        return opt.getStringValue().toStringUtf8();
      }
    }
    return null;
  }

  /**
   * Read the per-field {@code recordbuf.jackson_format} option into the model, or {@code null} when
   * absent. An unrecognized value fails loud (an authoring error, never silently coerced); a set
   * option on a file without the {@code recordbuf.jackson} toggle is caught by the caller.
   */
  @Nullable
  private static JacksonTemporalFormat jacksonFormatFor(
      UnknownFieldSet unknownFields, List<UninterpretedOption> uninterpreted) {
    UnknownFieldSet.Field f = unknownFields.getField(FIELD_JACKSON_FORMAT_TAG);
    if (!f.getLengthDelimitedList().isEmpty()) {
      return JacksonTemporalFormat.parse(f.getLengthDelimitedList().get(0).toStringUtf8());
    }
    for (UninterpretedOption opt : uninterpreted) {
      if (optionName(opt).equals(FIELD_JACKSON_FORMAT_NAME) && opt.hasStringValue()) {
        return JacksonTemporalFormat.parse(opt.getStringValue().toStringUtf8());
      }
    }
    return null;
  }

  /**
   * Read the per-oneof {@code recordbuf.json_oneof} discriminator property name, or {@code null}
   * when absent (the default discriminator is {@code <oneofName>}).
   */
  @Nullable
  private static String jacksonOneofFor(
      UnknownFieldSet unknownFields, List<UninterpretedOption> uninterpreted) {
    UnknownFieldSet.Field f = unknownFields.getField(ONEOF_JSON_ONEOF_TAG);
    if (!f.getLengthDelimitedList().isEmpty()) {
      return f.getLengthDelimitedList().get(0).toStringUtf8();
    }
    for (UninterpretedOption opt : uninterpreted) {
      if (optionName(opt).equals(ONEOF_JSON_ONEOF_NAME) && opt.hasStringValue()) {
        return opt.getStringValue().toStringUtf8();
      }
    }
    return null;
  }

  /**
   * Read this file's {@code recordbuf.graphql} bool option, or {@code null} when neither path
   * carries it (the caller's flag, then the built-in default of off, decide). Same two-path shape
   * as {@link #jacksonToggleFor}.
   */
  @Nullable
  private static Boolean graphqlToggleFor(
      UnknownFieldSet unknownFields, List<UninterpretedOption> uninterpreted) {
    return fileBoolOption(unknownFields, uninterpreted, FILE_GRAPHQL_TAG, FILE_GRAPHQL_NAME);
  }

  /**
   * Read a file-level bool option by tag (the compiled path, a varint) or by name (the
   * uninterpreted path), or {@code null} when neither carries it.
   */
  @Nullable
  private static Boolean fileBoolOption(
      UnknownFieldSet unknownFields,
      List<UninterpretedOption> uninterpreted,
      int tag,
      String name) {
    UnknownFieldSet.Field f = unknownFields.getField(tag);
    if (!f.getVarintList().isEmpty()) {
      return f.getVarintList().get(f.getVarintList().size() - 1) != 0;
    }
    for (UninterpretedOption opt : uninterpreted) {
      if (optionName(opt).equals(name) && opt.hasStringValue()) {
        return Boolean.parseBoolean(opt.getStringValue().toStringUtf8());
      }
    }
    return null;
  }

  /**
   * Read the per-field {@code recordbuf.ref} option, or {@code null} when absent. Repeated
   * occurrences merge as the wire format merges a message field, which is concatenating their
   * bytes. Like {@code recordbuf.constraints}, only the compiled path is read: protoc always
   * interprets a message-typed option when the options import resolves.
   */
  private static Relations.@Nullable RefOption refOptionFor(
      UnknownFieldSet unknownFields, String fieldName) {
    UnknownFieldSet set = optionMessage(unknownFields, FIELD_REF_TAG, FIELD_REF_NAME, fieldName);
    if (set == null) return null;
    String type = lastString(set, 1);
    String edge = lastString(set, 2);
    return new Relations.RefOption(
        type == null ? "" : type, edge == null ? "" : edge, lastString(set, 3));
  }

  /**
   * Read the message's {@code recordbuf.entity} option, or {@code null} when absent. A missing
   * {@code resolvable} defaults to true; a missing key reads as empty and fails validation.
   */
  @Nullable
  static EntityKey entityKeyFor(UnknownFieldSet unknownFields) {
    UnknownFieldSet set = optionMessage(unknownFields, MESSAGE_ENTITY_TAG, MESSAGE_ENTITY_NAME, "");
    if (set == null) return null;
    String key = lastString(set, 1);
    Long resolvable = lastVarint(set, 2);
    return new EntityKey(key == null ? "" : key, resolvable == null || resolvable != 0);
  }

  /** The merged submessage of a message-typed option at {@code tag}, or {@code null} if unset. */
  @Nullable
  private static UnknownFieldSet optionMessage(
      UnknownFieldSet unknownFields, int tag, String optionName, String owner) {
    UnknownFieldSet.Field entries = unknownFields.getField(tag);
    if (entries.getLengthDelimitedList().isEmpty()) return null;
    try {
      return UnknownFieldSet.parseFrom(concat(entries.getLengthDelimitedList()));
    } catch (IOException e) {
      throw new IllegalStateException(optionName + " on \"" + owner + "\" is malformed: " + e, e);
    }
  }

  private static @Nullable String lastString(UnknownFieldSet set, int number) {
    List<ByteString> values = set.getField(number).getLengthDelimitedList();
    return values.isEmpty() ? null : values.get(values.size() - 1).toStringUtf8();
  }

  /**
   * Read the message's {@code recordbuf.graphql_usage} option, or {@link GraphQlUsage#DEFAULT} when
   * neither path carries it. The compiled path is a varint unknown field at {@link
   * #MESSAGE_GRAPHQL_USAGE_TAG}; the uninterpreted path is an identifier value naming a {@code
   * GraphQlUsage} constant. A value that is not one of the four fails loading.
   */
  private static GraphQlUsage graphqlUsageFor(String messageName, MessageOptions options) {
    List<Long> varints =
        options.getUnknownFields().getField(MESSAGE_GRAPHQL_USAGE_TAG).getVarintList();
    if (!varints.isEmpty()) {
      long number = varints.get(varints.size() - 1);
      return switch ((int) number) {
        case 0 -> GraphQlUsage.DEFAULT;
        case 1 -> GraphQlUsage.OUTPUT;
        case 2 -> GraphQlUsage.INPUT;
        case 3 -> GraphQlUsage.BOTH;
        default -> throw badGraphqlUsage(messageName, Long.toString(number));
      };
    }
    for (UninterpretedOption opt : options.getUninterpretedOptionList()) {
      if (optionName(opt).equals(MESSAGE_GRAPHQL_USAGE_NAME)) {
        return switch (opt.getIdentifierValue()) {
          case "RECORDBUF_GRAPHQL_DEFAULT" -> GraphQlUsage.DEFAULT;
          case "RECORDBUF_GRAPHQL_OUTPUT" -> GraphQlUsage.OUTPUT;
          case "RECORDBUF_GRAPHQL_INPUT" -> GraphQlUsage.INPUT;
          case "RECORDBUF_GRAPHQL_BOTH" -> GraphQlUsage.BOTH;
          default -> throw badGraphqlUsage(messageName, "\"" + opt.getIdentifierValue() + "\"");
        };
      }
    }
    return GraphQlUsage.DEFAULT;
  }

  private static IllegalStateException badGraphqlUsage(String messageName, String value) {
    return new IllegalStateException(
        MESSAGE_GRAPHQL_USAGE_NAME
            + " on message \""
            + messageName
            + "\" has the unknown value "
            + value
            + "; expected RECORDBUF_GRAPHQL_DEFAULT, _OUTPUT, _INPUT or _BOTH");
  }

  /** Map an {@code AvroControl} wire value to the model's {@link AvroToggle}. */
  private static AvroToggle avroFromInt(long v) {
    int w = (int) v;
    return switch (w) {
      case 1 -> AvroToggle.ON;
      case 2 -> AvroToggle.OFF;
      // RECORDBUF_AVRO_NONE(0) and any unrecognized value both mean "unset per-file": fall through
      // to the global flag / default.
      default -> AvroToggle.NEUTRAL;
    };
  }
}
