/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.builders.snapshot;

import net.fabricmc.loader.api.FabricLoader;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import javax.annotation.Nullable;

import org.apache.commons.lang3.tuple.Pair;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;

import buildcraft.api.v2.BuildCraftApi;
import buildcraft.api.v2.BuildCraftServices;
import buildcraft.api.v2.library.LibraryService;
import buildcraft.builders.internal.schematic.api2.LibraryServiceImpl;
import buildcraft.lib.internal.debug.BCLog;
import buildcraft.lib.misc.SingleCache;
import buildcraft.lib.nbt.NbtSquisher;
import buildcraft.lib.net.BCNetworkSide;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Persistent snapshot storage with deliberately different client and server responsibilities.
 *
 * <p>The client library contains only blueprints explicitly saved by the player through an Electronic Library.
 * Every server-side blueprint, including a newly created one in singleplayer, belongs to that world's machine
 * storage. The world store is therefore the construction authority; it must never silently fall back to the
 * portable client library.</p>
 */
public final class GlobalSavedDataSnapshots {
    private static final String SNAPSHOT_FILE_EXTENSION = ".bcnbt";
    private static final String CLIENT_LIBRARY_DIRECTORY = "blueprints";
    private static final String LEGACY_CLIENT_DIRECTORY = "snapshots-client";
    private static final String SERVER_CACHE_DIRECTORY = "snapshots-server";
    private static final String SERVER_WORLD_DIRECTORY = "buildcraft/blueprints/server";
    private static final int CLIENT_FILENAME_HASH_LENGTH = 12;
    private static final int CLIENT_FILENAME_NAME_LENGTH = 80;

    private static final Map<BCNetworkSide, GlobalSavedDataSnapshots> INSTANCES = new EnumMap<>(BCNetworkSide.class);

    private final BCNetworkSide side;
    private final File snapshotsFile;
    private final LoadingCache<Snapshot.Key, Optional<Snapshot>> snapshotsCache = CacheBuilder.newBuilder()
        .maximumSize(512)
        .expireAfterAccess(10, TimeUnit.MINUTES)
        .build(CacheLoader.from(key -> Optional.ofNullable(readSnapshot(key)).map(Pair::getLeft)));
    private final SingleCache<List<Snapshot.Key>> listCache = new SingleCache<>(this::readClientList, 1, TimeUnit.SECONDS);

    private GlobalSavedDataSnapshots(BCNetworkSide side) {
        this(side, null);
    }

    private GlobalSavedDataSnapshots(BCNetworkSide side, @Nullable File snapshotsDirectory) {
        this.side = side;
        File gameDirectory = FabricLoader.getInstance().getGameDir().toAbsolutePath().toFile();
        snapshotsFile = snapshotsDirectory != null ? snapshotsDirectory : new File(
            gameDirectory,
            side == BCNetworkSide.CLIENT ? CLIENT_LIBRARY_DIRECTORY : SERVER_CACHE_DIRECTORY
        );
        ensureDirectory(snapshotsFile);
        if (side == BCNetworkSide.CLIENT) {
            migrateLegacyClientLibrary(new File(gameDirectory, LEGACY_CLIENT_DIRECTORY));
        }
    }

    public static void reInit(BCNetworkSide side) {
        INSTANCES.put(side, new GlobalSavedDataSnapshots(side));
    }

    private static GlobalSavedDataSnapshots get(BCNetworkSide side) {
        return INSTANCES.computeIfAbsent(side, GlobalSavedDataSnapshots::new);
    }

    private static GlobalSavedDataSnapshots getServerStore(Level level) {
        File directory = getServerSnapshotDirectory(level);
        GlobalSavedDataSnapshots existing = INSTANCES.get(BCNetworkSide.SERVER);
        if (existing != null && existing.snapshotsFile.equals(directory)) {
            return existing;
        }
        GlobalSavedDataSnapshots created = new GlobalSavedDataSnapshots(BCNetworkSide.SERVER, directory);
        INSTANCES.put(BCNetworkSide.SERVER, created);
        return created;
    }

