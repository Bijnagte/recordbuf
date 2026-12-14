package bijnagte.recordbuf.plugin.bridge;

import bijnagte.recordbuf.plugin.model.ProtoFile;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.util.List;

/**
 * The extension slot a non-protobuf wire-format bridge plugs into: the record/codec generator owns
 * the protobuf wire format (a message's {@code Codec} is never touched), and a {@code FormatBridge}
 * <em>adds</em> a same-shaped conversion of every message/enum into its own format — a per-type
 * representation, a per-type converter, and the per-type schema, alongside the record's output.
 *
 * <p>Each bridge decides per file whether it is enabled: the file's own option, else the bridge's
 * plugin parameter, else its built-in default. {@link BridgeRegistry} calls {@link #enabledFor} and
 * {@link #emit} only for an enabled file, so {@code emit} does not re-check it. A disabled bridge
 * and an absent bridge both produce no output; the record/codec output is always emitted.
 *
 * <p>A bridge instance serves one generation run and may keep per-run state. The generator creates
 * a new one for every request.
 */
public interface FormatBridge {

  /** Whether this bridge emits its output for {@code file}. */
  boolean enabledFor(ProtoFile file, BridgeContext ctx);

  /**
   * Called once before the first {@link #emit} of a run with every file the run generates and this
   * bridge is enabled for, in request order, so a bridge whose output of one file depends on the
   * other files of the request can look across them first. The default does nothing.
   */
  default void prepare(List<ProtoFile> files, BridgeContext ctx) {}

  /**
   * This bridge's output files for {@code file}, for which {@link #enabledFor} returned {@code
   * true}. Sources are rendered through {@link BridgeContext#formatter()}; cross-file references
   * resolve through {@link BridgeContext#table()}.
   */
  List<CodeGeneratorResponse.File> emit(ProtoFile file, BridgeContext ctx);

  /**
   * What this bridge's output for {@code file} needs from a GraalVM native image. Called after
   * {@link #emit} for a file the bridge emitted, so it may reuse what {@code emit} worked out; the
   * default needs nothing.
   */
  default NativeImageHints nativeImageHints(ProtoFile file, BridgeContext ctx) {
    return NativeImageHints.NONE;
  }
}
