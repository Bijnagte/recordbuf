package bijnagte.recordbuf.plugin.core;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.CodeGenerator;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Label;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Type;
import com.google.protobuf.DescriptorProtos.FieldOptions;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.MessageOptions;
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorRequest;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.io.File;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import recordbuf.EntityKey;
import recordbuf.FlattenOptions;
import recordbuf.JavaAnnotation;
import recordbuf.RecordbufOptions;
import recordbuf.Ref;
import recordbuf.ViewOptions;

/**
 * The view schemas the view emission tests generate from, all in proto package {@code shop}:
 *
 * <ul>
 *   <li>{@code PetId}, {@code PetData} (a oneof {@code kind} and a primitive) and {@code
 *       PetMetadata} views, and {@code Pet}, which requires {@code pet_id} and {@code data} and
 *       flattens a nullable {@code metadata} (AE8, AE9);
 *   <li>{@code PetSummary}, a view that flattens the nullable {@code PetMetadata}, and {@code
 *       Listing}, which requires it;
 *   <li>{@code OrderId}, {@code OrderLineId} (requires {@code OrderId}) and {@code OrderLine}
 *       (AE7);
 *   <li>{@code Outer}, which declares the nested view {@code Inner} and flattens it as a nullable
 *       field (a record cannot implement an interface nested in itself, so it cannot require it),
 *       its nested {@code Sibling}, which requires it, and {@code Holder}, which flattens it as a
 *       nullable field.
 * </ul>
 */
@SuppressWarnings("BadImport")
public final class ViewSchemas {

  public static final String SHOP = "shop.proto";
  public static final String PLAIN = "plain.proto";
  public static final String IDS = "ids.proto";

  private ViewSchemas() {}

  // --- fields and options ---

  public static FieldDescriptorProto.Builder field(String name, int number, Type type) {
    return FieldDescriptorProto.newBuilder()
        .setName(name)
        .setNumber(number)
        .setLabel(Label.LABEL_OPTIONAL)
        .setType(type);
  }

  public static FieldDescriptorProto.Builder messageField(String name, int number, String type) {
    return field(name, number, Type.TYPE_MESSAGE).setTypeName(".shop." + type);
  }

  /**
   * A flattened field of view {@code type}: {@code (recordbuf.flatten) = {}} when {@code required},
   * else {@code {nullable: true}}.
   */
  public static FieldDescriptorProto.Builder flat(
      String name, int number, String type, boolean required) {
    FieldOptions.Builder options =
        FieldOptions.newBuilder()
            .setExtension(
                RecordbufOptions.flatten,
                FlattenOptions.newBuilder().setNullable(!required).build());
    return messageField(name, number, type).setOptions(options);
  }

  /**
   * {@code file} with {@code [(recordbuf.field_java_annotation) = {type: <type>}]} for each of
   * {@code types}, in order, on the field {@code field} of its top-level message {@code message}.
   */
  public static FileDescriptorProto annotateField(
      FileDescriptorProto file, String message, String field, String... types) {
    FileDescriptorProto.Builder out = file.toBuilder();
    for (DescriptorProto.Builder m : out.getMessageTypeBuilderList()) {
      for (FieldDescriptorProto.Builder f : m.getFieldBuilderList()) {
        if (m.getName().equals(message) && f.getName().equals(field)) {
          FieldOptions.Builder options = FieldOptions.newBuilder(f.getOptions());
          for (String type : types) {
            options.addExtension(
                RecordbufOptions.fieldJavaAnnotation,
                JavaAnnotation.newBuilder().setType(type).build());
          }
          f.setOptions(options);
          return out.build();
        }
      }
    }
    throw new IllegalArgumentException("no field " + message + "." + field);
  }

  public static DescriptorProto.Builder message(
      String name, FieldDescriptorProto.Builder... fields) {
    DescriptorProto.Builder m = DescriptorProto.newBuilder().setName(name);
    for (FieldDescriptorProto.Builder f : fields) {
      m.addField(f);
    }
    return m;
  }

  /** A message declared a view with {@code option (recordbuf.view) = {}}. */
  public static DescriptorProto.Builder view(String name, FieldDescriptorProto.Builder... fields) {
    return message(name, fields)
        .setOptions(
            MessageOptions.newBuilder()
                .setExtension(RecordbufOptions.view, ViewOptions.getDefaultInstance()));
  }

  public static DescriptorProto.Builder withOneof(
      DescriptorProto.Builder m, String oneof, FieldDescriptorProto.Builder... members) {
    int index = m.getOneofDeclCount();
    m.addOneofDecl(OneofDescriptorProto.newBuilder().setName(oneof));
    for (FieldDescriptorProto.Builder member : members) {
      m.addField(member.setOneofIndex(index));
    }
    return m;
  }

  // --- the schemas ---

  public static DescriptorProto.Builder pet() {
    return message(
        "Pet",
        flat("pet_id", 1, "PetId", true),
        flat("data", 2, "PetData", true),
        flat("metadata", 3, "PetMetadata", false));
  }

