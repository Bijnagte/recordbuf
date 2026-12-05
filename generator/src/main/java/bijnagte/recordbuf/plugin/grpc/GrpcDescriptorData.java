package bijnagte.recordbuf.plugin.grpc;

import bijnagte.recordbuf.plugin.model.FileTable;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorSet;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The descriptor data a generated gRPC service embeds for server reflection: a serialized {@code
 * FileDescriptorSet} of the service's {@code .proto} file and every file it imports, transitively,
 * dependencies first. The {@code google/protobuf/*.proto} files are left out, because the runtime
 * takes them from protobuf-java. Source code info is stripped, as protobuf-java strips it from its
 * own embedded descriptors.
 *
 * <p>The bytes become ISO-8859-1 characters, one per byte, split into chunks that each stay well
 * under the class-file limit of 65535 bytes per string constant (a character above {@code 0x7f} or
 * a {@code NUL} takes two bytes there).
 */
public final class GrpcDescriptorData {

  /** Characters per chunk: at most two class-file bytes each, so under the 65535-byte limit. */
  static final int CHUNK = 16_000;

  private static final String WELL_KNOWN_PREFIX = "google/protobuf/";

  private GrpcDescriptorData() {}

  /**
   * The embedded descriptor chunks for {@code fileName}.
   *
   * @param table the request's file table, which holds every transitive import
   * @param fileName the {@code .proto} file declaring the service
   * @return the ISO-8859-1 chunks of the serialized descriptor set
   * @throws IllegalStateException when an import is missing from the request
   */
  public static List<String> chunks(FileTable table, String fileName) {
    Set<String> ordered = new LinkedHashSet<>();
    visit(table, fileName, ordered, new LinkedHashSet<>());
    FileDescriptorSet.Builder set = FileDescriptorSet.newBuilder();
    for (String name : ordered) {
      set.addFile(lookup(table, name).toBuilder().clearSourceCodeInfo());
    }
    String data = new String(set.build().toByteArray(), StandardCharsets.ISO_8859_1);
    List<String> chunks = new ArrayList<>();
    for (int i = 0; i < data.length(); i += CHUNK) {
      chunks.add(data.substring(i, Math.min(data.length(), i + CHUNK)));
    }
    return chunks;
  }

  /** Post-order walk: a file is added after all of its imports. */
  private static void visit(
      FileTable table, String name, Set<String> ordered, Set<String> visiting) {
    if (ordered.contains(name) || name.startsWith(WELL_KNOWN_PREFIX)) {
      return;
    }
    if (!visiting.add(name)) {
      throw new IllegalStateException("gRPC: import cycle through " + name);
    }
    for (String dependency : lookup(table, name).getDependencyList()) {
      visit(table, dependency, ordered, visiting);
    }
    ordered.add(name);
  }

  private static FileDescriptorProto lookup(FileTable table, String name) {
    FileDescriptorProto file = table.byName(name);
    if (file == null) {
      throw new IllegalStateException(
          "gRPC: " + name + " is imported but not part of the request, so it cannot be embedded");
    }
    return file;
  }
}
