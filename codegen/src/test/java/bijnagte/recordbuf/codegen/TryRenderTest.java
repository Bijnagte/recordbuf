package bijnagte.recordbuf.codegen;

import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.source.Case;
import bijnagte.recordbuf.codegen.source.Component;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.If;
import bijnagte.recordbuf.codegen.source.JavaFile;
import bijnagte.recordbuf.codegen.source.Javadoc;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.RecordSpec;
import bijnagte.recordbuf.codegen.source.Switch;
import bijnagte.recordbuf.codegen.source.Try;
import bijnagte.recordbuf.codegen.source.TypeRef;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The {@link Try} statement renders {@code try { body } catch (Type name) { handler }} and imports
 * its catch type; a switch arm whose single element is control flow ({@code if}, {@code try})
 * renders as a braced block, while a single expression arm stays inline.
 */
class TryRenderTest {

  private static final String PKG = "bijnagte.recordbuf.codegen";

  private static String render(Element... body) {
    RecordSpec spec =
        RecordSpec.named("TryDemo")
            .public_()
            .component(Component.named("int", "x").build())
            .method(Method.named("demo").public_().body(body).build())
            .build();
    return SourceRenderer.render(new JavaFile(PKG, new Javadoc(""), spec, new TypeCollector(PKG)));
  }

  @Test
  void try_rendersBodyAndCatchHandlerAndImportsTheCatchType() {
    String src =
        render(
            Try.of(
                List.of(Element.of("risky();")),
                TypeRef.of("java.io.IOException"),
                "e",
                List.of(Element.of("recover(e);"))));

    assertTrue(src.contains("import java.io.IOException;"), "the catch type is imported: " + src);
    int tryAt = src.indexOf("try {");
    int bodyAt = src.indexOf("risky();");
    int catchAt = src.indexOf("} catch (IOException e) {");
    int handlerAt = src.indexOf("recover(e);");
    assertTrue(tryAt >= 0, "renders the try opening: " + src);
    assertTrue(
        tryAt < bodyAt && bodyAt < catchAt && catchAt < handlerAt,
        "body sits between try and catch, handler after the catch: " + src);
    assertTrue(
        src.indexOf('}', handlerAt) > handlerAt, "the catch clause closes with its brace: " + src);
  }

  @Test
  void try_withEmptyBodyAndHandlerStillRendersBothBlocks() {
    String src =
        render(Try.of(List.of(), TypeRef.of("java.lang.RuntimeException"), "ignored", List.of()));

    assertTrue(src.contains("try {"), src);
    assertTrue(src.contains("} catch (RuntimeException ignored) {"), src);
  }

  @Test
  void switchArm_withASingleIfRendersAsABracedBlock() {
    String src =
        render(
            Switch.on("x")
                .caseArm("1", If.condition("x > 0").body(Element.of("x = 2;")).build())
                .build());

    assertTrue(src.contains("case 1 -> {"), "a single control-flow arm braces: " + src);
    assertTrue(src.contains("if (x > 0) {"), "the if renders inside the block: " + src);
  }

  @Test
  void switchArm_withASingleTryRendersAsABracedBlock() {
    String src =
        render(
            Switch.on("x")
                .caseArm(
                    Case.of(
                        "1",
                        Try.of(
                            List.of(Element.of("risky();")),
                            TypeRef.of("java.io.IOException"),
                            "e",
                            List.of(Element.of("recover(e);")))))
                .build());

    assertTrue(src.contains("case 1 -> {"), "a single try arm braces: " + src);
    assertTrue(src.contains("} catch (IOException e) {"), "the try renders inside: " + src);
  }

  @Test
  void switchArm_withASingleExpressionStaysInline() {
    String src = render(Switch.on("x").caseArm("1", Element.of("x = 1;")).build());

    assertTrue(src.contains("case 1 -> x = 1;"), "a single expression arm is inline: " + src);
    assertTrue(!src.contains("case 1 -> {"), "and is not braced: " + src);
  }
}
