package bijnagte.recordbuf.plugin.graphql;

import static bijnagte.recordbuf.plugin.model.RelationDescriptors.field;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.message;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.repeatedStringField;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.stringField;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.withEntity;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.withJavaType;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.withJsonName;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.withRef;

import bijnagte.recordbuf.plugin.core.ViewSchemas;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.GraphQlInputs;
import bijnagte.recordbuf.plugin.model.IdentityCases;
import bijnagte.recordbuf.plugin.model.ModelLoader;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import com.google.protobuf.ByteString;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumDescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumValueDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Label;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Type;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileOptions;
import com.google.protobuf.DescriptorProtos.MessageOptions;
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto;
import com.google.protobuf.UnknownFieldSet;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorRequest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Hand-built descriptors for the GraphQL bridge tests: a small shop schema with the shapes the
 * schema and wiring generators must cover: a oneof of messages, a scalar and an enum, a oneof case
 * of a message from another package, a map, formats, well-known types, relationships and entities
 * including a stub.
 */
@SuppressWarnings("BadImport")
public final class GraphQlFixtures {

  public static final String SHOP_FILE = "shop/shop.proto";
  public static final String OTHER_FILE = "other/other.proto";
  public static final String UUID = "java.util.UUID";

  private static final int FIELD_KEY_JAVA_TYPE_TAG = 50011;
  private static final int ONEOF_JSON_ONEOF_TAG = 50008;
  private static final int FILE_JACKSON_TAG = 50004;
  private static final int FIELD_CONSTRAINTS_TAG = 50013;
  private static final int MESSAGE_GRAPHQL_USAGE_TAG = 50019;
  private static final int FILE_GRAPHQL_TAG = 50014;

  private GraphQlFixtures() {}

  // --- descriptor helpers ---

  public static FieldDescriptorProto.Builder scalar(String name, int number, Type type) {
    return field(name, number, type, Label.LABEL_OPTIONAL);
  }

  public static FieldDescriptorProto.Builder repeated(String name, int number, Type type) {
    return field(name, number, type, Label.LABEL_REPEATED);
  }

  public static FieldDescriptorProto.Builder typed(
      String name, int number, Type type, String typeName, Label label) {
    return field(name, number, type, label).setTypeName(typeName);
  }

  public static FieldDescriptorProto.Builder messageField(
      String name, int number, String typeName) {
    return typed(name, number, Type.TYPE_MESSAGE, typeName, Label.LABEL_OPTIONAL);
  }

  public static FieldDescriptorProto.Builder enumField(String name, int number, String typeName) {
    return typed(name, number, Type.TYPE_ENUM, typeName, Label.LABEL_OPTIONAL);
  }

  /** A proto3 {@code optional} scalar, with its synthetic oneof. */
  public static DescriptorProto.Builder withOptional(
      DescriptorProto.Builder m, FieldDescriptorProto.Builder f) {
    int index = m.getOneofDeclCount();
    m.addOneofDecl(OneofDescriptorProto.newBuilder().setName("_" + f.getName()));
    return m.addField(f.setProto3Optional(true).setOneofIndex(index));
  }

  /** Sets {@code recordbuf.graphql_usage} on {@code m}: 1 OUTPUT, 2 INPUT, 3 BOTH. */
  public static DescriptorProto.Builder withUsage(DescriptorProto.Builder m, long usage) {
    UnknownFieldSet option =
        UnknownFieldSet.newBuilder(m.getOptions().getUnknownFields())
            .addField(
                MESSAGE_GRAPHQL_USAGE_TAG,
                UnknownFieldSet.Field.newBuilder().addVarint(usage).build())
            .build();
    return m.setOptions(m.getOptions().toBuilder().setUnknownFields(option));
  }

  /** Sets {@code recordbuf.constraints = {not_null: true}} on {@code f}. */
  public static FieldDescriptorProto.Builder withNotNull(FieldDescriptorProto.Builder f) {
    UnknownFieldSet constraints =
        UnknownFieldSet.newBuilder()
            .addField(1, UnknownFieldSet.Field.newBuilder().addVarint(1).build())
            .build();
    UnknownFieldSet option =
        UnknownFieldSet.newBuilder(f.getOptions().getUnknownFields())
            .addField(
                FIELD_CONSTRAINTS_TAG,
                UnknownFieldSet.Field.newBuilder()
                    .addLengthDelimited(constraints.toByteString())
                    .build())
            .build();
    return f.setOptions(f.getOptions().toBuilder().setUnknownFields(option));
  }

