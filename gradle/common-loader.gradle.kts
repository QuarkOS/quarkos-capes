import org.gradle.api.GradleException
import org.gradle.api.tasks.bundling.Jar
import org.gradle.language.jvm.tasks.ProcessResources

// Shared loader build logic for Fabric, Forge, and NeoForge nodes.

fun resolveModVersion(): String {
    val file = rootProject.file("stonecutter.properties.toml")
    if (!file.isFile) {
        throw GradleException("Missing stonecutter.properties.toml at ${file.absolutePath}")
    }
    val pattern = Regex("""^\s*mod\.version\s*=\s*["']([^"']*)["']\s*(?:#.*)?$""")
    for (line in file.readLines()) {
        val trimmed = line.trimStart()
        if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
        if (trimmed.startsWith("[")) break
        val match = pattern.matchEntire(line) ?: continue
        val value = match.groupValues[1].trim()
        if (value.isEmpty()) {
            throw GradleException("mod.version is blank in stonecutter.properties.toml")
        }
        return value
    }
    throw GradleException("Missing mod.version in stonecutter.properties.toml")
}

fun compareSemver(a: String, b: String): Int {
    fun parseParts(version: String): List<Int> =
        version.trim().substringBefore('-').split('.').map { part ->
            part.toIntOrNull()
                ?: throw IllegalArgumentException("Invalid numeric version '$version' (non-numeric part '$part')")
        }
    val partsA = parseParts(a)
    val partsB = parseParts(b)
    val count = maxOf(partsA.size, partsB.size)
    for (i in 0 until count) {
        val va = partsA.getOrElse(i) { 0 }
        val vb = partsB.getOrElse(i) { 0 }
        if (va != vb) return va.compareTo(vb)
    }
    return 0
}

fun isLegacyCapeMixin(minecraftVersion: String): Boolean =
    compareSemver(minecraftVersion, "1.21.11") < 0

val modVersion = resolveModVersion()
val releaseBuild = providers.gradleProperty("release").orNull == "true" ||
    gradle.startParameter.taskNames.any { it.substringAfterLast(':') == "releaseAll" }

fun quarkosUrl(name: String): String {
    val value = providers.gradleProperty("quarkos.$name").orNull?.trim().orEmpty()
    if (value.isEmpty()) {
        throw GradleException("Set quarkos.$name in gradle.properties")
    }
    return value
}

val devFlagsDir = layout.buildDirectory.dir("generated/devflags")
val writeDevFlags = tasks.register("writeDevFlags") {
    val out = devFlagsDir.map { it.file("dev/quarkos/capes/DevFlags.java") }
    outputs.file(out)
    inputs.property("release", releaseBuild)
    doLast {
        val file = out.get().asFile
        file.parentFile.mkdirs()
        val enabled = !releaseBuild
        file.writeText(
            """
            package dev.quarkos.capes;
            public final class DevFlags {
                public static final boolean HARNESS = $enabled;
                public static final boolean CATALOG = $enabled;
                private DevFlags() {}
            }
            """.trimIndent() + "\n"
        )
    }
}

tasks.matching { it.name == "compileJava" }.configureEach {
    dependsOn(writeDevFlags)
}

fun configureMixinFiltering(
    task: ProcessResources,
    minecraftVersion: String,
    javaCompatLevel: String,
    includeCapeKeyMixin: Boolean,
) {
    val legacyCapeMixin = isLegacyCapeMixin(minecraftVersion)
    task.inputs.property("legacyCapeMixin", legacyCapeMixin)
    task.inputs.property("releaseBuild", releaseBuild)
    task.inputs.property("mixinJava", javaCompatLevel)
    task.inputs.property("includeCapeKeyMixin", includeCapeKeyMixin)
    task.filesMatching("quarkos_capes.mixins.json") {
        filter { line ->
            var next = line
            if (legacyCapeMixin) {
                next = next.replace("\"ElytraTextureMixin\"", "\"ElytraTextureMixin121\"")
            }
            if (javaCompatLevel != "JAVA_21") {
                next = next.replace("JAVA_21", javaCompatLevel)
            }
            if (includeCapeKeyMixin) {
                next = next.replace("\"CapePauseButtonMixin\"", "\"CapePauseButtonMixin\", \"CapeKeyMixin\"")
            }
            if (releaseBuild) {
                next = next.replace(", \"ShotCameraMixin\", \"ShotSkinMixin\"", "")
            }
            next
        }
    }
}

tasks.withType<Jar>().configureEach {
    inputs.property("releaseBuild", releaseBuild)
    if (releaseBuild) {
        exclude("dev/quarkos/capes/client/harness/**")
        exclude("dev/quarkos/capes/client/net/LabyCatalog.class")
        exclude("dev/quarkos/capes/client/net/LabyCatalog\$*.class")
        exclude("dev/quarkos/capes/client/net/LabyBrowse.class")
        exclude("dev/quarkos/capes/client/net/LabyBrowse\$*.class")
        exclude("dev/quarkos/capes/client/render/LabyWear.class")
        exclude("dev/quarkos/capes/client/mixin/ShotCameraMixin.class")
        exclude("dev/quarkos/capes/client/mixin/ShotSkinMixin.class")
    }
}

extra["modVersion"] = modVersion
extra["releaseBuild"] = releaseBuild
extra["quarkosUrl"] = ::quarkosUrl
extra["compareSemver"] = ::compareSemver
extra["isLegacyCapeMixin"] = ::isLegacyCapeMixin
extra["devFlagsDir"] = devFlagsDir
extra["writeDevFlags"] = writeDevFlags
extra["configureMixinFiltering"] = ::configureMixinFiltering
