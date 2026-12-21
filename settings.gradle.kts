pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
        maven("https://maven.fabricmc.net/")
        maven("https://maven.kikugie.dev/releases") { name = "KikuGie Releases" }
        maven("https://maven.kikugie.dev/snapshots") { name = "KikuGie Snapshots" }
    }
}

plugins {
    id("dev.kikugie.stonecutter") version "0.9.8"
    // Selects fabric-loom for 26.x and fabric-loom-remap for older Fabric nodes.
    id("dev.kikugie.loom-back-compat") version "0.4.2"
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

stonecutter {
    create(rootProject) {
        // Fabric project paths stay :1.21.11. Forge is a sibling branch.
        versions("1.20.1", "1.21.1", "1.21.4", "1.21.8", "1.21.11", "26.3")
        vcsVersion = "1.21.11"
        branch("forge") {
            versions("1.20.1", "1.21.1", "1.21.4", "1.21.8", "1.21.11")
        }
        branch("neoforge") {
            versions("1.21.1", "1.21.4", "1.21.8", "1.21.11")
        }
    }
}

rootProject.name = "quarkos-capes"

gradle.projectsEvaluated {
    val targetRegex = Regex(":(?:forge:|neoforge:)?\\d+\\.\\d+(?:\\.\\d+)?")
    val targetProjects = rootProject.subprojects
        .filter { it.path.matches(targetRegex) }
        .distinctBy { it.path }
        .toList()
    val buildTasks = targetProjects.mapNotNull { it.tasks.findByName("build") }
    rootProject.tasks.register("buildAll") {
        group = "build"
        description = "Compile, test, and verify every Fabric, Forge, and NeoForge target."
        dependsOn(buildTasks)
    }
    rootProject.tasks.register("exportSmokeMatrix") {
        group = "verification"
        description = "Export tab-separated production smoke metadata for every Stonecutter target."
        notCompatibleWithConfigurationCache("Reads evaluated Stonecutter subproject metadata.")
        outputs.upToDateWhen { false }
        val outPath = rootProject.providers.gradleProperty("smokeMatrixOut")
            .orElse(rootProject.layout.buildDirectory.file("prod-smoke/matrix.tsv").map { it.asFile.absolutePath })
        val rows = targetProjects.map { project ->
            val loader = when {
                project.path.startsWith(":neoforge:") -> "neoforge"
                project.path.startsWith(":forge:") -> "forge"
                else -> "fabric"
            }
            val mc = project.name
            val javaMajor = project.extensions.extraProperties.get("smoke.javaMajor").toString()
            val installer = project.extensions.extraProperties.get("smoke.installer").toString()
            val fabricApi = project.extensions.extraProperties.get("smoke.fabricApi").toString()
            val unobfuscated = project.extensions.extraProperties.get("smoke.unobfuscated").toString()
            listOf(loader, mc, javaMajor, installer, fabricApi, unobfuscated)
        }.sortedWith(
            compareBy<List<String>> { it[0] }
                .thenBy { row ->
                    val parts = row[1].split('.').map { it.toIntOrNull() ?: 0 }
                    parts.getOrElse(0) { 0 } * 1_000_000 + parts.getOrElse(1) { 0 } * 1_000 + parts.getOrElse(2) { 0 }
                }
        ).map { it.joinToString("\t") }
        doLast {
            val header = "loader\tmc\tjava\tinstaller\tfabric_api\tunobfuscated"
            val lines = listOf(header) + rows
            val outFile = java.io.File(outPath.get())
            outFile.parentFile?.mkdirs()
            outFile.writeText(lines.joinToString("\n", postfix = "\n"))
            lines.forEach { println(it) }
        }
    }
    val releaseAll = rootProject.tasks.register("releaseAll") {
        group = "build"
        description = "Build every Fabric, Forge, and NeoForge jar into dist/ with SHA-256 checksums."
        notCompatibleWithConfigurationCache("Copies version jars into dist/.")
    }
    // Fabric ships jar on 26.x and remapJar on the older, intermediary nodes.
    // Forge and NeoForge ship their own jar tasks.
    val jars = targetProjects.mapNotNull { project ->
        project.tasks.findByName("remapJar") ?: project.tasks.findByName("jar")
    }.distinctBy { it.project.path }.toList()
    fun archiveFile(task: org.gradle.api.Task): java.io.File {
        val prop = task.property("archiveFile") as org.gradle.api.file.RegularFileProperty
        return prop.get().asFile
    }
    fun archiveVersion(task: org.gradle.api.Task): String {
        val prop = task.property("archiveVersion") as org.gradle.api.provider.Property<String>
        return prop.get()
    }
    releaseAll.configure {
        dependsOn(jars)
        doLast {
            val dist = rootProject.layout.projectDirectory.dir("dist").asFile
            dist.mkdirs()
            dist.listFiles()?.forEach { if (it.isFile) it.delete() }
            val sums = mutableListOf<String>()
            val seen = mutableSetOf<String>()
            for (jar in jars) {
                val file = archiveFile(jar)
                if (!file.isFile) continue
                val archiveVersion = archiveVersion(jar)
                val minecraft = archiveVersion.substringAfter('+', archiveVersion)
                val loader = when {
                    jar.project.path.startsWith(":neoforge:") -> "neoforge"
                    jar.project.path.startsWith(":forge:") -> "forge"
                    else -> "fabric"
                }
                val name = "quarkos-capes-${archiveVersion.substringBefore('+')}+$loader-$minecraft.jar"
                if (!seen.add(name)) continue
                val dest = dist.resolve(name)
                file.copyTo(dest, overwrite = true)
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                dest.inputStream().use { input ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        digest.update(buffer, 0, read)
                    }
                }
                val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
                sums.add("$hash  $name")
            }
            sums.sort()
            dist.resolve("SHA256SUMS").writeText(sums.joinToString("\n", postfix = "\n"))
            sums.forEach { println("dist/ $it") }
        }
    }
}
