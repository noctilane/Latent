package com.traneptora.jxlatte.frame;

import java.io.IOException;

/** Latent: takes a frame's samples one group at a time, see {@link Frame#decodeGroups}. */
public interface GroupSink {
    /** The samples of the group whose top left pixel is at (x, y) in the frame, as [channel][row][column]. */
    void accept(int y, int x, int[][][] samples) throws IOException;
}
