package com.wechattodo.assistant;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.zip.GZIPInputStream;

/** Reconstruct the exact signed APK. Literal bytes include the ZIP metadata and signatures. */
final class UpdateDelta {
    private static final int MAGIC = 0x48445031; // HDP1
    private static final int MAX_COPIES = 512;

    private UpdateDelta() {}

    static void apply(File installed, File patch, File target, long size) throws IOException {
        try (RandomAccessFile base = new RandomAccessFile(installed, "r");
             BufferedInputStream raw = new BufferedInputStream(new FileInputStream(patch));
             DataInputStream delta = new DataInputStream(new GZIPInputStream(raw, 32768));
             FileOutputStream out = new FileOutputStream(target)) {
            int magic = delta.readInt();
            int count = delta.readInt();
            if (magic != MAGIC || count < 1 || count > MAX_COPIES) {
                throw new IOException("Invalid update format");
            }
            byte[] buffer = new byte[65536];
            long remaining = size;
            for (int i = 0; i < count; i++) {
                int literal = delta.readInt();
                int offset = delta.readInt();
                int length = delta.readInt();
                if (literal < 0 || offset < 0 || length <= 0 || length > remaining - literal
                        || length > base.length() - offset) {
                    throw new IOException("Invalid update range");
                }
                copy(delta, out, literal, buffer);
                base.seek(offset);
                copy(base, out, length, buffer);
                remaining -= (long) literal + length;
            }
            copy(delta, out, remaining, buffer);
            if (delta.read() != -1) {
                throw new IOException("Unexpected trailing update data");
            }
        }
    }

    private static void copy(java.io.DataInput in, FileOutputStream out, long length, byte[] buffer)
            throws IOException {
        while (length > 0) {
            int n = (int) Math.min(length, buffer.length);
            in.readFully(buffer, 0, n);
            out.write(buffer, 0, n);
            length -= n;
        }
    }
}
