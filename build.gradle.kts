import java.io.ByteArrayOutputStream
import java.nio.file.Files
import javax.inject.Inject
import org.gradle.process.ExecOperations
import xyz.jpenilla.runpaper.task.RunServer

plugins {
    `java-library`
    id("io.papermc.paperweight.userdev") version "2.0.0-beta.24"
    id("xyz.jpenilla.run-paper") version "3.1.0"
}

group = "com.example.combat"
version = "1.0.0-SNAPSHOT"

val creativeVersion = "1.15.4"
val betterModelVersion = "3.8.0"
val vineflowerVersion = "1.12.0"

val vineflower = configurations.dependencyScope("vineflower")
val vineflowerClasspathConfig = configurations.resolvable("vineflowerClasspath") {
    extendsFrom(vineflower.get())
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/") {
        name = "papermc"
    }
    maven("https://repo.nexomc.com/releases/") {
        name = "nexomc"
    }
}

dependencies {
    paperweight.paperDevBundle("26.3.build.+")

    compileOnly("team.unnamed:creative-api:$creativeVersion") {
        exclude(group = "net.kyori")
        exclude(group = "com.google.code.gson")
    }
    compileOnly("team.unnamed:creative-serializer-minecraft:$creativeVersion") {
        exclude(group = "net.kyori")
        exclude(group = "com.google.code.gson")
    }
    compileOnly("team.unnamed:creative-server:$creativeVersion") {
        exclude(group = "net.kyori")
        exclude(group = "com.google.code.gson")
    }

    compileOnly("io.github.toxicity188:bettermodel-bukkit-api:$betterModelVersion")

    add(vineflower.name, "org.vineflower:vineflower:$vineflowerVersion")
}

tasks {
    compileJava {
        options.release = 25
        options.encoding = Charsets.UTF_8.name()
    }

    javadoc {
        options.encoding = Charsets.UTF_8.name()
    }

    processResources {
        val props = mapOf(
            "version" to project.version,
            "creativeVersion" to creativeVersion,
        )
        inputs.properties(props)
        filteringCharset = Charsets.UTF_8.name()
        filesMatching(listOf("paper-plugin.yml", "combat-libraries.txt")) {
            expand(props)
        }
    }

    withType<RunServer>().configureEach {
        downloadPlugins {
            hangar("BetterModel", betterModelVersion)
        }
    }

    runServer {
        minecraftVersion("26.3")
    }

    register<DecompileJarsTask>("decompileJars") {
        group = "decompilation"
        description = "Decompiles .jar files in jars/ into decompiled/<file>/ using Vineflower, skipping existing directories."
        vineflowerClasspath.from(vineflowerClasspathConfig)
        javaLauncher.set(project.javaToolchains.launcherFor(java.toolchain))
        jarsDir.set(layout.projectDirectory.dir("jars"))
        outputDir.set(layout.projectDirectory.dir("decompiled"))
        maxHeapSize.set(providers.gradleProperty("decompileMaxHeap").orElse("8g"))
        threadCount.set(providers.gradleProperty("decompileThreads").map(String::toInt))
        outputs.upToDateWhen { false }
    }
}

