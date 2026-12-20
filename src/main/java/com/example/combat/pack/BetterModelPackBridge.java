package com.example.combat.pack;

import kr.toxicity.model.api.pack.PackByte;
import kr.toxicity.model.api.pack.PackMeta;
import kr.toxicity.model.api.pack.PackResult;
import org.jetbrains.annotations.NotNull;
import team.unnamed.creative.ResourcePack;
import team.unnamed.creative.base.Readable;
import team.unnamed.creative.serialize.minecraft.MinecraftResourcePackReader;
import team.unnamed.creative.serialize.minecraft.fs.FileTreeReader;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;

/**
 * Converts a BetterModel {@link PackResult} directly into a {@link ResourcePack} in memory,
 * independent of BetterModel's configured {@code pack-type} (zip, folder, or none).
 */
public final class BetterModelPackBridge {

    private static final MinecraftResourcePackReader LENIENT_READER = MinecraftResourcePackReader.builder()
        .lenient(true)
        .build();

    private BetterModelPackBridge() {
    }

    public static @NotNull ResourcePack read(@NotNull PackResult packResult) {
        // Ensure pack.mcmeta is read first so creative registers pack_format and all overlay directories
        // before encountering files inside overlay folders.
        List<PackByte> ordered = new ArrayList<>();
        PackByte packMetaEntry = null;

        Iterator<PackByte> rawIterator = packResult.stream().iterator();
        while (rawIterator.hasNext()) {
            PackByte entry = rawIterator.next();
            if (PackMeta.PATH.path().equals(entry.path().path())) {
                packMetaEntry = entry;
            } else {
                ordered.add(entry);
            }
        }

        if (packMetaEntry != null) {
            ordered.addFirst(packMetaEntry);
        }

        try (FileTreeReader treeReader = new PackByteTreeReader(ordered)) {
            return LENIENT_READER.read(treeReader);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to read BetterModel resource pack into creative", e);
        }
    }

    private static final class PackByteTreeReader implements FileTreeReader {

        private final Iterator<PackByte> iterator;
        private PackByte current;

        private PackByteTreeReader(@NotNull List<PackByte> entries) {
            this.iterator = entries.iterator();
        }

        @Override
        public boolean hasNext() {
            return iterator.hasNext();
        }

        @Override
        public String next() {
            if (!iterator.hasNext()) {
                throw new NoSuchElementException();
            }
            current = iterator.next();
            return current.path().path();
        }

        @Override
        public @NotNull InputStream stream() {
            if (current == null) {
                throw new IllegalStateException("next() must be called before stream()");
            }
            return new ByteArrayInputStream(current.bytes());
        }

        @Override
        public @NotNull Readable content() {
            if (current == null) {
                throw new IllegalStateException("next() must be called before content()");
            }
            byte[] bytes = current.bytes();
            return () -> new ByteArrayInputStream(bytes);
        }

        @Override
        public void close() {
            // In-memory reader; nothing to close.
        }
    }
}
