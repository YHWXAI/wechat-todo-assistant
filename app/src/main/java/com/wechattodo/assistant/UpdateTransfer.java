package com.wechattodo.assistant;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.nio.file.Files;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Locale;

final class UpdateTransfer {
    record Asset(String name, long size, String digest) {}
    record Patch(String baseDigest, Asset asset) {}

    interface Source {
        HttpURLConnection open(String name) throws IOException;
    }

    interface Progress {
        void report(boolean incremental, long bytes, long total);
    }

    private static final long REPORT_INTERVAL = 200_000_000L;
    private final File folder;
    private final Asset full;
    private final Patch patch;
    private final Source source;
    private final Progress progress;

    UpdateTransfer(File folder, Asset full, Patch patch, Source source, Progress progress) {
        this.folder = folder;
        this.full = full;
        this.patch = patch;
        this.source = source;
        this.progress = progress;
    }

    // Scope both partials to this release, even if a later release reuses a filename.
    private File partial(Asset asset) {
        return new File(folder, full.digest().substring(7) + "-" + asset.digest().substring(7)
                + (asset == full ? ".part.apk" : ".part"));
    }

    boolean pending() {
        return partial(full).isFile() || (patch != null && partial(patch.asset()).isFile());
    }

    File prepare(File installed) throws IOException, GeneralSecurityException {
        Files.createDirectories(folder.toPath());
        File apk = new File(folder, "candidate.apk");
        File complete = partial(full);
        File delta = patch == null ? null : partial(patch.asset());
        File[] files = folder.listFiles();
        if (files != null) {
            for (File file : files) {
                if (!file.equals(complete) && !file.equals(delta)) {
                    Files.deleteIfExists(file.toPath());
                }
            }
        }
        // Never repeat a failed patch while resuming a full download.
        if (patch != null && !complete.exists() && installed.isFile()
                && matches(installed, patch.baseDigest())) {
            try {
                fetch(patch.asset(), delta);
                requireSpace(full.size());
                try {
                    UpdateDelta.apply(installed, delta, apk, full.size());
                    if (apk.length() == full.size() && matches(apk, full.digest())) {
                        return apk;
                    }
                } catch (IOException invalidPatch) {
                    // Incompatible delta. Only the original signed full package is usable.
                }
                Files.deleteIfExists(apk.toPath());
            } catch (InvalidAsset invalidPatch) {
                // A missing or corrupt patch can fall back. Network interruptions must propagate.
            }
        }
        if (delta != null) {
            Files.deleteIfExists(delta.toPath());
        }
        requireSpace(full.size() - complete.length());
        fetch(full, complete);
        return complete;
    }

    // Do not evict other apps' caches to stage an optional update.
    @SuppressWarnings("UsableSpace")
    private void requireSpace(long bytes) throws IOException {
        if (folder.getUsableSpace() < bytes) {
            throw new InsufficientSpace();
        }
    }

    void clear() throws IOException {
        Files.deleteIfExists(partial(full).toPath());
        if (patch != null) {
            Files.deleteIfExists(partial(patch.asset()).toPath());
        }
    }

    private void fetch(Asset asset, File file) throws IOException, GeneralSecurityException {
        long offset = file.length();
        if (offset > asset.size()) {
            Files.delete(file.toPath());
            offset = 0;
        }
        // If a power loss damaged a saved prefix, retry the same small asset once from zero.
        for (;;) {
            if (offset < asset.size() && !request(asset, file, offset)) {
                offset = 0;
                request(asset, file, 0);
            }
            progress.report(asset != full, asset.size(), asset.size());
            if (file.length() == asset.size() && matches(file, asset.digest())) {
                return;
            }
            Files.deleteIfExists(file.toPath());
            if (offset == 0) {
                throw new InvalidAsset();
            }
            offset = 0;
        }
    }

    private boolean request(Asset asset, File file, long offset) throws IOException {
        HttpURLConnection connection = source.open(asset.name());
        try {
            connection.setRequestProperty("Accept-Encoding", "identity");
            if (offset > 0) {
                connection.setRequestProperty("Range", "bytes=" + offset + "-");
            }
            int status = connection.getResponseCode();
            if (status == 200) {
                offset = 0; // Server ignored Range. Truncate instead of appending the full response.
            } else if (status == 206 && offset > 0) {
                String range = "bytes " + offset + "-" + (asset.size() - 1) + "/" + asset.size();
                if (!range.equals(connection.getHeaderField("Content-Range"))) {
                    return false;
                }
            } else if (status == 416 && offset > 0) {
                return false;
            } else if (status == 404 || status == 410 || status == 206) {
                throw new InvalidAsset();
            } else {
                throw new IOException("HTTP " + status);
            }
            long length = connection.getContentLengthLong();
            if (length >= 0 && length != asset.size() - offset) {
                if (offset > 0) {
                    return false;
                }
                throw new InvalidAsset();
            }
            try (InputStream input = connection.getInputStream();
                 FileOutputStream output = new FileOutputStream(file, offset > 0)) {
                long last = System.nanoTime();
                progress.report(asset != full, offset, asset.size());
                byte[] buffer = new byte[65536];
                int n;
                while ((n = input.read(buffer)) != -1) {
                    if (n > asset.size() - offset) {
                        throw new InvalidAsset();
                    }
                    output.write(buffer, 0, n);
                    offset += n;
                    long now = System.nanoTime();
                    if (offset < asset.size() && now - last >= REPORT_INTERVAL) {
                        progress.report(asset != full, offset, asset.size());
                        last = now;
                    }
                }
                output.getFD().sync();
            }
            if (offset != asset.size()) {
                throw new IOException("Incomplete update");
            }
            return true;
        } finally {
            connection.disconnect();
        }
    }

    static boolean matches(File file, String digest) throws IOException, GeneralSecurityException {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[65536];
            int n;
            while ((n = in.read(buffer)) != -1) {
                sha.update(buffer, 0, n);
            }
        }
        StringBuilder actual = new StringBuilder("sha256:");
        for (byte b : sha.digest()) {
            actual.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        }
        return digest.contentEquals(actual);
    }

    static final class InsufficientSpace extends IOException {}
    static final class InvalidAsset extends IOException {}
}
