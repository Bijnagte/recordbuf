package bijnagte.recordbuf.codegen.source;

import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.SourceRenderer;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * {@link Break} renders {@code break;} and {@link BlankLine} renders an empty line, each inside a
 * control-flow body.
 */
class BreakBlankLineRenderTest {

  private static final String PKG = "bijnagte.recordbuf.codegen.source";

  private static String renderWhileBody(Element body) {
    RecordSpec r =
        J.record(TypeRef.named("", "WhileBody"))
            .public_()
            .component(J.component(TypeRef.of("int"), "value").build())
            .method(
                J.method("demo")
                    .public_()
                    .body(J.whileLoop("value > 0").body(body).build())
                    .build())
            .build();
    return SourceRenderer.render(J.javaFile(PKG, r, Set.of()));
  }

  @Test
  void break_in_while_body_renders_break_statement() {
    String src = renderWhileBody(J.breakLoop());

    assertTrue(src.contains("while (value > 0) {\nbreak;\n}"), src);
  }

  @Test
  void blank_line_in_while_body_renders_an_empty_line() {
    String src = renderWhileBody(J.blank());

    assertTrue(src.contains("while (value > 0) {\n\n}"), src);
  }
}
