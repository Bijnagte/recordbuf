package bijnagte.recordbuf.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.SourceRenderer;
import bijnagte.recordbuf.codegen.TypeCollector;
import org.junit.jupiter.api.Test;

/**
 * {@link Break} and {@link BlankLine} are named forms of the {@link Fragment} lines they replace:
 * each must render byte-identically to the fragment it stands for, inside a control-flow body.
 */
class BreakBlankLineRenderTest {

  private static final String PKG = "bijnagte.recordbuf.codegen.source";

  private static String renderWhileBody(Element body) {
    RecordSpec r =
        RecordSpec.named("WhileBody")
            .public_()
            .component(Component.named("int", "value").build())
            .method(
                Method.named("demo")
                    .public_()
                    .body(While.condition("value > 0").body(body).build())
                    .build())
            .build();
    return SourceRenderer.render(new JavaFile(PKG, new Javadoc(""), r, new TypeCollector(PKG)));
  }

  @Test
  void break_in_while_body_renders_like_break_fragment() {
    String viaBreak = renderWhileBody(new Break());
    String viaFragment = renderWhileBody(new Fragment("break;"));

    assertEquals(viaFragment, viaBreak);
    assertTrue(viaBreak.contains("while (value > 0) {"), viaBreak);
    assertTrue(viaBreak.contains("break;"), viaBreak);
  }

  @Test
  void blank_line_in_while_body_renders_like_empty_fragment() {
    String viaBlankLine = renderWhileBody(new BlankLine());
    String viaFragment = renderWhileBody(new Fragment(""));

    assertEquals(viaFragment, viaBlankLine);
    assertTrue(viaBlankLine.contains("while (value > 0) {"), viaBlankLine);
  }
}
