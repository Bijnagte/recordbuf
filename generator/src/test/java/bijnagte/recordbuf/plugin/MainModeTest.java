package bijnagte.recordbuf.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;

import bijnagte.recordbuf.plugin.Main.Mode;
import org.junit.jupiter.api.Test;

/** The mode rule: arguments pick the CLI, no arguments pick the protoc plugin or print help. */
class MainModeTest {

  @Test
  void noArgsWithPipedStdinIsPluginMode() {
    assertEquals(Mode.PLUGIN, Main.decide(0, false));
  }

  @Test
  void noArgsOnATerminalPrintsHelp() {
    assertEquals(Mode.HELP, Main.decide(0, true));
  }

  @Test
  void anyArgumentIsCliModeEvenWhenStdinIsPiped() {
    assertEquals(Mode.CLI, Main.decide(1, false));
    assertEquals(Mode.CLI, Main.decide(3, true));
  }
}