    public static void saveClientSnapshot(Snapshot snapshot) {
        get(BCNetworkSide.CLIENT).writeClientSnapshot(snapshot);
    }

    @Nullable
    public static Snapshot getClientSnapshot(@Nullable Snapshot.Key key) {
        return get(BCNetworkSide.CLIENT).getSnapshot(key);
    }

    public static List<Snapshot.Key> getClientSnapshotList() {
        return get(BCNetworkSide.CLIENT).listCache.get();
    }

    public static void removeClientSnapshot(Snapshot.Key key) {
        get(BCNetworkSide.CLIENT).removeClientSnapshotInternal(key);
    }

    /**
     * Stores a complete snapshot in the current world's machine storage. This applies to both dedicated and
     * integrated servers: creating a blueprint must not make it globally available in the client's library.
     */
    public static void cacheServerSnapshot(Level level, Snapshot snapshot) {
        if (level == null || level.isClientSide) {
            throw new IllegalArgumentException("Server snapshot caching requires a server level");
        }
        getServerStore(level).writeServerSnapshot(snapshot);
    }

    @Nullable
    public static Snapshot getServerSnapshot(@Nullable Snapshot.Key key) {
        if (key == null) {
            return null;
        }
        GlobalSavedDataSnapshots existing = INSTANCES.get(BCNetworkSide.SERVER);
        if (existing != null) {
            return existing.getSnapshot(key);
        }
        File gameDirectory = FabricLoader.getInstance().getGameDir().toAbsolutePath().toFile();
        if (!new File(gameDirectory, SERVER_CACHE_DIRECTORY).isDirectory()) {
            return null;
        }
        return get(BCNetworkSide.SERVER).getSnapshot(key);
    }

    /**
     * Resolves snapshot data for machines from the current world's authoritative store.
     */
    @Nullable
    public static Snapshot getSnapshotForConstruction(Level level, @Nullable Snapshot.Key key) {
        if (level == null || key == null) {
            return null;
        }
        if (level.isClientSide) {
            return getClientSnapshot(key);
        }
        return getServerStore(level).getSnapshot(key);
    }


    private static File getServerSnapshotDirectory(@Nullable Level level) {
        File gameDirectory = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().toAbsolutePath().toFile();
        if (level != null && !level.isClientSide && level.getServer() != null) {
            try {
                Path worldRoot = level.getServer().getWorldPath(LevelResource.ROOT);
                File directory = worldRoot.resolve(SERVER_WORLD_DIRECTORY).toFile();
                ensureDirectory(directory);
                return directory;
            } catch (RuntimeException e) {
                BCLog.logger.warn("Falling back to the global server snapshot directory", e);
            }
        }
        return new File(gameDirectory, SERVER_CACHE_DIRECTORY);
    }

    private static void ensureDirectory(File directory) {
        if (!directory.exists()) {
            if (!directory.mkdirs()) {
                throw new RuntimeException("Failed to make the snapshot directory: " + directory);
            }
        } else if (!directory.isDirectory()) {
            throw new IllegalStateException("The snapshot path was not a directory: " + directory);
        }
    }

    @Nullable
    private Snapshot getSnapshot(@Nullable Snapshot.Key key) {
        if (key == null) {
            return null;
        }
        return snapshotsCache.getUnchecked(key).orElse(null);
    }

    @Nullable
    private Pair<Snapshot, File> readSnapshot(Snapshot.Key key) {
        if (side == BCNetworkSide.SERVER) {
            return readServerSnapshot(key);
        }
        return findClientSnapshot(key, false);
    }

    @Nullable
    private Pair<Snapshot, File> readServerSnapshot(Snapshot.Key key) {
        File snapshotFile = new File(snapshotsFile, key.toString() + SNAPSHOT_FILE_EXTENSION);
        Snapshot snapshot = readSnapshotFile(snapshotFile);
        if (snapshot == null || !sameContentKey(snapshot.key, key)) {
            return null;
        }
        return Pair.of(snapshot, snapshotFile);
    }

