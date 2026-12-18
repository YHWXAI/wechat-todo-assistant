package com.wechattodo.assistant;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.GZIPOutputStream;

/** Exercises the updater with a deterministic interrupted connection and a fresh client per attempt. */
public final class UpdateTransferCheck {
    private static byte[] old, apk, delta;
    private static File installed, dir;
    private static final List<String> requests = new ArrayList<>();
    private static String behavior;

    private static String sha(byte[] data) throws Exception {
        return "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    }

    private static HttpURLConnection source(String name) throws IOException {
        return new HttpURLConnection(new URL("https://example.invalid/" + name)) {
            final byte[] data = name.equals("patch") ? delta : apk;
            int start;

            public int getResponseCode() {
                String range = getRequestProperty("Range");
                requests.add(name + ":" + range);
                assert "identity".equals(getRequestProperty("Accept-Encoding"));
                if (name.equals("patch") && behavior.equals("missing")) return 404;
                if (range == null || behavior.equals("ignore")) return 200;
                if (behavior.equals("reject")) return 416;
                start = Integer.parseInt(range.substring(6, range.length()-1));
                return 206;
            }
            public long getContentLengthLong() { return data.length - start; }
            public String getHeaderField(String key) {
                return behavior.equals("wrong") ? "bytes 0-9/10" :
                        "bytes " + start + "-" + (data.length-1) + "/" + data.length;
            }
            public InputStream getInputStream() {
                byte[] bytes = data.clone();
                if (behavior.equals("damage") && data == delta) bytes[0] ^= 1;
                return new ByteArrayInputStream(bytes, start, behavior.equals("stop") ? 17 : bytes.length-start);
            }
            public void disconnect() {}
            public void connect() {}
            public boolean usingProxy() { return false; }
        };
    }

    private static UpdateTransfer client(boolean incremental) throws Exception {
        return new UpdateTransfer(dir, new UpdateTransfer.Asset("full", apk.length, sha(apk)),
                incremental ? new UpdateTransfer.Patch(sha(old),
                        new UpdateTransfer.Asset("patch", delta.length, sha(delta))) : null,
                UpdateTransferCheck::source, (p,n,total) -> {
                    assert n <= total && total == (p ? delta.length : apk.length);
                });
    }

    private static void run(boolean incremental, String mode, String... expected) throws Exception {
        requests.clear();
        behavior = mode;
        UpdateTransfer update = client(incremental);
        try {
            File result = update.prepare(installed);
            assert !mode.equals("stop");
            assert Arrays.equals(apk, Files.readAllBytes(result.toPath()));
            Files.delete(result.toPath());
            update.clear();
            assert !update.pending();
        } catch (IOException e) {
            if (!mode.equals("stop")) throw e;
            assert client(incremental).pending();
        }
        assert requests.equals(Arrays.asList(expected)) : requests;
    }

    private static byte[] createPatch(int offset) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(bytes))) {
            out.writeInt(0x48445031);
            out.writeInt(1);
            out.writeInt(10);
            out.writeInt(offset);
            out.writeInt(4000);
            out.write(apk, 0, 10);
            out.write(apk, 4010, apk.length-4010);
        }
        return bytes.toByteArray();
    }

    public static void main(String[] args) throws Exception {
        Path tmp = Files.createTempDirectory("update-check");
        dir = tmp.resolve("transfer").toFile();
        installed = tmp.resolve("installed.apk").toFile();
        old = new byte[4096];
        new Random(12).nextBytes(old);
        Files.write(installed.toPath(), old);
        apk = old.clone();
        System.arraycopy(old, 42, apk, 10, 4000);
        delta = createPatch(42);
        for (boolean incremental : new boolean[]{true, false}) {
            String name = incremental ? "patch:" : "full:";
            for (String mode : new String[]{"resume", "ignore", "wrong", "reject"}) {
                run(incremental, "stop", name+"null");
                if (mode.equals("wrong") || mode.equals("reject")) {
                    run(incremental, mode, name+"bytes=17-", name+"null");
                } else {
                    run(incremental, mode, name+"bytes=17-");
                }
            }
        }
        run(true, "stop", "patch:null");
        try (RandomAccessFile broken = new RandomAccessFile(dir.listFiles()[0], "rw")) {
            broken.write(0);
        }
        run(true, "resume", "patch:bytes=17-", "patch:null");
        run(true, "missing", "patch:null", "full:null");
        run(true, "damage", "patch:null", "full:null");
        run(false, "stop", "full:null");
        run(true, "resume", "full:bytes=17-");
        delta = createPatch(Integer.MAX_VALUE);
        run(true, "invalid", "patch:null", "full:null");
        delta = createPatch(43);
        run(true, "wrong-output", "patch:null", "full:null");
        Files.write(installed.toPath(), apk);
        run(true, "wrong-base", "full:null");
        Files.delete(installed.toPath());
        Files.delete(dir.toPath());
        Files.delete(tmp);
        System.out.println("Update transfer, resume and fallback checks passed");
    }
}
