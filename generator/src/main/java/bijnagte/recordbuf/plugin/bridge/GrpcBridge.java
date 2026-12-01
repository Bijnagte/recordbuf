package bijnagte.recordbuf.plugin.bridge;

import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.plugin.model.Feature;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.JavaNames;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import bijnagte.recordbuf.plugin.model.Service;
import bijnagte.recordbuf.plugin.writer.GrpcDescriptorData;
import bijnagte.recordbuf.plugin.writer.GrpcServiceSourceMapping;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The gRPC bridge: for every {@code service} of an enabled file it emits a {@code <Service>Grpc}
 * class in the file's Java package, holding the method descriptors, the server base class and the
 * async and blocking client stubs, with the file's descriptor embedded for server reflection. The
 * records stay the messages; the class only adds the gRPC plumbing around them.
 *
 * <p>Resolution is {@code per-file recordbuf.grpc option > grpc plugin flag > on}, via {@link
 * BridgeContext#enabled}. A file without a {@code service} emits nothing either way, so the default
 * only affects files that declare one.
 *
 * <p>The class name must be free in its package: a generated record or enum with the same name, or
 * a second service of the request generating the same class, fails generation. The registry is
 * built per request, so the bridge tracks the outputs it emitted for that request only.
 */
public final class GrpcBridge implements FormatBridge {

  /** The proto file that owns each output path emitted so far in this request. */
  private final Map<String, String> outputOwners = new HashMap<>();

  private GrpcBridge() {}

  @Override
  public boolean enabledFor(ProtoFile file, BridgeContext ctx) {
    return ctx.enabled(Feature.GRPC, file);
  }

  @Override
  public List<? extends CodeGeneratorResponse.File> emit(
      ProtoFile file, BridgeContext ctx, FileTable table, Formatter formatter) {
    if (!enabledFor(file, ctx) || file.services().isEmpty()) return List.of();
    Set<String> typeNames = new HashSet<>();
    file.messages().forEach(m -> typeNames.add(JavaNames.cap(m.name())));
    file.enums().forEach(e -> typeNames.add(JavaNames.cap(e.name())));
    String pkg = file.javaPackage();
    List<String> descriptor = GrpcDescriptorData.chunks(table, file.fileName());
    List<CodeGeneratorResponse.File> out = new ArrayList<>();
    for (Service service : file.services()) {
      String className = GrpcServiceSourceMapping.className(service);
      if (typeNames.contains(className)) {
        throw new IllegalStateException(
            "gRPC: service "
                + service.fullName()
                + " generates "
                + className
                + ", but "
                + file.fileName()
                + " already generates a type with that name; rename one of them, or turn"
                + " recordbuf.grpc off for this file");
      }
      String path = (pkg.isEmpty() ? "" : pkg.replace('.', '/') + "/") + className + ".java";
      claim(path, file);
      out.add(
          CodeGeneratorResponse.File.newBuilder()
              .setName(path)
              .setContent(
                  GrpcServiceSourceMapping.generate(
                      service, pkg, file.fileName(), descriptor, formatter))
              .build());
    }
    return out;
  }

  private void claim(String outputPath, ProtoFile file) {
    String earlier = outputOwners.putIfAbsent(outputPath, file.fileName());
    if (earlier != null) {
      throw new IllegalStateException(
          "gRPC: "
              + earlier
              + " and "
              + file.fileName()
              + " both generate "
              + outputPath
              + " (the same service name in the same Java package); rename a service, give a"
              + " file another java_package, or turn recordbuf.grpc off for one of them");
    }
  }

  /** The bridge the default registry ships. */
  public static GrpcBridge instance() {
    return new GrpcBridge();
  }
}
