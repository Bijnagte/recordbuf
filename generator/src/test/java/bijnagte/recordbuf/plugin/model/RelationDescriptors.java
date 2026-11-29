package bijnagte.recordbuf.plugin.model;

import com.google.protobuf.ByteString;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Label;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Type;
import com.google.protobuf.DescriptorProtos.FieldOptions;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileOptions;
import com.google.protobuf.DescriptorProtos.MessageOptions;
import com.google.protobuf.UnknownFieldSet;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * Hand-built descriptors for the relationship and entity-key option tests: the options ride the
 * descriptor's unknown fields at their assigned tags, exactly as a resolved extension does.
 */
@SuppressWarnings("BadImport")
public final class RelationDescriptors {

  public static final String PACKAGE = "shop";

  private static final int JAVA_TYPE_TAG = 50010;
  private static final int JSON_NAME_TAG = 50006;
  private static final int JSON_IGNORED_TAG = 50007;
  private static final int GRAPHQL_TAG = 50014;
  private static final int ENTITY_TAG = 50015;
  private static final int REF_TAG = 50016;

  private RelationDescriptors() {}

  public static FieldDescriptorProto.Builder field(
      String name, int number, Type type, Label label) {
    return FieldDescriptorProto.newBuilder()
        .setName(name)
        .setNumber(number)
        .setType(type)
        .setLabel(label);
  }

  public static FieldDescriptorProto.Builder stringField(String name, int number) {
    return field(name, number, Type.TYPE_STRING, Label.LABEL_OPTIONAL);
  }

  public static FieldDescriptorProto.Builder repeatedStringField(String name, int number) {
    return field(name, number, Type.TYPE_STRING, Label.LABEL_REPEATED);
  }

  private static UnknownFieldSet.Builder withString(
      UnknownFieldSet.Builder set, int tag, String value) {
    return set.addField(
        tag,
        UnknownFieldSet.Field.newBuilder()
            .addLengthDelimited(ByteString.copyFromUtf8(value))
            .build());
  }

  public static FieldDescriptorProto.Builder withJavaType(
      FieldDescriptorProto.Builder f, String fqcn) {
    return withFieldOption(
        f, withString(UnknownFieldSet.newBuilder(), JAVA_TYPE_TAG, fqcn).build());
  }

  public static FieldDescriptorProto.Builder withJsonName(
      FieldDescriptorProto.Builder f, String name) {
    return withFieldOption(
        f, withString(UnknownFieldSet.newBuilder(), JSON_NAME_TAG, name).build());
  }

  public static FieldDescriptorProto.Builder withJsonIgnored(FieldDescriptorProto.Builder f) {
    return withFieldOption(
        f,
        UnknownFieldSet.newBuilder()
            .addField(JSON_IGNORED_TAG, UnknownFieldSet.Field.newBuilder().addVarint(1).build())
            .build());
  }

  /** The {@code (recordbuf.ref)} option; a {@code null} key leaves the optional key unset. */
  public static FieldDescriptorProto.Builder withRef(
      FieldDescriptorProto.Builder f, String type, String edge, @Nullable String key) {
    UnknownFieldSet.Builder ref = UnknownFieldSet.newBuilder();
    withString(ref, 1, type);
    withString(ref, 2, edge);
    if (key != null) withString(ref, 3, key);
    UnknownFieldSet option =
        UnknownFieldSet.newBuilder()
            .addField(
                REF_TAG,
                UnknownFieldSet.Field.newBuilder()
                    .addLengthDelimited(ref.build().toByteString())
                    .build())
            .build();
    return withFieldOption(f, option);
  }

  private static FieldDescriptorProto.Builder withFieldOption(
      FieldDescriptorProto.Builder f, UnknownFieldSet option) {
    FieldOptions merged =
        f.getOptions().toBuilder()
            .setUnknownFields(
                UnknownFieldSet.newBuilder(f.getOptions().getUnknownFields())
                    .mergeFrom(option)
                    .build())
            .build();
    return f.setOptions(merged);
  }

  /** The {@code (recordbuf.entity)} option; a {@code null} resolvable leaves it unset. */
  public static DescriptorProto.Builder withEntity(
      DescriptorProto.Builder m, String key, @Nullable Boolean resolvable) {
    UnknownFieldSet.Builder entity = UnknownFieldSet.newBuilder();
    withString(entity, 1, key);
    if (resolvable != null) {
      entity.addField(2, UnknownFieldSet.Field.newBuilder().addVarint(resolvable ? 1 : 0).build());
    }
    UnknownFieldSet option =
        UnknownFieldSet.newBuilder()
            .addField(
                ENTITY_TAG,
                UnknownFieldSet.Field.newBuilder()
                    .addLengthDelimited(entity.build().toByteString())
                    .build())
            .build();
    return m.setOptions(MessageOptions.newBuilder().setUnknownFields(option).build());
  }

  public static DescriptorProto.Builder message(
      String name, FieldDescriptorProto.Builder... fields) {
    DescriptorProto.Builder m = DescriptorProto.newBuilder().setName(name);
    for (FieldDescriptorProto.Builder f : fields) m.addField(f);
    return m;
  }

  /** A file with the given messages and, when non-null, an explicit {@code recordbuf.graphql}. */
  public static FileDescriptorProto file(
      String name, @Nullable Boolean graphql, DescriptorProto.Builder... messages) {
    FileDescriptorProto.Builder file =
        FileDescriptorProto.newBuilder().setName(name).setPackage(PACKAGE);
    for (DescriptorProto.Builder m : messages) file.addMessageType(m);
    if (graphql != null) {
      file.setOptions(
          FileOptions.newBuilder()
              .setUnknownFields(
                  UnknownFieldSet.newBuilder()
                      .addField(
                          GRAPHQL_TAG,
                          UnknownFieldSet.Field.newBuilder().addVarint(graphql ? 1 : 0).build())
                      .build()));
    }
    return file.build();
  }

  /** Loads {@code target} after registering every file of the request in a {@link FileTable}. */
  public static ProtoFile load(FileDescriptorProto target, FileDescriptorProto... others) {
    FileTable table = new FileTable("");
    table.addAll(Stream.concat(Stream.of(target), Arrays.stream(others)).toList());
    return new ModelLoader(table, PACKAGE).load(target);
  }

  public static Message messageNamed(ProtoFile file, String name) {
    List<Message> all = file.messages();
    return all.stream().filter(m -> m.name().equals(name)).findFirst().orElseThrow();
  }

  /** The resolved relationship of the field, which the test expects to be present. */
  public static Ref refOf(Message message, String fieldName) {
    return Objects.requireNonNull(fieldNamed(message, fieldName).ref(), fieldName + " has no ref");
  }

  public static Field fieldNamed(Message message, String name) {
    return message.fields().stream().filter(f -> f.name().equals(name)).findFirst().orElseThrow();
  }
}