  /** The whole shop file, with {@code pet} as its {@code Pet}. */
  public static FileDescriptorProto shop(DescriptorProto.Builder pet) {
    return FileDescriptorProto.newBuilder()
        .setName(SHOP)
        .setPackage("shop")
        .setSyntax("proto3")
        .addMessageType(view("PetId", field("id", 1, Type.TYPE_STRING)))
        .addMessageType(
            withOneof(
                view(
                    "PetData",
                    field("name", 1, Type.TYPE_STRING),
                    field("legs", 2, Type.TYPE_INT32)),
                "kind",
                field("sku", 3, Type.TYPE_STRING),
                field("tag_number", 4, Type.TYPE_INT32)))
        .addMessageType(
            view(
                "PetMetadata",
                field("added_at", 1, Type.TYPE_INT64),
                field("version", 2, Type.TYPE_INT64)))
        .addMessageType(pet)
        .addMessageType(
            view(
                "PetSummary",
                flat("metadata", 1, "PetMetadata", false),
                field("title", 2, Type.TYPE_STRING)))
        .addMessageType(message("Listing", flat("summary", 1, "PetSummary", true)))
        .addMessageType(view("OrderId", field("order", 1, Type.TYPE_STRING)))
        .addMessageType(
            view(
                "OrderLineId",
                flat("order_id", 1, "OrderId", true),
                field("line", 2, Type.TYPE_INT32)))
        .addMessageType(
            message(
                "OrderLine",
                flat("order_line_id", 1, "OrderLineId", true),
                field("quantity", 2, Type.TYPE_INT32)))
        .addMessageType(
            message("Outer", flat("inner", 1, "Outer.Inner", false))
                .addNestedType(view("Inner", field("label", 1, Type.TYPE_STRING)))
                .addNestedType(
                    message(
                        "Sibling",
                        flat("inner", 1, "Outer.Inner", true),
                        field("other", 2, Type.TYPE_STRING))))
        .addMessageType(message("Holder", flat("badge", 1, "Outer.Inner", false)))
        .build();
  }

  public static FileDescriptorProto shop() {
    return shop(pet());
  }

  /** A message with {@code option (recordbuf.entity) = {key: <key>, resolvable: <resolvable>}}. */
  public static DescriptorProto.Builder entity(
      DescriptorProto.Builder m, String key, boolean resolvable) {
    return m.setOptions(
        MessageOptions.newBuilder(m.getOptions())
            .setExtension(
                RecordbufOptions.entity,
                EntityKey.newBuilder().setKey(key).setResolvable(resolvable).build()));
  }

  /** {@code f} with {@code [(recordbuf.ref) = {type: <type>, edge: <edge>}]}. */
  public static FieldDescriptorProto.Builder ref(
      FieldDescriptorProto.Builder f, String type, String edge) {
    return f.setOptions(
        FieldOptions.newBuilder(f.getOptions())
            .setExtension(
                RecordbufOptions.ref, Ref.newBuilder().setType(type).setEdge(edge).build()));
  }

  /**
   * The id view file, package {@code shop}: entities keyed by id views and refs that hold them.
   *
   * <ul>
   *   <li>{@code PetId} (one leaf) keys the entity {@code Pet}, which also flattens the plain view
   *       {@code PetData};
   *   <li>{@code AnimalId} (two leaves, {@code tenant_id} and {@code id}) keys {@code Animal}
   *       (AE6);
   *   <li>{@code OrderLineId} flattens a nullable {@code OrderId} and adds {@code line}, and keys
   *       {@code OrderLine};
   *   <li>{@code KeeperId} keys the non-resolvable stub {@code Keeper};
   *   <li>{@code Visit} refs them: a repeated {@code AnimalId}, a singular one, a {@code KeeperId},
   *       a {@code PetId} and a scalar {@code legacy_id}.
   * </ul>
   */
  public static FileDescriptorProto ids() {
    return FileDescriptorProto.newBuilder()
        .setName(IDS)
        .setPackage("shop")
        .setSyntax("proto3")
        .addMessageType(view("PetId", field("id", 1, Type.TYPE_STRING)))
        .addMessageType(view("PetData", field("name", 1, Type.TYPE_STRING)))
        .addMessageType(
            entity(
                message("Pet", flat("pet_id", 1, "PetId", true), flat("data", 2, "PetData", true)),
                "pet_id",
                true))
        .addMessageType(
            view(
                "AnimalId",
                field("tenant_id", 1, Type.TYPE_STRING),
                field("id", 2, Type.TYPE_STRING)))
        .addMessageType(
            entity(
                message(
                    "Animal",
                    flat("animal_id", 1, "AnimalId", true),
                    field("name", 2, Type.TYPE_STRING)),
                "animal_id",
                true))
        .addMessageType(view("OrderId", field("order", 1, Type.TYPE_STRING)))
        .addMessageType(
            view(
                "OrderLineId",
                flat("order_id", 1, "OrderId", false),
                field("line", 2, Type.TYPE_INT32)))
        .addMessageType(
            entity(
                message(
                    "OrderLine",
                    flat("order_line_id", 1, "OrderLineId", true),
                    field("quantity", 2, Type.TYPE_INT32)),
                "order_line_id",
                true))
        .addMessageType(view("KeeperId", field("id", 1, Type.TYPE_STRING)))
        .addMessageType(
            entity(message("Keeper", flat("keeper_id", 1, "KeeperId", true)), "keeper_id", false))
        .addMessageType(entity(message("Legacy", field("id", 1, Type.TYPE_STRING)), "id", true))
        .addMessageType(
            message(
                "Visit",
                ref(
                    messageField("animal_ids", 1, "AnimalId").setLabel(Label.LABEL_REPEATED),
                    "Animal",
                    "animals"),
                ref(messageField("star_id", 2, "AnimalId"), "Animal", "star"),
                ref(messageField("keeper_id", 3, "KeeperId"), "Keeper", "keeper"),
                ref(messageField("pet_id", 4, "PetId"), "Pet", "pet"),
                ref(field("legacy_id", 5, Type.TYPE_STRING), "Legacy", "legacy"),
                ref(
                    messageField("keeper_ids", 6, "KeeperId").setLabel(Label.LABEL_REPEATED),
                    "Keeper",
                    "keepers")))
        .build();
  }