  /** Declares a real oneof on {@code m} holding {@code members}. */
  public static DescriptorProto.Builder withOneof(
      DescriptorProto.Builder m, String name, FieldDescriptorProto.Builder... members) {
    int index = m.getOneofDeclCount();
    m.addOneofDecl(OneofDescriptorProto.newBuilder().setName(name));
    for (FieldDescriptorProto.Builder member : members) {
      m.addField(member.setOneofIndex(index));
    }
    return m;
  }

  /** Sets {@code recordbuf.json_oneof} on the oneof {@code oneofName} of {@code m}. */
  public static DescriptorProto.Builder withJsonOneof(
      DescriptorProto.Builder m, String oneofName, String jsonOneof) {
    for (OneofDescriptorProto.Builder oneof : m.getOneofDeclBuilderList()) {
      if (oneof.getName().equals(oneofName)) {
        oneof.setOptions(
            oneof.getOptions().toBuilder()
                .setUnknownFields(
                    UnknownFieldSet.newBuilder()
                        .addField(
                            ONEOF_JSON_ONEOF_TAG,
                            UnknownFieldSet.Field.newBuilder()
                                .addLengthDelimited(ByteString.copyFromUtf8(jsonOneof))
                                .build())
                        .build()));
      }
    }
    return m;
  }

  /** Declares {@code map<keyType, valueType> name = number} on {@code m}. */
  public static DescriptorProto.Builder withMap(
      DescriptorProto.Builder m,
      String name,
      int number,
      Type keyType,
      Type valueType,
      @Nullable String valueTypeName) {
    String entryName = JavaCase.pascal(name) + "Entry";
    FieldDescriptorProto.Builder value = scalar("value", 2, valueType);
    if (valueTypeName != null) {
      value.setTypeName(valueTypeName);
    }
    m.addNestedType(
        DescriptorProto.newBuilder()
            .setName(entryName)
            .addField(scalar("key", 1, keyType))
            .addField(value)
            .setOptions(MessageOptions.newBuilder().setMapEntry(true)));
    return m.addField(
        typed(
            name,
            number,
            Type.TYPE_MESSAGE,
            ".shop." + m.getName() + "." + entryName,
            Label.LABEL_REPEATED));
  }

  /** Sets {@code recordbuf.key_java_type} on the map field {@code fieldName} of {@code m}. */
  public static DescriptorProto.Builder withMapKeyJavaType(
      DescriptorProto.Builder m, String fieldName, String javaType) {
    for (FieldDescriptorProto.Builder f : m.getFieldBuilderList()) {
      if (f.getName().equals(fieldName)) {
        f.setOptions(
            f.getOptions().toBuilder()
                .setUnknownFields(
                    UnknownFieldSet.newBuilder()
                        .addField(
                            FIELD_KEY_JAVA_TYPE_TAG,
                            UnknownFieldSet.Field.newBuilder()
                                .addLengthDelimited(ByteString.copyFromUtf8(javaType))
                                .build())
                        .build()));
      }
    }
    return m;
  }

  public static EnumDescriptorProto.Builder enumType(String name, String... values) {
    EnumDescriptorProto.Builder e = EnumDescriptorProto.newBuilder().setName(name);
    for (int i = 0; i < values.length; i++) {
      e.addValue(EnumValueDescriptorProto.newBuilder().setName(values[i]).setNumber(i));
    }
    return e;
  }

  /** A file; {@code graphql} and {@code jackson} are the explicit file options, null when unset. */
  public static FileDescriptorProto.Builder file(
      String name, String pkg, @Nullable Boolean graphql, @Nullable Boolean jackson) {
    UnknownFieldSet.Builder options = UnknownFieldSet.newBuilder();
    if (graphql != null) {
      options.addField(
          FILE_GRAPHQL_TAG, UnknownFieldSet.Field.newBuilder().addVarint(graphql ? 1 : 0).build());
    }
    if (jackson != null) {
      options.addField(
          FILE_JACKSON_TAG, UnknownFieldSet.Field.newBuilder().addVarint(jackson ? 1 : 0).build());
    }
    return FileDescriptorProto.newBuilder()
        .setName(name)
        .setPackage(pkg)
        .setSyntax("proto3")
        .setOptions(FileOptions.newBuilder().setUnknownFields(options.build()));
  }

