package com.example.combat.pack;

import com.sun.net.httpserver.HttpExchange;
import kr.toxicity.model.api.BetterModelPlatform;
import kr.toxicity.model.api.bukkit.BetterModelBukkit;
import kr.toxicity.model.api.event.ModelEventListener;
import kr.toxicity.model.api.event.PluginEndReloadEvent;
import kr.toxicity.model.api.pack.PackResult;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import net.kyori.adventure.resource.ResourcePackStatus;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import team.unnamed.creative.BuiltResourcePack;
import team.unnamed.creative.ResourcePack;
import team.unnamed.creative.metadata.pack.FormatVersion;
import team.unnamed.creative.metadata.pack.PackFormat;
import team.unnamed.creative.resources.MergeStrategy;
import team.unnamed.creative.serialize.minecraft.MinecraftResourcePackReader;
import team.unnamed.creative.serialize.minecraft.MinecraftResourcePackWriter;
import team.unnamed.creative.server.ResourcePackServer;
import team.unnamed.creative.server.handler.ResourcePackRequestHandler;
import team.unnamed.creative.server.request.ResourcePackDownloadRequest;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.stream.Stream;

public final class ResourcePackService {

    private static final UUID PACK_UUID = UUID.nameUUIDFromBytes(
        "combat:server-resource-pack".getBytes(StandardCharsets.UTF_8)
    );
    private static final PackFormat TARGET_PACK_FORMAT = PackFormat.format(
        FormatVersion.of(FormatVersion.FORMAT_26_3)
    );
    private static final MinecraftResourcePackReader DIRECTORY_READER = MinecraftResourcePackReader.builder()
        .lenient(true)
        .build();
    private static final MinecraftResourcePackWriter PACK_WRITER = MinecraftResourcePackWriter.builder()
        .targetPackFormat(TARGET_PACK_FORMAT)
        .build();

    private final JavaPlugin plugin;
    private final Path customPackDirectory;
    private final Path debugZipPath;
    private final List<Consumer<ResourcePack>> contributors = new CopyOnWriteArrayList<>();

    private final AtomicReference<PackConfig> configRef = new AtomicReference<>();
    private final AtomicReference<BuiltResourcePack> currentPackRef = new AtomicReference<>();
    private final AtomicReference<PackResult> betterModelResultRef = new AtomicReference<>();

    private volatile @Nullable ResourcePackServer httpServer;
    private volatile @Nullable ExecutorService httpExecutor;
    private volatile @Nullable ExecutorService buildExecutor;
    private volatile @Nullable ModelEventListener betterModelListener;
    private volatile boolean running;

    public ResourcePackService(@NotNull JavaPlugin plugin) {
        this.plugin = plugin;
        this.customPackDirectory = plugin.getDataPath().resolve("pack");
        this.debugZipPath = plugin.getDataPath().resolve("resource-pack.zip");
        this.configRef.set(PackConfig.from(plugin.getConfig()));
    }

    /**
     * Registers a contributor callback invoked each time the server resource pack is built.
     * Use this to add custom textures, models, item definitions, sounds, or fonts via creative.
     */
    public void addContributor(@NotNull Consumer<ResourcePack> contributor) {
        contributors.add(contributor);
    }

