package bijnagte.recordbuf.runtime;

import java.util.Arrays;

/**
 * The sizes of the nested messages of one encode. A record cannot remember its own size, and each
 * nested message needs it twice: for its parent's size and for its length prefix. The size pass of
 * a generated codec records each one here, and the write pass reads them back in the same order, so
 * every message is sized once however deeply it is nested.
 *
 * <p>One instance serves one encode on one thread. A flat message records nothing and allocates no
 * storage.
 */
public final class SizeCache {

  private static final int[] NONE = new int[0];

  private int[] sizes = NONE;
  private int recorded;
  private int read;

  /** Claims the next slot, before the message's own nested messages claim theirs. */
  public int reserve() {
    if (recorded == sizes.length) {
      sizes = Arrays.copyOf(sizes, Math.max(16, recorded * 2));
    }
    return recorded++;
  }

  /** Records {@code size} in a slot from {@link #reserve()}. */
  public void set(int slot, int size) {
    sizes[slot] = size;
  }

  /** The next size, in the order the slots were claimed. */
  public int next() {
    return sizes[read++];
  }
}
