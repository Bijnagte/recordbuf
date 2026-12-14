package bijnagte.recordbuf.plugin.avro;

import bijnagte.recordbuf.plugin.core.GeneratedFiles;

/** The file comment of a generated Avro class. */
final class AvroSources {

  private AvroSources() {}

  /** {@code rendered} with the generated-code comment that names the proto file. */
  static String withHeader(String protoFile, String rendered) {
    String comment =
        """
        /*
         * %s
         * Avro class generated for %s.
         */
        """
            .formatted(GeneratedFiles.MARKER, protoFile);
    return comment + rendered;
  }
}
