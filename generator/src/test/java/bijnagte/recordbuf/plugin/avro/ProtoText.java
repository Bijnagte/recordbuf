package bijnagte.recordbuf.plugin.avro;

import com.google.protobuf.AnyProto;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumDescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumValueDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Label;
import com.google.protobuf.DescriptorProtos.FieldOptions;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileOptions;
import com.google.protobuf.DescriptorProtos.MessageOptions;
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto;
import com.google.protobuf.Descriptors.DescriptorValidationException;
import com.google.protobuf.Descriptors.FileDescriptor;
import com.google.protobuf.DurationProto;
import com.google.protobuf.EmptyProto;
import com.google.protobuf.FieldMaskProto;
import com.google.protobuf.StructProto;
import com.google.protobuf.TimestampProto;
import com.google.protobuf.WrappersProto;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import recordbuf.RecordbufOptions;

/**
 * A small parser for the subset of {@code .proto} syntax the Avro wrapper tests need, so a shape is
 * written as proto text instead of descriptor builders: messages (nested), enums, {@code oneof}
 * groups, {@code map<K, V>} fields, {@code repeated} and {@code optional} fields, well-known types
 * and the {@code [java_type = "..."]} field option. A name resolves against the declaring message's
 * scopes outwards, then the package.
 */
final class ProtoText {

  private static final Map<String, FieldDescriptorProto.Type> SCALARS = scalars();

  private static final Map<String, FileDescriptor> WELL_KNOWN = wellKnown();

  private final String pkg;
  private final List<String> tokens;
  private int cursor;
  private final Map<String, Boolean> declared = new LinkedHashMap<>();
  private final Set<FileDescriptor> dependencies = new LinkedHashSet<>();

  private ProtoText(String pkg, String text) {
    this.pkg = pkg;
    this.tokens = tokenize(text);
  }

  /** A parsed file, built against the well-known type files and the files it imports. */
  record Parsed(FileDescriptor descriptor) {

    /** The file as a descriptor proto, for a request. */
    FileDescriptorProto file() {
      return descriptor.toProto();
    }

    /** Every file a request carrying this one needs, dependencies first. */
    List<FileDescriptor> closure() {
      List<FileDescriptor> out = new ArrayList<>();
      collect(descriptor, out);
      return out;
    }

    private static void collect(FileDescriptor file, List<FileDescriptor> out) {
      for (FileDescriptor dependency : file.getDependencies()) {
        collect(dependency, out);
      }
      if (!out.contains(file)) {
        out.add(file);
      }
    }
  }

  /**
   * Parses {@code text} as the file {@code name} of {@code pkg}.
   *
   * @param name the file name, such as {@code shapes.proto}
   * @param pkg the proto package
   * @param text the file body: top-level messages and enums
   * @param imports earlier files whose types this one may name by their full names
   * @return the file, built with the well-known type files it uses and the imports
   */
  static Parsed parse(String name, String pkg, String text, Parsed... imports) {
    ProtoText parser = new ProtoText(pkg, text);
    parser.declare();
    for (Parsed imported : imports) {
      parser.importFile(imported);
    }
    FileDescriptorProto.Builder file =
        FileDescriptorProto.newBuilder()
            .setName(name)
            .setPackage(pkg)
            .setSyntax("proto3")
            .setOptions(FileOptions.getDefaultInstance());
    parser.cursor = 0;
    while (parser.cursor < parser.tokens.size()) {
      if (parser.peek("enum")) {
        file.addEnumType(parser.enumeration());
      } else {
        file.addMessageType(parser.message(List.of()));
      }
    }
    List<FileDescriptor> deps = new ArrayList<>();
    for (FileDescriptor dependency : parser.dependencies) {
      file.addDependency(dependency.getName());
      deps.add(dependency);
    }
    try {
      return new Parsed(
          FileDescriptor.buildFrom(file.build(), deps.toArray(new FileDescriptor[0])));
    } catch (DescriptorValidationException e) {
      throw new IllegalArgumentException(e);
    }
  }

  private void importFile(Parsed imported) {
    dependencies.add(imported.descriptor());
    collectTypes(imported.file().getPackage(), imported.file().getMessageTypeList(), List.of());
    for (EnumDescriptorProto top : imported.file().getEnumTypeList()) {
      declared.put(imported.file().getPackage() + "." + top.getName(), true);
    }
  }

  private void collectTypes(
      String filePackage, List<DescriptorProto> messages, List<String> scope) {
    for (DescriptorProto message : messages) {
      List<String> inner = new ArrayList<>(scope);
      inner.add(message.getName());
      declared.put(filePackage + "." + String.join(".", inner), false);
      collectTypes(filePackage, message.getNestedTypeList(), inner);
    }
  }

  // ---- pass one: the declared type names ----

  private void declare() {
    cursor = 0;
    while (cursor < tokens.size()) {
      declareType(List.of());
    }
  }

