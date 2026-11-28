package com.k16nnk.kanakeyboard.engine;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** 品詞どうしのつながりやすさ(Mozcの連接コスト)。小さいほど自然。 */
public final class Connection {
    private final ByteBuffer b;
    private final int n;

    public Connection(ByteBuffer buf) {
        b = buf.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        n = b.getInt(0);
    }

    /** 左の単語の右ID と 右の単語の左ID のつながりコスト。 */
    public int cost(int leftRid, int rightLid) {
        if (leftRid < 0 || leftRid >= n || rightLid < 0 || rightLid >= n) return 3000;
        return b.getShort(4 + 2 * (leftRid * n + rightLid));
    }
}