    public void start() {
        running = true;
        ensurePackDirectoryExists();

        buildExecutor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "combat-pack-builder");
            thread.setDaemon(true);
            return thread;
        });

        subscribeToBetterModel();

        PackConfig config = configRef.get();
        if (!config.enabled()) {
            plugin.getLogger().info("Self-hosted resource pack server is disabled in config.yml.");
            return;
        }

        startHttpServer(config);
        rebuildAsync(false);
    }

    public void stop() {
        running = false;

        ModelEventListener listener = betterModelListener;
        betterModelListener = null;
        if (listener != null) {
            listener.unregister();
        }

        stopHttpServer();

        ExecutorService builder = buildExecutor;
        buildExecutor = null;
        if (builder != null) {
            builder.shutdownNow();
        }
    }

    public @NotNull CompletableFuture<@Nullable BuiltResourcePack> reload() {
        plugin.reloadConfig();
        PackConfig previous = configRef.get();
        PackConfig updated = PackConfig.from(plugin.getConfig());
        configRef.set(updated);

        if (!updated.enabled()) {
            stopHttpServer();
            currentPackRef.set(null);
            plugin.getLogger().info("Self-hosted resource pack server disabled after config reload.");
            return CompletableFuture.completedFuture(null);
        }

        if (!previous.sameServerBinding(updated) || httpServer == null) {
            stopHttpServer();
            startHttpServer(updated);
        }

        return rebuildAsync(true);
    }

    public @NotNull CompletableFuture<@Nullable BuiltResourcePack> rebuildAsync(boolean pushToOnlinePlayers) {
        ExecutorService executor = buildExecutor;
        if (!running || executor == null || executor.isShutdown()) {
            return CompletableFuture.completedFuture(null);
        }

        return CompletableFuture.supplyAsync(() -> {
            try {
                BuiltResourcePack built = buildPackSync();
                currentPackRef.set(built);
                if (pushToOnlinePlayers && running && configRef.get().enabled()) {
                    Bukkit.getScheduler().runTask(plugin, this::sendToOnlinePlayers);
                }
                return built;
            } catch (Exception e) {
                plugin.getLogger().log(Level.SEVERE, "Failed to build server resource pack", e);
                return null;
            }
        }, executor);
    }

    public boolean sendTo(@NotNull Player player) {
        PackConfig config = configRef.get();
        if (!config.enabled()) {
            return false;
        }

        BuiltResourcePack pack = currentPackRef.get();
        if (pack == null) {
            return false;
        }

        URI uri = config.packUri(pack.hash());
        ResourcePackInfo info = ResourcePackInfo.resourcePackInfo()
            .id(PACK_UUID)
            .uri(uri)
            .hash(pack.hash())
            .build();

        ResourcePackRequest.Builder requestBuilder = ResourcePackRequest.resourcePackRequest()
            .packs(info)
            .required(config.required())
            .replace(config.replace())
            .callback((uuid, status, audience) -> {
                if (status == ResourcePackStatus.FAILED_DOWNLOAD
                    || status == ResourcePackStatus.FAILED_RELOAD
                    || status == ResourcePackStatus.INVALID_URL) {
                    plugin.getLogger().warning(
                        "Player " + player.getName() + " failed to apply resource pack (" + status + ") from " + uri
                    );
                }
            });

        if (config.prompt() != null) {
            requestBuilder.prompt(config.prompt());
        }

        player.sendResourcePacks(requestBuilder.build());
        return true;
    }

    public void sendToOnlinePlayers() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            sendTo(player);
        }
    }

    public @NotNull PackConfig config() {
        return configRef.get();
    }

    public @Nullable BuiltResourcePack currentPack() {
        return currentPackRef.get();
    }

    public boolean hasMergedBetterModel() {
        return configRef.get().mergeBetterModel() && betterModelResultRef.get() != null;
    }

    public boolean isServerRunning() {
        return httpServer != null;
    }

    private void subscribeToBetterModel() {
        try {
            betterModelListener = BetterModelBukkit.platform()
                .eventBus()
                .subscribe(plugin, PluginEndReloadEvent.class, this::onBetterModelReload);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Could not subscribe to BetterModel reload events", e);
        }
    }

    private void onBetterModelReload(@NotNull PluginEndReloadEvent event) {
        if (!running) {
            return;
        }

        if (event.result() instanceof BetterModelPlatform.ReloadResult.Success success) {
            betterModelResultRef.set(success.packResult());
            PackConfig config = configRef.get();
            if (config.enabled() && config.mergeBetterModel()) {
                plugin.getLogger().info("BetterModel finished reloading; rebuilding merged server resource pack...");
                rebuildAsync(true);
            }
        } else if (event.result() instanceof BetterModelPlatform.ReloadResult.Failure failure) {
            plugin.getLogger().log(Level.WARNING, "BetterModel reload failed; keeping previous BetterModel assets", failure.throwable());
        }
    }

    private @NotNull BuiltResourcePack buildPackSync() throws IOException {
        PackConfig config = configRef.get();
        ResourcePack resourcePack = ResourcePack.resourcePack();

        // 1. Load static override/base files placed in plugins/Combat/pack/ (if any)
        if (hasAnyFiles(customPackDirectory)) {
            ResourcePack folderPack = DIRECTORY_READER.readFromDirectory(customPackDirectory.toFile());
            resourcePack.merge(folderPack, MergeStrategy.override());
        }

        // 2. Run programmatic resource contributors registered by Combat subsystems
        for (Consumer<ResourcePack> contributor : contributors) {
            contributor.accept(resourcePack);
        }

        // 3. Merge BetterModel's generated resource pack (in-memory, preserving Combat overrides)
        PackResult betterModelResult = betterModelResultRef.get();
        if (config.mergeBetterModel() && betterModelResult != null) {
            ResourcePack betterModelPack = BetterModelPackBridge.read(betterModelResult);
            resourcePack.merge(betterModelPack, MergeStrategy.mergeAndKeepFirstOnError());
        }

        // 4. Stamp final MC 26.3 pack.mcmeta (preserves OverlaysMeta merged from BetterModel)
        resourcePack.packMeta(TARGET_PACK_FORMAT, config.description());

        // 5. Compile to ZIP + SHA-1 in memory
        BuiltResourcePack built = PACK_WRITER.build(resourcePack);
        byte[] zipBytes = built.data().toByteArray();

        if (config.writeDebugZip()) {
            Files.createDirectories(debugZipPath.getParent());
            Files.write(debugZipPath, zipBytes);
        }

        plugin.getLogger().info(String.format(
            "Built server resource pack (%d bytes, sha1=%s, betterModelMerged=%s) -> %s",
            zipBytes.length,
            built.hash(),
            config.mergeBetterModel() && betterModelResult != null,
            config.packUri(built.hash())
        ));

        return built;
    }

    private void startHttpServer(@NotNull PackConfig config) {
        AtomicInteger threadCounter = new AtomicInteger(1);
        ExecutorService executor = Executors.newFixedThreadPool(4, runnable -> {
            Thread thread = new Thread(runnable, "combat-pack-http-" + threadCounter.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        });

        try {
            ResourcePackServer server = ResourcePackServer.server()
                .address(config.bindHost(), config.port())
                .executor(executor)
                .handler((ResourcePackRequestHandler) this::handleHttpRequest)
                .build();
            server.start();
            this.httpExecutor = executor;
            this.httpServer = server;
            plugin.getLogger().info(
                "Started self-hosted resource pack server on "
                    + config.bindHost() + ":" + config.port()
                    + " (public base URL: " + config.baseUrl() + ")"
            );
        } catch (IOException e) {
            executor.shutdownNow();
            plugin.getLogger().log(
                Level.SEVERE,
                "Failed to start resource pack HTTP server on " + config.bindHost() + ":" + config.port(),
                e
            );
        }
    }

    private void stopHttpServer() {
        ResourcePackServer server = httpServer;
        httpServer = null;
        if (server != null) {
            server.stop(0);
        }

        ExecutorService executor = httpExecutor;
        httpExecutor = null;
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    private void handleHttpRequest(@Nullable ResourcePackDownloadRequest request, @NotNull HttpExchange exchange) throws IOException {
        PackConfig config = configRef.get();
        if (request == null && config.validMinecraftClientsOnly()) {
            sendPlainText(exchange, 400, "Please use a Minecraft client.\n");
            return;
        }

        BuiltResourcePack pack = currentPackRef.get();
        if (pack == null) {
            sendPlainText(exchange, 503, "Resource pack is still building. Please retry shortly.\n");
            return;
        }

        byte[] data = pack.data().toByteArray();
        exchange.getResponseHeaders().set("Content-Type", "application/zip");
        exchange.getResponseHeaders().set("Cache-Control", "public, max-age=31536000, immutable");
        exchange.getResponseHeaders().set("ETag", "\"" + pack.hash() + "\"");

        if ("HEAD".equalsIgnoreCase(exchange.getRequestMethod())) {
            exchange.getResponseHeaders().set("Content-Length", String.valueOf(data.length));
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
            return;
        }

        exchange.sendResponseHeaders(200, data.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(data);
        }
    }

    private static void sendPlainText(@NotNull HttpExchange exchange, int status, @NotNull String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private void ensurePackDirectoryExists() {
        try {
            Files.createDirectories(customPackDirectory);
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Failed to create custom pack directory at " + customPackDirectory, e);
        }
    }

    private static boolean hasAnyFiles(@NotNull Path directory) throws IOException {
        if (!Files.isDirectory(directory)) {
            return false;
        }
        try (Stream<Path> paths = Files.walk(directory)) {
            return paths.anyMatch(Files::isRegularFile);
        }
    }
}