  private void declareType(List<String> scope) {
    String kind = next();
    String name = next();
    List<String> inner = new ArrayList<>(scope);
    inner.add(name);
    declared.put(pkg + "." + String.join(".", inner), kind.equals("enum"));
    expect("{");
    int depth = 1;
    while (depth > 0) {
      String token = next();
      if (token.equals("{")) {
        depth++;
      } else if (token.equals("}")) {
        depth--;
      } else if ((token.equals("message") || token.equals("enum")) && depth == 1) {
        cursor--;
        declareType(inner);
      }
    }
  }

  // ---- pass two: the descriptors ----

  private EnumDescriptorProto enumeration() {
    expect("enum");
    EnumDescriptorProto.Builder out = EnumDescriptorProto.newBuilder().setName(next());
    expect("{");
    while (!peek("}")) {
      String constant = next();
      expect("=");
      out.addValue(
          EnumValueDescriptorProto.newBuilder()
              .setName(constant)
              .setNumber(Integer.parseInt(next())));
      expect(";");
    }
    expect("}");
    return out.build();
  }

  private DescriptorProto message(List<String> scope) {
    expect("message");
    String name = next();
    List<String> inner = new ArrayList<>(scope);
    inner.add(name);
    DescriptorProto.Builder out = DescriptorProto.newBuilder().setName(name);
    expect("{");
    while (!peek("}")) {
      if (peek("message")) {
        out.addNestedType(message(inner));
      } else if (peek("enum")) {
        out.addEnumType(enumeration());
      } else if (peek("oneof")) {
        next();
        int index = out.getOneofDeclCount();
        out.addOneofDecl(OneofDescriptorProto.newBuilder().setName(next()));
        expect("{");
        while (!peek("}")) {
          out.addField(field(out, inner, false).setOneofIndex(index));
        }
        expect("}");
      } else {
        out.addField(field(out, inner, true));
      }
    }
    expect("}");
    // A proto3 optional field sits in a synthetic oneof declared after every real one.
    for (int i = 0; i < out.getFieldCount(); i++) {
      if (out.getField(i).getProto3Optional()) {
        int index = out.getOneofDeclCount();
        out.addOneofDecl(
            OneofDescriptorProto.newBuilder().setName("_" + out.getField(i).getName()));
        out.getFieldBuilder(i).setOneofIndex(index);
      }
    }
    return out.build();
  }

  private FieldDescriptorProto.Builder field(
      DescriptorProto.Builder owner, List<String> scope, boolean allowLabel) {
    Label label = Label.LABEL_OPTIONAL;
    boolean optional = false;
    if (allowLabel && peek("repeated")) {
      next();
      label = Label.LABEL_REPEATED;
    } else if (allowLabel && peek("optional")) {
      next();
      optional = true;
    }
    if (peek("map")) {
      return mapField(owner, scope);
    }
    FieldDescriptorProto.Builder out = FieldDescriptorProto.newBuilder().setLabel(label);
    typeOf(out, next(), scope);
    String name = next();
    out.setName(name).setJsonName(name);
    expect("=");
    out.setNumber(Integer.parseInt(next()));
    options(out);
    expect(";");
    if (optional) {
      out.setProto3Optional(true);
    }
    return out;
  }

  private FieldDescriptorProto.Builder mapField(DescriptorProto.Builder owner, List<String> scope) {
    expect("map");
    expect("<");
    String key = next();
    expect(",");
    String value = next();
    expect(">");
    String name = next();
    expect("=");
    int number = Integer.parseInt(next());
    expect(";");
    String entryName = camel(name) + "Entry";
    FieldDescriptorProto.Builder keyField =
        FieldDescriptorProto.newBuilder()
            .setName("key")
            .setJsonName("key")
            .setNumber(1)
            .setLabel(Label.LABEL_OPTIONAL);
    typeOf(keyField, key, scope);
    FieldDescriptorProto.Builder valueField =
        FieldDescriptorProto.newBuilder()
            .setName("value")
            .setJsonName("value")
            .setNumber(2)
            .setLabel(Label.LABEL_OPTIONAL);
    typeOf(valueField, value, scope);
    owner.addNestedType(
        DescriptorProto.newBuilder()
            .setName(entryName)
            .setOptions(MessageOptions.newBuilder().setMapEntry(true))
            .addField(keyField)
            .addField(valueField));
    return FieldDescriptorProto.newBuilder()
        .setName(name)
        .setJsonName(name)
        .setNumber(number)
        .setLabel(Label.LABEL_REPEATED)
        .setType(FieldDescriptorProto.Type.TYPE_MESSAGE)
        .setTypeName("." + pkg + "." + String.join(".", scope) + "." + entryName);
  }

