package bijnagte.recordbuf.plugin.core;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.SourceRenderer;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.JavaFile;
import bijnagte.recordbuf.codegen.source.RecordSpec;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.GoogleJavaFormatter;
import bijnagte.recordbuf.plugin.model.Constraints;
import bijnagte.recordbuf.plugin.model.Constraints.PatternFlag;
import bijnagte.recordbuf.plugin.model.ConstraintsBuilder;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldFacts;
import bijnagte.recordbuf.plugin.model.FieldLabel;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.FieldTestShapes;
import bijnagte.recordbuf.plugin.model.Message;
import java.io.File;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The Jakarta Bean Validation output of {@link RecordSourceMapping}: each {@code
 * (recordbuf.constraints)} member becomes the matching {@code jakarta.validation} annotation on the
 * record component, in a fixed order and before {@code @Nullable}; a field without constraints gets
 * none. Asserts on the rendered source, and that it compiles.
 */
final class ConstraintAnnotationEmissionTest {

  private static final String PKG = "bijnagte.recordbuf.plugin.writer.constraints";

  @Test
  void sizeEmitsOnlyTheBoundsThatAreSet() throws Exception {
    String both = render(stringField("a", Constraints.builder().sizeMin(1).sizeMax(32)));
    String minOnly = render(stringField("a", Constraints.builder().sizeMin(2)));
    String maxOnly = render(stringField("a", Constraints.builder().sizeMax(5)));

    assertTrue(both.contains("@Size(min = 1, max = 32)"), both);
    assertTrue(minOnly.contains("@Size(min = 2)"), minOnly);
    assertTrue(maxOnly.contains("@Size(max = 5)"), maxOnly);
    assertCompiles("Holder", both);
  }

  @Test
  void patternRegexpIsEscapedAsAJavaStringLiteral() throws Exception {
    String src = render(stringField("a", Constraints.builder().pattern("^\\d+\"x\"$")));

    assertTrue(src.contains("@Pattern(regexp = \"^\\\\d+\\\"x\\\"$\")"), src);
    assertCompiles("Holder", src);
  }

  @Test
  void patternFlagsRenderAsOneConstantOrAnArray() throws Exception {
    String one =
        render(
            stringField(
                "a",
                Constraints.builder()
                    .pattern("x")
                    .patternFlags(List.of(PatternFlag.CASE_INSENSITIVE))));
    String two =
        render(
            stringField(
                "a",
                Constraints.builder()
                    .pattern("x")
                    .patternFlags(List.of(PatternFlag.MULTILINE, PatternFlag.DOTALL))));
    String none = render(stringField("a", Constraints.builder().pattern("x")));

    assertTrue(one.contains("flags = Pattern.Flag.CASE_INSENSITIVE"), one);
    assertTrue(two.contains("flags = {Pattern.Flag.MULTILINE, Pattern.Flag.DOTALL}"), two);
    assertFalse(none.contains("flags"), none);
    assertCompiles("Holder", one);
    assertCompiles("Holder", two);
  }

  @Test
  void minAndMaxRenderAsLongLiterals() throws Exception {
    String src =
        render(
            field(
                "n",
                FieldTestShapes.scalar("int64"),
                TypeRef.Primitive.LONG,
                Constraints.builder().min(-5L).max(10_000_000_000L).positive(true)));

    assertTrue(src.contains("@Min(-5L)"), src);
    assertTrue(src.contains("@Max(10000000000L)"), src);
    assertTrue(src.contains("@Positive"), src);
    assertCompiles("Holder", src);
  }

  @Test
  void everyConstraintEmitsInTheFixedOrderBeforeNullable() throws Exception {
    Constraints all =
        Constraints.builder()
            .notNull(true)
            .notBlank(true)
            .notEmpty(true)
            .sizeMin(1)
            .sizeMax(2)
            .uniqueItems(true)
            .min(3L)
            .max(4L)
            .pattern("x")
            .patternFlags(List.of(PatternFlag.COMMENTS))
            .email(true)
            .positive(true)
            .past(true)
            .future(true)
            .valid(true)
            .build();

    String src = render(stringField("a", all));

    List<String> order =
        List.of(
            "@NotNull",
            "@NotBlank",
            "@NotEmpty",
            "@Size(",
            "@UniqueItems",
            "@Min(",
            "@Max(",
            "@Pattern(",
            "@Email",
            "@Positive",
            "@Past",
            "@Future",
            "@Valid");
    int at = src.indexOf("record Holder(");
    for (String annotation : order) {
      int next = src.indexOf(annotation, at);
      assertTrue(next > at, annotation + " out of order or missing: " + src);
      at = next;
    }
  }

  @Test
  void fieldWithoutConstraintsEmitsNoJakartaAnnotation() throws Exception {
    String none = render(stringField("a", (Constraints) null));
    String empty = render(stringField("a", Constraints.builder()));

    // The constructor's Javadoc names jakarta.validation.ConstraintViolationException, so assert on
    // the annotation imports rather than the package name.
    assertFalse(none.contains("import jakarta.validation"), none);
    assertFalse(empty.contains("import jakarta.validation"), empty);
  }

  @Test
  void constraintsSitBeforeNullableOnAMessageField() throws Exception {
    Field child =
        field(
            "child",
            FieldTestShapes.message(PKG + ".Child"),
            TypeRef.named(PKG, "Child"),
            Constraints.builder().valid(true));

    String src = render(child);

    assertTrue(src.contains("@Valid @Nullable Child child"), src);
  }

  private static Field stringField(String name, @Nullable Constraints constraints) {
    return field(name, FieldTestShapes.scalar("string"), TypeRef.STRING, constraints);
  }

  private static Field stringField(String name, ConstraintsBuilder constraints) {
    return stringField(name, constraints.build());
  }

  private static Field field(
      String name, FieldShape.ElementShape shape, TypeRef type, ConstraintsBuilder constraints) {
    return field(name, shape, type, constraints.build());
  }

  private static String render(Field f) {
    return render(message("Holder", f), false);
  }

  private static Field field(
      String name, FieldShape.ElementShape shape, TypeRef type, @Nullable Constraints constraints) {
    return Field.builder()
        .name(name)
        .javaName(name)
        .number(1)
        .label(FieldLabel.OPTIONAL)
        .shape(shape)
        .type(type)
        .facts(new FieldFacts(shape instanceof FieldShape.Message, false))
        .jsonName(name)
        .constraints(constraints)
        .build();
  }

  private static Message message(String name, Field... fields) {
    return Message.builder()
        .name(name)
        .type(TypeRef.named(PKG, name))
        .fields(List.of(fields))
        .build();
  }

  private static String render(Message m, boolean jackson) {
    RecordSpec spec = RecordSourceMapping.toSourceWithCodec(m, "test.proto", jackson);
    JavaFile file = J.javaFile(PKG, spec, Set.of());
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
    Path out = Files.createTempDirectory("recordbuf-constraints-javac");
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
