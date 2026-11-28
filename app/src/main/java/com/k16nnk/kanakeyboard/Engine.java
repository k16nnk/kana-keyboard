package com.k16nnk.kanakeyboard;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetFileDescriptor;

import com.k16nnk.kanakeyboard.engine.Connection;
import com.k16nnk.kanakeyboard.engine.Converter;
import com.k16nnk.kanakeyboard.engine.KanaDict;
import com.k16nnk.kanakeyboard.engine.Learning;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;

/** 辞書・学習をアプリ内で1つだけ持つ。キーボードと設定画面で共有する。 */
public final class Engine {
    private static Engine instance;

    public final Converter converter;
    public final Learning learning;
    private final File learnFile;

    private Engine(Context c) throws IOException {
        KanaDict dict = new KanaDict(map(c, "dict.bin"));
        Connection conn = new Connection(map(c, "conn.bin"));
        learning = new Learning();
        learnFile = new File(c.getFilesDir(), "learning.tsv");
        learning.load(learnFile);
        applySettings(c);
        converter = new Converter(dict, conn, learning);
    }

    public static synchronized Engine get(Context c) throws IOException {
        if (instance == null) instance = new Engine(c.getApplicationContext());
        return instance;
    }

    public static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    public void applySettings(Context c) {
        learning.threshold = prefs(c).getInt("threshold", 2);
    }

    public synchronized void save() {
        learning.save(learnFile, System.currentTimeMillis());
    }

    /** 圧縮されていないアセットはそのまま読む。だめならファイルにコピーしてから読む。 */
    private static ByteBuffer map(Context c, String name) throws IOException {
        try {
            AssetFileDescriptor fd = c.getAssets().openFd(name);
            FileChannel ch = new FileInputStream(fd.getFileDescriptor()).getChannel();
            return ch.map(FileChannel.MapMode.READ_ONLY, fd.getStartOffset(), fd.getDeclaredLength());
        } catch (IOException e) {
            File f = new File(c.getFilesDir(), name);
            if (!f.exists()) {
                File tmp = new File(c.getFilesDir(), name + ".tmp");
                try (InputStream in = c.getAssets().open(name); OutputStream out = new FileOutputStream(tmp)) {
                    byte[] buf = new byte[1 << 16];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                if (!tmp.renameTo(f)) throw new IOException("辞書のコピーに失敗");
            }
            FileChannel ch = new FileInputStream(f).getChannel();
            return ch.map(FileChannel.MapMode.READ_ONLY, 0, ch.size());
        }
    }
}