  /** A single-file {@code shop} package holding {@code messages}. */
  public static FileDescriptorProto shopFile(
      List<EnumDescriptorProto.Builder> enums, DescriptorProto.Builder... messages) {
    FileDescriptorProto.Builder f = file(SHOP_FILE, "shop", null, null);
    enums.forEach(f::addEnumType);
    for (DescriptorProto.Builder m : messages) {
      f.addMessageType(m);
    }
    return f.build();
  }

  // --- the shop schema ---

  public static final String TIMESTAMP = ".google.protobuf.Timestamp";

  /** {@code other.Badge}: a message from another package, so a oneof case of it is wrapped. */
  public static FileDescriptorProto otherFile() {
    return file(OTHER_FILE, "other", null, null)
        .addMessageType(message("Badge", stringField("label", 1)))
        .build();
  }

  /** The shop file: Pet and Order entities, a stub Customer, and the shapes around them. */
  public static FileDescriptorProto shop() {
    DescriptorProto.Builder pet =
        withEntity(
            message(
                "Pet",
                withJavaType(stringField("id", 1), UUID),
                withJsonName(stringField("name", 2), "displayName"),
                enumField("status", 6, ".shop.PetStatus"),
                messageField("added_at", 7, TIMESTAMP),
                repeated("tags", 8, Type.TYPE_STRING),
                scalar("price_cents", 9, Type.TYPE_INT64)),
            "id",
            null);
    withOptional(pet, scalar("nickname", 10, Type.TYPE_STRING));
    withOneof(
        pet,
        "kind",
        messageField("dog", 3, ".shop.Dog"),
        messageField("cat", 4, ".shop.Cat"),
        messageField("bird", 5, ".shop.Bird"),
        scalar("sku", 11, Type.TYPE_STRING),
        enumField("condition", 12, ".shop.PetStatus"),
        messageField("badge", 13, ".other.Badge"));

    DescriptorProto.Builder order =
        withEntity(
            message(
                "Order",
                withJavaType(stringField("id", 1), UUID),
                withRef(withJavaType(repeatedStringField("pet_ids", 2), UUID), "Pet", "pets", null),
                withRef(stringField("customer_id", 3), "Customer", "customer", null),
                scalar("total_cents", 4, Type.TYPE_INT64)),
            "id",
            null);
    withMap(order, "attributes", 5, Type.TYPE_STRING, Type.TYPE_STRING, null);
    withMap(order, "cats", 6, Type.TYPE_STRING, Type.TYPE_MESSAGE, ".shop.Cat");

    // Leaf shapes kept off Pet so Pet stays a narrow (single-chunk) message.
    DescriptorProto.Builder specimen =
        message(
            "Specimen",
            scalar("legs", 1, Type.TYPE_UINT32),
            messageField("extra", 2, ".google.protobuf.Struct"),
            messageField("mask", 3, ".google.protobuf.FieldMask"),
            scalar("avatar", 4, Type.TYPE_BYTES),
            messageField("rating", 5, ".google.protobuf.Int32Value"),
            repeated("scores", 6, Type.TYPE_DOUBLE),
            messageField("lifespan", 7, ".google.protobuf.Duration"),
            repeated("labels", 8, Type.TYPE_STRING));

    DescriptorProto.Builder customer =
        withEntity(message("Customer", stringField("id", 1)), "id", false);

    return shopFile(
        List.of(enumType("PetStatus", "PET_STATUS_UNSPECIFIED", "PET_STATUS_AVAILABLE")),
        message("Dog", stringField("breed", 1)),
        message("Cat", scalar("indoor", 1, Type.TYPE_BOOL)),
        message("Bird", stringField("species", 1)),
        pet,
        specimen,
        order,
        customer);
  }

  // --- loading and requests ---

  /** The type table of a request holding {@code files}. */
  public static FileTable table(FileDescriptorProto... files) {
    FileTable table = new FileTable("");
    table.addAll(List.of(files));
    return table;
  }

  /**
   * The model of {@code target}, loaded the way a generation run loads it: against a request that
   * generates every file of {@code files}, so the identity-subtype decisions are applied.
   */
  public static ProtoFile load(FileDescriptorProto target, FileDescriptorProto... files) {
    FileTable table = table(files);
    Map<String, ProtoFile> plain = new LinkedHashMap<>();
    for (FileDescriptorProto f : files) {
      plain.put(f.getName(), new ModelLoader(table, table.javaPackage(f)).load(f));
    }
    IdentityCases identity = IdentityCases.of(table, plain);
    ProtoFile model = plain.get(target.getName());
    if (model == null) {
      model = new ModelLoader(table, table.javaPackage(target)).load(target);
    }
    return identity.apply(model);
  }

