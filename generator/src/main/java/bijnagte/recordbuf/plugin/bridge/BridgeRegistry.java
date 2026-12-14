package bijnagte.recordbuf.plugin.bridge;

import bijnagte.recordbuf.plugin.model.ProtoFile;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.util.ArrayList;
import java.util.List;

/**
 * The {@link FormatBridge}s one generation run offers every file to. The generator builds a
 * registry per request from the bridges it chooses, so this package depends on no concrete bridge.
 *
 * <p>Each file is offered to every bridge in registration order; a bridge emits only when {@link
 * FormatBridge#enabledFor} returns {@code true}. The record/codec output is not a bridge and is
 * always emitted; the registry adds the conditional, per-bridge output that accompanies it.
 */
public final class BridgeRegistry {

  private final List<FormatBridge> bridges;

  /** A registry that offers each file to {@code bridges} in the order given. */
  public BridgeRegistry(List<FormatBridge> bridges) {
    this.bridges = bridges;
  }

  /**
   * Tells every bridge the files of the run it is enabled for, in request order. Call it once,
   * before the first {@link #emitAll}.
   */
  public void prepareAll(List<ProtoFile> files, BridgeContext ctx) {
    for (FormatBridge bridge : bridges) {
      List<ProtoFile> enabled =
          files.stream().filter(file -> bridge.enabledFor(file, ctx)).toList();
      bridge.prepare(enabled, ctx);
    }
  }

  /** Runs every bridge enabled for {@code file} and concatenates their output. */
  public List<CodeGeneratorResponse.File> emitAll(ProtoFile file, BridgeContext ctx) {
    List<CodeGeneratorResponse.File> out = new ArrayList<>();
    for (FormatBridge bridge : bridges) {
      if (bridge.enabledFor(file, ctx)) {
        out.addAll(bridge.emit(file, ctx));
      }
    }
    return out;
  }

  /**
   * The native-image needs of every bridge enabled for {@code file}, merged. Call it after {@link
   * #emitAll} for the same file.
   */
  public NativeImageHints nativeImageHints(ProtoFile file, BridgeContext ctx) {
    NativeImageHints hints = NativeImageHints.NONE;
    for (FormatBridge bridge : bridges) {
      if (bridge.enabledFor(file, ctx)) {
        hints = hints.merge(bridge.nativeImageHints(file, ctx));
      }
    }
    return hints;
  }
}
