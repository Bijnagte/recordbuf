package bijnagte.recordbuf.plugin.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import bijnagte.recordbuf.codegen.ResolutionContext;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.Javadoc;
import bijnagte.recordbuf.codegen.source.TypeRef;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The Javadoc of a type that comes from the proto. */
final class GeneratedDocsTest {

  private static final ResolutionContext CTX = new ResolutionContext("a.b", Set.of());

  @Test
  void type_withoutAProtoComment_takesTheFallbackDoc() {
    Javadoc doc = GeneratedDocs.type(null, J.doc("Builder of @T0.", TypeRef.named("c.d", "Pet")));

    assertEquals("Builder of {@link Pet}.", doc.body(CTX));
  }

  @Test
  void type_withABlankProtoComment_takesTheFallback() {
    Javadoc doc = GeneratedDocs.type("  ", J.doc("Fallback."));

    assertEquals("Fallback.", doc.body(CTX));
  }

  @Test
  void type_withAProtoComment_embedsItEscaped() {
    Javadoc doc = GeneratedDocs.type("A <b> pet.", J.doc("Fallback."));

    assertEquals("A &lt;b&gt; pet.", doc.body(CTX));
  }
}