  /** The input index of a request that generates every file of {@code files} with the bridge on. */
  public static GraphQlInputs inputs(FileDescriptorProto... files) {
    FileTable table = table(files);
    Map<String, ProtoFile> models = new LinkedHashMap<>();
    for (FileDescriptorProto f : files) {
      models.put(f.getName(), load(f, files));
    }
    return GraphQlInputs.of(table, models, f -> true);
  }

  /** A generation request for {@code toGenerate}, with every file of {@code all} in scope. */
  public static CodeGeneratorRequest request(
      String parameter, List<String> toGenerate, FileDescriptorProto... all) {
    CodeGeneratorRequest.Builder request =
        CodeGeneratorRequest.newBuilder().setParameter(parameter);
    List<FileDescriptorProto> files = new ArrayList<>(List.of(all));
    files.forEach(request::addProtoFile);
    toGenerate.forEach(request::addFileToGenerate);
    return request.build();
  }

  // --- views ---

  /** The file of {@link #viewZoo()}. */
  public static final String ZOO_FILE = "zoo.proto";

  /**
   * A file that imports the {@link ViewSchemas#shop() view shop} and declares {@code Animal}, a
   * composite of the shop's {@code PetId} and {@code PetData} views in another file.
   */
  public static FileDescriptorProto viewZoo() {
    return FileDescriptorProto.newBuilder()
        .setName(ZOO_FILE)
        .setPackage("zoo")
        .setSyntax("proto3")
        .addDependency(ViewSchemas.SHOP)
        .addMessageType(
            ViewSchemas.message(
                "Animal",
                ViewSchemas.flat("pet_id", 1, "PetId", true),
                ViewSchemas.flat("data", 2, "PetData", true),
                ViewSchemas.field("habitat", 3, Type.TYPE_STRING)))
        .build();
  }

  /** The file of {@link #viewTags()}. */
  public static final String TAGS_FILE = "tags.proto";

  /**
   * A second file of package {@code shop}: the view {@code Labels} (a list, a map, a to-one and a
   * to-many edge to {@code Owner}, a primitive and the enum {@code Grade}), flattened as a nullable
   * field by {@code Box} and as a required one by {@code Crate}.
   */
  public static FileDescriptorProto viewTags() {
    DescriptorProto.Builder labels =
        ViewSchemas.view(
            "Labels",
            repeatedStringField("tags", 1),
            withRef(stringField("owner_id", 3), "Owner", "owner", null),
            withRef(repeatedStringField("friend_ids", 4), "Owner", "friends", null),
            ViewSchemas.field("rank", 5, Type.TYPE_INT32),
            enumField("grade", 6, ".shop.Grade"));
    withMap(labels, "attrs", 2, Type.TYPE_STRING, Type.TYPE_STRING, null);
    return FileDescriptorProto.newBuilder()
        .setName(TAGS_FILE)
        .setPackage("shop")
        .setSyntax("proto3")
        .addEnumType(enumType("Grade", "GRADE_UNSPECIFIED", "GRADE_A"))
        .addMessageType(message("Owner", stringField("id", 1)))
        .addMessageType(labels)
        .addMessageType(ViewSchemas.message("Box", ViewSchemas.flat("labels", 1, "Labels", false)))
        .addMessageType(ViewSchemas.message("Crate", ViewSchemas.flat("labels", 1, "Labels", true)))
        .build();
  }

  /**
   * {@code file} with {@code recordbuf.graphql_usage} set on its top-level message {@code name}.
   */
  public static FileDescriptorProto withMessageUsage(
      FileDescriptorProto file, String name, long usage) {
    FileDescriptorProto.Builder out = file.toBuilder();
    for (DescriptorProto.Builder m : out.getMessageTypeBuilderList()) {
      if (m.getName().equals(name)) {
        withUsage(m, usage);
        return out.build();
      }
    }
    throw new IllegalArgumentException(file.getName() + " has no message " + name);
  }

  /** The outputs of a GraphQL-on generation of {@code generating}: output path -> content. */
  public static Map<String, String> generateViews(
      List<FileDescriptorProto> files, String... generating) {
    return ViewSchemas.generate("graphql=on,avro=off", files, generating);
  }

  /** Name casing the fixture uses for map entry types. */
  private static final class JavaCase {
    static String pascal(String name) {
      return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }
  }
}
