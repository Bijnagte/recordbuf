package bijnagte.recordbuf.plugin.bridge;

import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.util.ArrayList;
import java.util.List;

/**
 * The registry of {@link FormatBridge}s a {@code recordbuf} invocation runs over every file. A
 * registry is built fresh per invocation (so per-call generation stays stateless) and seeded with
 * the bridges the plugin ships; a future bridge (say, a JSON or a different-wire bridge) plugs in
 * by registering itself, with <em>no</em> change to the record/codec generator or a new user-facing
 * flag — that is the extension-slot seam R1/R2 want.
 *
 * <p>Each file is offered to every bridge in registration order; a bridge emits for a file only
 * when {@link FormatBridge#enabledFor} returns {@code true}, so a disabled bridge and an absent
 * bridge both yield no output. The record/codec output is always emitted (it is not a bridge); the
 * registry adds the conditional, per-bridge output that accompanies it.
 */
public final class BridgeRegistry {

  private final List<FormatBridge> bridges;

  private BridgeRegistry(List<FormatBridge> bridges) {
    this.bridges = bridges;
  }

  /**
   * A fresh registry seeded with the bridges the plugin ships: Avro, GraphQL, JSON Schema, then
   * gRPC.
   */
  public static BridgeRegistry defaultRegistry() {
    return new BridgeRegistry(
        List.of(
            AvroBridge.instance(),
            GraphQlBridge.instance(),
            JsonSchemaBridge.instance(),
            GrpcBridge.instance()));
  }

  /**
   * Run every registered bridge over {@code file}; concatenate each enabled bridge's output. {@code
   * formatter} is threaded to each bridge so its rendered Java surfaces are formatted the same way
   * as the record/enum files; {@code table} is the request's type-resolution table, for a bridge to
   * walk cross-file references into the reachable type graph.
   */
  public List<? extends CodeGeneratorResponse.File> emitAll(
      ProtoFile file, BridgeContext ctx, FileTable table, Formatter formatter) {
    List<CodeGeneratorResponse.File> out = new ArrayList<>();
    for (FormatBridge bridge : bridges) {
      if (bridge.enabledFor(file, ctx)) {
        out.addAll(bridge.emit(file, ctx, table, formatter));
      }
    }
    return out;
  }
}
