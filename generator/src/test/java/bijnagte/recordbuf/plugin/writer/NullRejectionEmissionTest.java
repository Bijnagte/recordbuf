package bijnagte.recordbuf.plugin.writer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.SourceRenderer;
import bijnagte.recordbuf.codegen.TypeCollector;
import bijnagte.recordbuf.codegen.source.JavaFile;
import bijnagte.recordbuf.codegen.source.RecordSpec;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.GoogleJavaFormatter;
import bijnagte.recordbuf.plugin.model.Constraints;
import bijnagte.recordbuf.plugin.model.ConstraintsBuilder;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldBuilder;
import bijnagte.recordbuf.plugin.model.FieldKind;
import bijnagte.recordbuf.plugin.model.FieldLabel;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.MessageBuilder;
import java.io.File;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The null-rejection surface of {@link RecordSourceMapping}: a record's compact constructor
 * collects a null plain {@code string}/{@code bytes} component into a {@code ViolationCollector},
 * and the {@code @JsonCreator} factory turns a JSON null into the proto3 default, or reports it
 * when the field carries {@code not_null}. Asserts on the rendered source, and that it compiles.
 */
final class NullRejectionEmissionTest {

  private static final String PKG = "bijnagte.recordbuf.plugin.writer.nullrejection";

  private static final Constraints NOT_NULL =
      ConstraintsBuilder.builder().notNull(true).patternFlags(List.of()).build();

  @Test
  void plainStringField_emitsAViolationCollectorNotNullCheckAndThrowIfAny() throws Exception {
    String src = render(message("Greeting", plainString("label", null)), false);

    assertTrue(src.contains("ViolationCollector.checkNotNull("), "the null check: " + src);
    assertTrue(src.contains("Greeting.class, \"label\""), "names the record and component: " + src);
    assertTrue(src.contains("ViolationCollector.throwIfAny("), "the throw: " + src);
    assertCompiles("Greeting", src);
  }

  @Test
  void onlyPrimitivesAndAMessageField_rejectNothingInTheConstructor() throws Exception {
    Field count = field("count", FieldKind.SCALAR, "int32", TypeRef.Primitive.INT, false, null);
    Field child =
        field("child", FieldKind.MESSAGE, PKG + ".Child", TypeRef.named(PKG, "Child"), true, null);

    String src = render(message("Holder", count, child), false);

    String ctor =
        src.substring(src.indexOf("public Holder {"), src.indexOf("public static Builder"));
    assertFalse(ctor.contains("ViolationCollector"), "nothing to reject: " + ctor);
  }

  @Test
  void jacksonRecord_emitsAJsonCreatorThatNormalizesANullStringToItsDefault() throws Exception {
    String src = render(message("Greeting", plainString("label", null)), true);

    assertTrue(src.contains("@JsonCreator"), "the JSON creator annotation: " + src);
    assertTrue(src.contains("fromJson("), "the JSON creator factory: " + src);
    assertTrue(
        src.contains("label = label == null ? \"\" : label;"),
        "a JSON null becomes the proto3 default: " + src);
    assertCompiles("Greeting", src);
  }

  @Test
  void jacksonOffRecord_emitsNoJsonCreator() throws Exception {
    String src = render(message("Greeting", plainString("label", null)), false);

    assertFalse(src.contains("@JsonCreator"), src);
    assertFalse(src.contains("fromJson"), src);
  }

  @Test
  void notNullConstraint_makesTheJsonCreatorReportInsteadOfNormalizing() throws Exception {
    String src = render(message("Greeting", plainString("label", NOT_NULL)), true);

    String creator = src.substring(src.indexOf("static Greeting fromJson("));
    creator = creator.substring(0, creator.indexOf("return new Greeting("));
    assertTrue(
        creator.contains("ViolationCollector.checkNotNull("),
        "the creator reports the null: " + creator);
    assertTrue(creator.contains("ViolationCollector.throwIfAny("), "and throws: " + creator);
    assertFalse(
        creator.contains("label == null ? \"\" : label"), "and does not normalize it: " + creator);
    assertCompiles("Greeting", src);
  }

  private static Field plainString(String name, @Nullable Constraints constraints) {
    return field(name, FieldKind.SCALAR, "string", TypeRef.STRING, false, constraints);
  }

  private static Field field(
      String name,
      FieldKind kind,
      String typeUrl,
      TypeRef type,
      boolean proto3Optional,
      @Nullable Constraints constraints) {
    return FieldBuilder.builder()
        .name(name)
        .javaName(name)
        .number(1)
        .label(FieldLabel.OPTIONAL)
        .kind(kind)
        .typeUrl(typeUrl)
        .type(type)
        .proto3Optional(proto3Optional)
        .jsonName(name)
        .constraints(constraints)
        .build();
  }

  private static Message message(String name, Field... fields) {
    return MessageBuilder.builder()
        .name(name)
        .type(TypeRef.named(PKG, name))
        .fields(List.of(fields))
        .nestedMessages(List.of())
        .nestedEnums(List.of())
        .oneofs(List.of())
        .interfaces(List.of())
        .build();
  }

  private static String render(Message m, boolean jackson) {
    RecordSpec spec = RecordSourceMapping.toSourceWithCodec(m, jackson);
    JavaFile file = new JavaFile(PKG, null, spec, new TypeCollector(PKG));
    return SourceRenderer.render(file, GoogleJavaFormatter.getInstance());
  }

  private static void assertCompiles(String className, String source) throws Exception {
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    assertNotNull(compiler, "a JDK (not JRE) is required to run this test");
    var diags = new DiagnosticCollector<JavaFileObject>();
    var fm = compiler.getStandardFileManager(diags, null, null);
    List<File> cp =
        Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator))
            .map(File::new)
            .toList();
    fm.setLocation(StandardLocation.CLASS_PATH, cp);
    JavaFileObject unit =
        new SimpleJavaFileObject(
            URI.create("string:///b/" + PKG.replace('.', '/') + "/" + className + ".java"),
            JavaFileObject.Kind.SOURCE) {
          @Override
          public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return source;
          }
        };
    Path out = Files.createTempDirectory("recordbuf-null-rejection-javac");
    boolean ok =
        compiler
            .getTask(null, fm, diags, List.of("-d", out.toString()), null, List.of(unit))
            .call();
    assertTrue(
        ok,
        "the rendered record must compile:\n"
            + source
            + "\n-- diagnostics --\n"
            + diags.getDiagnostics());
  }
}