abstract class DecompileJarsTask @Inject constructor(
    private val execOperations: ExecOperations,
) : DefaultTask() {

    @get:Classpath
    abstract val vineflowerClasspath: ConfigurableFileCollection

    @get:Nested
    abstract val javaLauncher: Property<JavaLauncher>

    @get:Internal
    abstract val jarsDir: DirectoryProperty

    @get:Internal
    abstract val outputDir: DirectoryProperty

    @get:Input
    abstract val maxHeapSize: Property<String>

    @get:Input
    @get:Optional
    abstract val threadCount: Property<Int>

    @TaskAction
    fun decompile() {
        val inputRoot = jarsDir.get().asFile
        val outputRoot = outputDir.get().asFile

        if (!inputRoot.isDirectory) {
            logger.lifecycle("Input directory does not exist: ${inputRoot.path}")
            return
        }

        val jarFiles = inputRoot.listFiles()
            ?.filter { it.isFile && it.extension.equals("jar", ignoreCase = true) }
            ?.sortedBy { it.name.lowercase() }
            .orEmpty()

        if (jarFiles.isEmpty()) {
            logger.lifecycle("No .jar files found in ${inputRoot.path}.")
            return
        }

        outputRoot.mkdirs()

        val failures = mutableListOf<String>()
        var decompiledCount = 0
        var skippedCount = 0

        for (jarFile in jarFiles) {
            val baseName = jarFile.nameWithoutExtension
            if (baseName.isBlank()) {
                logger.lifecycle("SKIPPED: jars/${jarFile.name} (empty base name)")
                skippedCount++
                continue
            }

            val targetDir = outputRoot.resolve(baseName)
            if (targetDir.exists()) {
                logger.lifecycle("SKIPPED: jars/${jarFile.name} -> decompiled/$baseName/ (already exists)")
                skippedCount++
                continue
            }

            val stagingDir = temporaryDir.resolve(baseName)
            if (stagingDir.exists()) {
                stagingDir.deleteRecursively()
            }
            stagingDir.mkdirs()

            val heap = maxHeapSize.get()
            val threads = threadCount.orNull
            val vfArgs = mutableListOf("--folder", "--log-level=WARN")
            if (threads != null) {
                vfArgs += "--thread-count=$threads"
            }
            vfArgs += jarFile.absolutePath
            vfArgs += stagingDir.absolutePath

            logger.lifecycle(
                "DECOMPILING: jars/${jarFile.name} -> decompiled/$baseName/ (maxHeap=$heap" +
                    (if (threads != null) ", threads=$threads)" else ")")
            )
            val errBuffer = ByteArrayOutputStream()
            val result = execOperations.javaexec {
                executable = javaLauncher.get().executablePath.asFile.absolutePath
                classpath(vineflowerClasspath)
                mainClass.set("org.jetbrains.java.decompiler.main.decompiler.ConsoleDecompiler")
                maxHeapSize = heap
                jvmArgs("-XX:+ExitOnOutOfMemoryError")
                args(vfArgs)
                isIgnoreExitValue = true
                errorOutput = errBuffer
            }

            if (result.exitValue != 0) {
                stagingDir.deleteRecursively()
                val errText = errBuffer.toString(Charsets.UTF_8).trim()
                val detail = if (errText.isNotEmpty()) {
                    errText.lines().takeLast(5).joinToString(" | ")
                } else {
                    "exit code ${result.exitValue} (if OOM, retry with -PdecompileMaxHeap=<size>, e.g. 16g)"
                }
                logger.error("FAILED: jars/${jarFile.name} ($detail)")
                failures += "${jarFile.name}: $detail"
                continue
            }

            try {
                Files.move(stagingDir.toPath(), targetDir.toPath())
            } catch (_: Exception) {
                val copied = stagingDir.copyRecursively(targetDir, overwrite = false)
                stagingDir.deleteRecursively()
                if (!copied) {
                    targetDir.deleteRecursively()
                    val detail = "failed to move decompiled output into ${targetDir.path}"
                    logger.error("FAILED: jars/${jarFile.name} ($detail)")
                    failures += "${jarFile.name}: $detail"
                    continue
                }
            }

            logger.lifecycle("DECOMPILED: jars/${jarFile.name} -> decompiled/$baseName/")
            decompiledCount++
        }

        logger.lifecycle(
            "decompileJars summary: $decompiledCount decompiled, $skippedCount skipped, ${failures.size} failed (${jarFiles.size} total)."
        )

        if (failures.isNotEmpty()) {
            throw GradleException(
                "Failed to decompile ${failures.size} jar(s):\n" + failures.joinToString("\n")
            )
        }
    }
}
