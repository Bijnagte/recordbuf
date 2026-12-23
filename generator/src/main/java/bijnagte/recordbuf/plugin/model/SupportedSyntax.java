package bijnagte.recordbuf.plugin.model;

import com.google.protobuf.DescriptorProtos.Edition;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.UnknownFieldSet;
import java.util.List;
import java.util.Set;

/**
 * The syntaxes and editions recordbuf generates code for. protoc checks the edition itself when it
 * runs the plugin, but not when the CLI and the build plugins ask it for descriptors.
 */
public final class SupportedSyntax {

  /** What protoc is told; it runs the plugin on proto2 files whatever this says. */
  public static final Edition MINIMUM = Edition.EDITION_PROTO2;

  /**
   * Raised by hand after testing an edition, so that a protobuf-java that knows a newer one does
   * not turn it on.
   */
  public static final Edition MAXIMUM = Edition.EDITION_2026;

  private static final Set<Edition> EDITIONS =
      Set.of(Edition.EDITION_2023, Edition.EDITION_2024, Edition.EDITION_2026);

  private SupportedSyntax() {}

  /**
   * Fails for a file to generate that has another syntax. A file that is only imported does not
   * matter.
   */
  public static void require(FileDescriptorProto file) {
    if (file.getSyntax().equals("proto3")
        || (file.getSyntax().equals("editions") && EDITIONS.contains(file.getEdition()))) {
      return;
    }
    throw new IllegalArgumentException(
        file.getName()
            + ": recordbuf supports proto3 and editions 2023, 2024 and 2026, and this file uses "
            // protoc leaves the syntax of a proto2 file empty.
            + (file.getSyntax().equals("editions") ? "edition " + edition(file) : "proto2"));
  }

  /** The edition as the file has it, also when protobuf-java has no constant for its number. */
  private static String edition(FileDescriptorProto file) {
    if (file.hasEdition()) {
      return file.getEdition().name().replace("EDITION_", "");
    }
    UnknownFieldSet.Field number =
        file.getUnknownFields().getField(FileDescriptorProto.EDITION_FIELD_NUMBER);
    List<Long> values = number.getVarintList();
    return values.isEmpty() ? "unknown" : "number " + values.getLast();
  }
}