  private void options(FieldDescriptorProto.Builder out) {
    if (!peek("[")) {
      return;
    }
    next();
    String option = next();
    expect("=");
    String value = next();
    if (!option.equals("java_type")) {
      throw new IllegalArgumentException("unsupported option " + option);
    }
    out.setOptions(
        FieldOptions.newBuilder()
            .setExtension(RecordbufOptions.javaType, value.substring(1, value.length() - 1)));
    expect("]");
  }

  private void typeOf(FieldDescriptorProto.Builder out, String name, List<String> scope) {
    FieldDescriptorProto.Type scalar = SCALARS.get(name);
    if (scalar != null) {
      out.setType(scalar);
      return;
    }
    if (name.startsWith("google.protobuf.")) {
      dependencies.add(WELL_KNOWN.get(wellKnownFile(name)));
      out.setType(FieldDescriptorProto.Type.TYPE_MESSAGE).setTypeName("." + name);
      return;
    }
    for (int depth = scope.size(); depth >= 0; depth--) {
      List<String> prefix = scope.subList(0, depth);
      String candidate =
          pkg + "." + (prefix.isEmpty() ? "" : String.join(".", prefix) + ".") + name;
      Boolean isEnum = declared.get(candidate);
      if (isEnum != null) {
        out.setType(
                isEnum
                    ? FieldDescriptorProto.Type.TYPE_ENUM
                    : FieldDescriptorProto.Type.TYPE_MESSAGE)
            .setTypeName("." + candidate);
        return;
      }
    }
    Boolean imported = declared.get(name);
    if (imported != null) {
      out.setType(
              imported
                  ? FieldDescriptorProto.Type.TYPE_ENUM
                  : FieldDescriptorProto.Type.TYPE_MESSAGE)
          .setTypeName("." + name);
      return;
    }
    throw new IllegalArgumentException("unknown type " + name + " in " + pkg);
  }

  private static String wellKnownFile(String fqn) {
    return switch (fqn) {
      case "google.protobuf.Timestamp" -> "timestamp";
      case "google.protobuf.Duration" -> "duration";
      case "google.protobuf.Empty" -> "empty";
      case "google.protobuf.FieldMask" -> "field_mask";
      case "google.protobuf.Struct", "google.protobuf.Value", "google.protobuf.ListValue" ->
          "struct";
      case "google.protobuf.Any" -> "any";
      default -> "wrappers";
    };
  }

  @SuppressWarnings("StringSplitter") // an empty part is skipped below
  private static String camel(String snake) {
    StringBuilder out = new StringBuilder();
    for (String part : snake.split("_")) {
      if (!part.isEmpty()) {
        out.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
      }
    }
    return out.toString();
  }

  // ---- tokens ----

  private boolean peek(String token) {
    return cursor < tokens.size() && tokens.get(cursor).equals(token);
  }

  private String next() {
    return tokens.get(cursor++);
  }

  private void expect(String token) {
    String actual = next();
    if (!actual.equals(token)) {
      throw new IllegalArgumentException("expected " + token + " but found " + actual);
    }
  }

  private static List<String> tokenize(String text) {
    List<String> out = new ArrayList<>();
    int i = 0;
    while (i < text.length()) {
      char c = text.charAt(i);
      if (Character.isWhitespace(c)) {
        i++;
      } else if (c == '"') {
        int end = text.indexOf('"', i + 1);
        out.add(text.substring(i, end + 1));
        i = end + 1;
      } else if ("{}<>=;,[]".indexOf(c) >= 0) {
        out.add(String.valueOf(c));
        i++;
      } else {
        int end = i;
        while (end < text.length()
            && !Character.isWhitespace(text.charAt(end))
            && "{}<>=;,[]\"".indexOf(text.charAt(end)) < 0) {
          end++;
        }
        out.add(text.substring(i, end));
        i = end;
      }
    }
    return out;
  }

  private static Map<String, FieldDescriptorProto.Type> scalars() {
    Map<String, FieldDescriptorProto.Type> out = new LinkedHashMap<>();
    for (FieldDescriptorProto.Type type : FieldDescriptorProto.Type.values()) {
      if (type != FieldDescriptorProto.Type.TYPE_MESSAGE
          && type != FieldDescriptorProto.Type.TYPE_ENUM
          && type != FieldDescriptorProto.Type.TYPE_GROUP) {
        out.put(type.name().substring("TYPE_".length()).toLowerCase(Locale.ROOT), type);
      }
    }
    return out;
  }

  private static Map<String, FileDescriptor> wellKnown() {
    Map<String, FileDescriptor> out = new LinkedHashMap<>();
    out.put("timestamp", TimestampProto.getDescriptor());
    out.put("duration", DurationProto.getDescriptor());
    out.put("empty", EmptyProto.getDescriptor());
    out.put("field_mask", FieldMaskProto.getDescriptor());
    out.put("struct", StructProto.getDescriptor());
    out.put("any", AnyProto.getDescriptor());
    out.put("wrappers", WrappersProto.getDescriptor());
    return out;
  }
}