  /** A file with no view and no flattened field. */
  public static FileDescriptorProto plain() {
    return FileDescriptorProto.newBuilder()
        .setName(PLAIN)
        .setPackage("plain")
        .setSyntax("proto3")
        .addMessageType(
            withOneof(
                message(
                    "Thing",
                    field("name", 1, Type.TYPE_STRING),
                    field("count", 2, Type.TYPE_INT32),
                    field("child", 3, Type.TYPE_MESSAGE).setTypeName(".plain.Child")),
                "pick",
                field("a", 4, Type.TYPE_STRING)))
        .addMessageType(message("Child", field("label", 1, Type.TYPE_STRING)))
        .build();
  }

  // --- generating ---

  /**
   * Generates {@code generating} of {@code files} with {@code parameter}: output path -> source.
   */
  public static Map<String, String> generate(
      String parameter, List<FileDescriptorProto> files, String... generating) {
    CodeGeneratorRequest.Builder request = CodeGeneratorRequest.newBuilder();
    if (!parameter.isEmpty()) {
      request.setParameter(parameter);
    }
    files.forEach(request::addProtoFile);
    for (String name : generating) {
      request.addFileToGenerate(name);
    }
    CodeGeneratorResponse response = new CodeGenerator().generate(request.build());
    assertFalse(response.hasError(), response.getError());
    Map<String, String> out = new LinkedHashMap<>();
    for (CodeGeneratorResponse.File f : response.getFileList()) {
      out.put(f.getName(), f.getContent());
    }
    return out;
  }

  /** The Java sources generated from the shop file, with the Avro bridge off. */
  public static Map<String, String> generateShop(FileDescriptorProto shop) {
    return generate("avro=off", List.of(shop), SHOP);
  }

  /** {@code source} with each whitespace run as one space. */
  public static String oneLine(String source) {
    return source.replaceAll("\\s+", " ");
  }

  // --- compiling and running ---

  /**
   * Compiles the Java {@code sources} with {@code driver} (class {@code e2e.Driver}), asserts they
   * compile without warnings, and returns what the driver's static {@code run()} returns.
   */
  public static Map<?, ?> compileAndRun(Map<String, String> sources, String driver)
      throws Exception {
    List<JavaFileObject> units = new ArrayList<>();
    sources.forEach((path, content) -> {
      if (path.endsWith(".java")) {
        units.add(compilationUnit(path, content));
      }
    });
    units.add(compilationUnit("e2e/Driver.java", driver));

    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    assertNotNull(compiler, "a JDK (not a JRE) is required for this test");
    var diagnostics = new DiagnosticCollector<JavaFileObject>();
    var fileManager = compiler.getStandardFileManager(diagnostics, null, null);
    fileManager.setLocation(
        StandardLocation.CLASS_PATH,
        Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator))
            .map(File::new)
            .toList());
    Path classes = Files.createTempDirectory("recordbuf-views");
    boolean ok =
        compiler
            .getTask(
                null,
                fileManager,
                diagnostics,
                List.of("-d", classes.toString(), "-proc:none", "-Xlint:all", "-Xlint:-processing"),
                null,
                units)
            .call();
    assertTrue(ok, "the generated sources must compile:\n" + diagnostics.getDiagnostics());
    assertTrue(
        diagnostics.getDiagnostics().stream()
            .noneMatch(d -> d.getKind() == Diagnostic.Kind.WARNING),
        "the generated sources must compile without warnings:\n" + diagnostics.getDiagnostics());

    try (URLClassLoader loader =
        new URLClassLoader(
            new URL[] {classes.toUri().toURL()}, ViewSchemas.class.getClassLoader())) {
      return (Map<?, ?>) loader.loadClass("e2e.Driver").getMethod("run").invoke(null);
    }
  }

  private static JavaFileObject compilationUnit(String path, String content) {
    return new SimpleJavaFileObject(URI.create("string:///" + path), JavaFileObject.Kind.SOURCE) {
      @Override
      public CharSequence getCharContent(boolean ignoreEncodingErrors) {
        return content;
      }
    };
  }
}
