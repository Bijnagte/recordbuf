package bijnagte.recordbuf.codegen.source;

import bijnagte.recordbuf.codegen.ResolutionContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * A string constant holding binary data, one ISO-8859-1 character per byte, built with {@code
 * J.binaryLiteral(latin1)}. It renders as short quoted pieces joined with {@code +}, so the
 * formatter can wrap it; printable ASCII is kept and every other character is an octal escape, as
 * protobuf-java writes its own embedded descriptors. The pieces fold into one compile-time
 * constant, so a caller keeps {@code latin1} under the class-file limit of 65535 bytes per string
 * constant (a character above {@code 0x7f} or a {@code NUL} takes two bytes there).
 *
 * @param latin1 the data, one character per byte (every character at most {@code 0xff})
 */
public record BinaryLiteral(String latin1) implements Formattable {

  /** Characters per quoted piece. */
  private static final int PIECE = 40;

  /** Rejects a character that is not a byte. */
  public BinaryLiteral {
    for (int i = 0; i < latin1.length(); i++) {
      if (latin1.charAt(i) > 0xff) {
        throw new IllegalArgumentException("not an ISO-8859-1 byte at index " + i);
      }
    }
  }

  /** A binary literal references no types. */
  @Override
  public Set<TypeRef> referencedTypes() {
    return Set.of();
  }

  /** The quoted, escaped pieces joined with {@code +}; {@code ""} for no data. */
  @Override
  public String render(ResolutionContext ctx) {
    if (latin1.isEmpty()) {
      return "\"\"";
    }
    List<String> pieces = new ArrayList<>();
    for (int i = 0; i < latin1.length(); i += PIECE) {
      pieces.add(quote(latin1.substring(i, Math.min(latin1.length(), i + PIECE))));
    }
    return String.join(" + ", pieces);
  }

  private static String quote(String text) {
    StringBuilder out = new StringBuilder(text.length() + 2).append('"');
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c == '"' || c == '\\') {
        out.append('\\').append(c);
      } else if (c >= 0x20 && c < 0x7f) {
        out.append(c);
      } else {
        out.append('\\')
            .append((char) ('0' + ((c >> 6) & 7)))
            .append((char) ('0' + ((c >> 3) & 7)))
            .append((char) ('0' + (c & 7)));
      }
    }
    return out.append('"').toString();
  }
}
