package com.example.combat;

import io.papermc.paper.plugin.loader.PluginClasspathBuilder;
import io.papermc.paper.plugin.loader.PluginLoader;
import io.papermc.paper.plugin.loader.library.impl.MavenLibraryResolver;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.graph.Dependency;
import org.eclipse.aether.graph.Exclusion;
import org.eclipse.aether.repository.RemoteRepository;
import org.jetbrains.annotations.NotNull;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

@SuppressWarnings({"UnstableApiUsage", "unused"})
public final class CombatPluginLoader implements PluginLoader {

    private static final List<Exclusion> PROVIDED_EXCLUSIONS = List.of(
        new Exclusion("net.kyori", "*", "*", "*"),
        new Exclusion("com.google.code.gson", "gson", "*", "*")
    );

    @Override
    public void classloader(@NotNull PluginClasspathBuilder classpathBuilder) {
        MavenLibraryResolver resolver = new MavenLibraryResolver();
        resolver.addRepository(new RemoteRepository.Builder(
            "central",
            "default",
            MavenLibraryResolver.MAVEN_CENTRAL_DEFAULT_MIRROR
        ).build());
        resolver.addRepository(new RemoteRepository.Builder(
            "nexomc",
            "default",
            "https://repo.nexomc.com/releases/"
        ).build());

        try (
            var stream = Objects.requireNonNull(
                getClass().getClassLoader().getResourceAsStream("combat-libraries.txt"),
                "Missing combat-libraries.txt resource"
            );
            var reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
        ) {
            String line;
            while ((line = reader.readLine()) != null) {
                String coords = line.trim();
                if (coords.isEmpty() || coords.startsWith("#")) {
                    continue;
                }
                resolver.addDependency(new Dependency(new DefaultArtifact(coords), null, false, PROVIDED_EXCLUSIONS));
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read combat-libraries.txt", e);
        }

        classpathBuilder.addLibrary(resolver);
    }
}