    @Nullable
    private Pair<Snapshot, File> findClientSnapshot(Snapshot.Key key, boolean exactOnly) {
        File[] files = snapshotFiles(snapshotsFile);
        Pair<Snapshot, File> contentMatch = null;
        for (File file : files) {
            Snapshot snapshot = readSnapshotFile(file);
            if (snapshot == null) {
                continue;
            }
            if (snapshot.key.equals(key)) {
                return Pair.of(snapshot, file);
            }
            if (!exactOnly && contentMatch == null && sameContentKey(snapshot.key, key)) {
                contentMatch = Pair.of(snapshot, file);
            }
        }
        return contentMatch;
    }

    private List<Snapshot.Key> readClientList() {
        if (side != BCNetworkSide.CLIENT) {
            return List.of();
        }
        List<Snapshot.Key> result = new ArrayList<>();
        for (File file : snapshotFiles(snapshotsFile)) {
            Snapshot snapshot = readSnapshotFile(file);
            if (snapshot != null && !result.contains(snapshot.key)) {
                result.add(snapshot.key);
            }
        }
        result.sort(Comparator
            .comparing(GlobalSavedDataSnapshots::displayName, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(Snapshot.Key::toString));
        // The client library is intentionally user-editable on disk, so a rescan also drops stale hit/miss entries.
        snapshotsCache.invalidateAll();
        return List.copyOf(result);
    }

    private void writeClientSnapshot(Snapshot snapshot) {
        requireSide(BCNetworkSide.CLIENT);
        Snapshot checked = validatedCopy(snapshot);
        if (checked == null) {
            BCLog.logger.warn("Refused to save a client snapshot with an invalid content key");
            return;
        }
        Pair<Snapshot, File> existing = findClientSnapshot(checked.key, true);
        if (existing != null && existing.getRight().getName().toLowerCase(Locale.ROOT).endsWith(SNAPSHOT_FILE_EXTENSION)) {
            return;
        }
        // Older builds discarded the header when copying a snapshot into the client
        // library. If the player downloads that same named item again, repair the
        // existing headerless file instead of adding a duplicate by content hash.
        if (checked.key.header != null) {
            Pair<Snapshot, File> contentMatch = findClientSnapshot(checked.key, false);
            if (contentMatch != null && contentMatch.getLeft().key.header == null
                && contentMatch.getRight().getName().toLowerCase(Locale.ROOT).endsWith(SNAPSHOT_FILE_EXTENSION)) {
                writeSnapshotFile(contentMatch.getRight(), checked);
                invalidate(checked.key);
                return;
            }
        }
        writeSnapshotFile(nextClientFile(checked), checked);
        invalidate(checked.key);
    }

    private void writeServerSnapshot(Snapshot snapshot) {
        requireSide(BCNetworkSide.SERVER);
        Snapshot checked = validatedCopy(snapshot);
        if (checked == null) {
            throw new IllegalStateException("Refused to cache a server snapshot with an invalid content key");
        }
        File snapshotFile = new File(snapshotsFile, checked.key.toString() + SNAPSHOT_FILE_EXTENSION);
        Snapshot existing = readSnapshotFile(snapshotFile);
        // Older BCCE versions stored headerless construction-cache entries. Upgrade those lazily when the
        // same blueprint next reaches the server, while otherwise retaining the first complete copy for a hash.
        if (existing == null || (existing.key.header == null && checked.key.header != null)) {
            writeSnapshotFile(snapshotFile, checked);
        }
        invalidate(checked.key);
    }

    private void removeClientSnapshotInternal(Snapshot.Key key) {
        requireSide(BCNetworkSide.CLIENT);
        Pair<Snapshot, File> found = findClientSnapshot(key, true);
        if (found == null) {
            found = findClientSnapshot(key, false);
        }
        if (found != null && !found.getRight().delete()) {
            BCLog.logger.warn("Failed to delete the client blueprint file: " + found.getRight());
        }
        invalidate(key);
    }

    private void invalidate(Snapshot.Key key) {
        snapshotsCache.invalidate(key);
        snapshotsCache.invalidateAll();
        listCache.clear();
    }

    @Nullable
    private static Snapshot validatedCopy(Snapshot snapshot) {
        if (snapshot == null || snapshot.key == null) {
            return null;
        }
        try {
            // Do not take the header from the freshly copied key: some snapshot
            // implementations recompute the hash while copying and can drop metadata.
            Snapshot.Header header = snapshot.key.header;
            Snapshot copy = snapshot.copy();
            Snapshot.Key computedKey = copy.key;
            copy.computeKey();
            if (!sameContentKey(computedKey, copy.key)) {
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
    private static Snapshot readSnapshotFile(File file) {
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

    private static boolean sameContentKey(Snapshot.Key left, Snapshot.Key right) {
        return left != null && right != null && Arrays.equals(left.hash, right.hash);
    }

    private static File[] snapshotFiles(File directory) {
        LibraryService library = BuildCraftApi.runtime().service(BuildCraftServices.LIBRARY).orElse(null);
        File[] files = directory.listFiles(file -> file.isFile() &&
            (file.getName().toLowerCase(Locale.ROOT).endsWith(SNAPSHOT_FILE_EXTENSION)
                || library != null && library.formatForFilename(file.getName()).isPresent())
        );
        return files == null ? new File[0] : files;
    }

    private File nextClientFile(Snapshot snapshot) {
        String displayName = snapshot.key.header == null ? snapshot.getType().name().toLowerCase(Locale.ROOT)
            : snapshot.key.header.name;
        String safeName = sanitizeFileName(displayName);
        String hash = snapshot.key.toString();
        String shortHash = hash.substring(0, Math.min(CLIENT_FILENAME_HASH_LENGTH, hash.length()));
        String base = safeName + "-" + shortHash;
        File candidate = new File(snapshotsFile, base + SNAPSHOT_FILE_EXTENSION);
        int suffix = 2;
        while (candidate.exists()) {
            candidate = new File(snapshotsFile, base + "-" + suffix++ + SNAPSHOT_FILE_EXTENSION);
        }
        return candidate;
    }

    private static String sanitizeFileName(String raw) {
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

    private static String displayName(Snapshot.Key key) {
        return key.header == null || key.header.name == null || key.header.name.isBlank() ? key.toString() : key.header.name;
    }

    private static void writeSnapshotFile(File target, Snapshot snapshot) {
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

    private void migrateLegacyClientLibrary(File legacyDirectory) {
        if (!legacyDirectory.isDirectory() || legacyDirectory.equals(snapshotsFile)) {
            return;
        }
        int imported = 0;
        for (File file : snapshotFiles(legacyDirectory)) {
            if (!file.getName().toLowerCase(Locale.ROOT).endsWith(SNAPSHOT_FILE_EXTENSION)) continue;
            Snapshot snapshot = readSnapshotFile(file);
            if (snapshot == null) {
                continue;
            }
            Pair<Snapshot, File> existing = findClientSnapshot(snapshot.key, true);
            if (existing != null) {
                if (!file.delete()) {
                    BCLog.logger.warn("Failed to remove migrated legacy blueprint file: " + file);
                }
                continue;
            }
            File target = nextClientFile(snapshot);
            writeSnapshotFile(target, snapshot);
            if (target.isFile()) {
                imported++;
                if (!file.delete()) {
                    BCLog.logger.warn("Failed to remove migrated legacy blueprint file: " + file);
                }
            }
        }
        if (imported > 0) {
            snapshotsCache.invalidateAll();
            listCache.clear();
            BCLog.logger.info("Imported {} legacy BuildCraft blueprint file(s) into {}", imported, snapshotsFile);
        }
    }

    private void requireSide(BCNetworkSide expected) {
        if (side != expected) {
            throw new IllegalStateException("Snapshot store is " + side + ", expected " + expected);
        }
    }
}
