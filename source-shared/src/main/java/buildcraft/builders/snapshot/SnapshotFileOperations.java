/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */
package buildcraft.builders.snapshot;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Locale;
import javax.annotation.Nullable;
import buildcraft.api.v2.BuildCraftApi;
import buildcraft.api.v2.BuildCraftServices;
import buildcraft.api.v2.library.LibraryService;
import buildcraft.builders.internal.schematic.api2.LibraryServiceImpl;
import buildcraft.lib.internal.debug.BCLog;
import buildcraft.lib.nbt.NbtSquisher;

/** File operations shared by client and server snapshot stores across loaders. */
public final class SnapshotFileOperations {
    static final String SNAPSHOT_FILE_EXTENSION = ".bcnbt";
    private static final int CLIENT_FILENAME_NAME_LENGTH = 80;

    private SnapshotFileOperations() {}

    static void ensureDirectory(File directory) {
        if (!directory.exists()) {
            if (!directory.mkdirs()) {
                throw new RuntimeException("Failed to make the snapshot directory: " + directory);
            }
        } else if (!directory.isDirectory()) {
            throw new IllegalStateException("The snapshot path was not a directory: " + directory);
        }
    }

    @Nullable
    public static Snapshot validatedCopy(Snapshot snapshot) {
        if (snapshot == null || snapshot.key == null) {
            return null;
        }
        try {
            // Do not take the header from the freshly copied key: some snapshot
            // implementations recompute the hash while copying and can drop metadata.
            Snapshot.Key originalKey = snapshot.key;
            Snapshot.Header header = snapshot.key.header;
            Snapshot copy = snapshot.copy();
            copy.computeKey();
            // copy() already computes a new hash. Compare with the received key, not another computed key.
            if (!sameContentKey(originalKey, copy.key)) {
                return null;
            }
            if (header != null && !sameContentKey(header.key, copy.key)) {
                return null;
            }
            copy.key = new Snapshot.Key(copy.key, header);
            return copy;
        } catch (RuntimeException e) {
            BCLog.logger.warn("Failed to validate BuildCraft snapshot", e);
            return null;
        }
    }

    @Nullable
    static Snapshot readSnapshotFile(File file) {
        if (!file.isFile()) return null;
        boolean nativeFormat = file.getName().toLowerCase(Locale.ROOT).endsWith(SNAPSHOT_FILE_EXTENSION);
        LibraryService library = BuildCraftApi.runtime().service(BuildCraftServices.LIBRARY).orElse(null);
        if (!nativeFormat && (library == null || library.formatForFilename(file.getName()).isEmpty())) return null;
        try {
            Snapshot snapshot;
            if (nativeFormat) {
                try (FileInputStream input = new FileInputStream(file)) {
                    snapshot = Snapshot.readFromNBT(NbtSquisher.expand(input));
                }
            } else {
                if (Files.size(file.toPath()) > LibraryServiceImpl.MAX_FORMAT_BYTES) return null;
                snapshot = LibraryServiceImpl.normalizedSnapshot(file.getName(),
                    library.decode(file.getName(), Files.readAllBytes(file.toPath())).orElseThrow());
            }
            Snapshot checked = validatedCopy(snapshot);
            if (checked == null) {
                BCLog.logger.warn("Ignored blueprint with an invalid content key: " + file);
            }
            return checked;
        } catch (IOException | RuntimeException e) {
            BCLog.logger.warn("Failed to read the snapshot " + file, e);
            return null;
        }
    }

    static boolean sameContentKey(Snapshot.Key left, Snapshot.Key right) {
        return left != null && right != null && Arrays.equals(left.hash, right.hash);
    }

    static File[] snapshotFiles(File directory) {
        LibraryService library = BuildCraftApi.runtime().service(BuildCraftServices.LIBRARY).orElse(null);
        File[] files = directory.listFiles(file -> file.isFile() &&
            (file.getName().toLowerCase(Locale.ROOT).endsWith(SNAPSHOT_FILE_EXTENSION)
                || library != null && library.formatForFilename(file.getName()).isPresent())
        );
        return files == null ? new File[0] : files;
    }

    static String sanitizeFileName(String raw) {
        String value = raw == null ? "" : raw.trim();
        StringBuilder safe = new StringBuilder();
        for (int i = 0; i < value.length() && safe.length() < CLIENT_FILENAME_NAME_LENGTH; i++) {
            char c = value.charAt(i);
            if (Character.isISOControl(c) || c == '\\' || c == '/' || c == ':' || c == '*' || c == '?' || c == '"'
                || c == '<' || c == '>' || c == '|') {
                safe.append('_');
            } else {
                safe.append(c);
            }
        }
        while (safe.length() > 0 && (safe.charAt(safe.length() - 1) == '.' || safe.charAt(safe.length() - 1) == ' ')) {
            safe.setLength(safe.length() - 1);
        }
        String result = safe.toString().trim();
        if (result.isEmpty()) {
            result = "blueprint";
        }
        String upper = result.toUpperCase(Locale.ROOT);
        if (upper.equals("CON") || upper.equals("PRN") || upper.equals("AUX") || upper.equals("NUL")
            || upper.matches("COM[1-9]") || upper.matches("LPT[1-9]")) {
            result = "_" + result;
        }
        return result;
    }

    static String displayName(Snapshot.Key key) {
        return key.header == null || key.header.name == null || key.header.name.isBlank() ? key.toString() : key.header.name;
    }

    static void writeSnapshotFile(File target, Snapshot snapshot) {
        File temp = null;
        try {
            temp = File.createTempFile(".buildcraft-blueprint-", ".tmp", target.getParentFile());
            boolean needsVerification = false;
            try (FileOutputStream output = new FileOutputStream(temp)) {
                // NbtIo.writeCompressed may close the provided stream. Keep the
                // file descriptor open until sync/force and the atomic move finish.
                NbtSquisher.squishVanilla(Snapshot.writeToNBT(snapshot),
                    new java.io.FilterOutputStream(output) {
                        @Override
                        public void close() throws IOException {
                            flush();
                        }
                    });
                try {
                    output.getFD().sync();
                } catch (java.io.SyncFailedException syncFailure) {
                    // FileDescriptor.sync may fail on some Windows filesystems even though
                    // the complete temporary file is readable. Never bypass an I/O error on
                    // other systems, and never publish an unverified temporary snapshot.
                    if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
                        throw syncFailure;
                    }
                    try {
                        output.getChannel().force(true);
                    } catch (IOException forceFailure) {
                        needsVerification = true;
                        BCLog.logger.warn("Windows could not force blueprint storage to disk; "
                            + "verifying the temporary file before atomic publication: " + target,
                            forceFailure);
                    }
                }
            }
            if (needsVerification) {
                // This confirms content integrity, not power-loss durability. The atomic
                // move still protects readers from a partially written final file.
                try (FileInputStream input = new FileInputStream(temp)) {
                    Snapshot restored = validatedCopy(Snapshot.readFromNBT(NbtSquisher.expand(input)));
                    if (restored == null || !sameContentKey(restored.key, snapshot.key)) {
                        throw new IOException("Blueprint write-back verification failed: " + target);
                    }
                } catch (RuntimeException invalid) {
                    throw new IOException("Blueprint write-back verification failed: " + target, invalid);
                }
            }
            try {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to write the snapshot file: " + target, e);
        } finally {
            if (temp != null && temp.exists() && !temp.delete()) {
                temp.deleteOnExit();
            }
        }
    }
}
