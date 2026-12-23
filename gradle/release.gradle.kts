import java.util.Properties

// The rules live in src/test/.../ReleaseServicePolicy.java and ReleaseArchivePolicy.java
// so the unit tests and this check cannot drift.
fun compileReleasePolicies(): java.io.File {
    val sources = listOf(
        rootProject.file("src/test/java/dev/quarkos/capes/release/ReleaseServicePolicy.java"),
        rootProject.file("src/test/java/dev/quarkos/capes/release/ReleaseArchivePolicy.java")
    )
    val dir = rootProject.layout.buildDirectory.dir("policy-classes").get().asFile
    val classFiles = listOf(
        dir.resolve("dev/quarkos/capes/release/ReleaseServicePolicy.class"),
        dir.resolve("dev/quarkos/capes/release/ReleaseArchivePolicy.class")
    )
    val lockFile = dir.resolve(".compile.lock")
    dir.mkdirs()
    // Parallel nodes share one Gradle JVM: a FileChannel lock alone throws OverlappingFileLockException.
    synchronized("quarkos-capes-policy-compile".intern()) { java.nio.channels.FileChannel.open(
        lockFile.toPath(),
        java.nio.file.StandardOpenOption.CREATE,
        java.nio.file.StandardOpenOption.WRITE
    ).use { channel ->
        channel.lock().use {
            val newestSource = sources.maxOf { it.lastModified() }
            if (classFiles.any { !it.isFile || it.lastModified() < newestSource }) {
                // Any JDK 21+ javac works (--release 21); Linux CI path first, then configured installs.
                val homes = mutableListOf("/usr/lib/jvm/java-21-openjdk-amd64")
                (providers.gradleProperty("org.gradle.java.installations.paths").orNull ?: "")
                    .split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { homes.add(it) }
                System.getenv("JAVA_HOME")?.let { homes.add(it) }
                homes.add(System.getProperty("java.home"))
                val javac = homes.flatMap { listOf(java.io.File(it, "bin/javac"), java.io.File(it, "bin/javac.exe")) }
                    .firstOrNull { it.isFile && it.canExecute() }
                check(javac != null) { "Java 21 javac is required to check the release policy" }
                val command = mutableListOf(
                    javac.absolutePath, "--release", "21", "-encoding", "UTF-8", "-d", dir.absolutePath
                )
                sources.forEach { command.add(it.absolutePath) }
                val process = ProcessBuilder(command).redirectErrorStream(true).start()
                val log = process.inputStream.bufferedReader().readText()
                check(process.waitFor() == 0) { "Release policies did not compile:\n$log" }
            }
        }
    } }
    return dir
}

fun validateReleaseService(value: String, allowLocal: Boolean) {
    val dir = compileReleasePolicies()
    val loader = java.net.URLClassLoader(arrayOf(dir.toURI().toURL()), null as ClassLoader?)
    try {
        val method = loader.loadClass("dev.quarkos.capes.release.ReleaseServicePolicy")
            .getMethod("validate", String::class.java, java.lang.Boolean.TYPE)
        method.invoke(null, value, allowLocal)
    } catch (failure: java.lang.reflect.InvocationTargetException) {
        val cause = failure.targetException
        throw IllegalStateException(cause.message ?: "service URL rejected", cause)
    } finally {
        loader.close()
    }
}

fun verifyReleaseArchive(archive: java.io.File, expectedService: String, localAllowed: Boolean,
                          releaseBuild: Boolean, dev: Boolean, banned: List<String>) {
    val dir = compileReleasePolicies()
    val loader = java.net.URLClassLoader(arrayOf(dir.toURI().toURL()), null as ClassLoader?)
    try {
        val method = loader.loadClass("dev.quarkos.capes.release.ReleaseArchivePolicy")
            .getMethod(
                "verify",
                java.io.File::class.java,
                String::class.java,
                java.lang.Boolean.TYPE,
                java.lang.Boolean.TYPE,
                java.lang.Boolean.TYPE,
                java.util.List::class.java
            )
        method.invoke(null, archive, expectedService, localAllowed, releaseBuild, dev, banned)
    } catch (failure: java.lang.reflect.InvocationTargetException) {
        val cause = failure.targetException
        throw IllegalStateException(cause.message ?: "release archive rejected", cause)
    } finally {
        loader.close()
    }
}

val releaseMode = providers.gradleProperty("release").orNull == "true" ||
    gradle.startParameter.taskNames.any { it.substringAfterLast(':') == "releaseAll" }

// -PserviceUrl overrides the gradle.properties block. The block is the value Emilio replaces.
val releaseServiceUrl = providers.gradleProperty("serviceUrl")
    .orElse(providers.gradleProperty("quarkos.serviceUrl"))
    .orElse("http://127.0.0.1:8787")
    .map { it.trim() }
val allowLocalService = providers.gradleProperty("allowLocalService").orNull == "true"
val serviceResources = layout.buildDirectory.dir("generated/release-service")
val writeServiceDefault = tasks.register("writeServiceDefault") {
    inputs.property("serviceUrl", releaseServiceUrl)
    outputs.dir(serviceResources)
    val url = releaseServiceUrl
    val destination = serviceResources
    doLast {
        validateReleaseService(url.get(), true)
        val file = destination.get().file("quarkos_capes-service.properties").asFile
        file.parentFile.mkdirs()
        val properties = Properties().apply { setProperty("serviceUrl", url.get()) }
        file.writer(Charsets.UTF_8).use { properties.store(it, "Built with -PserviceUrl") }
    }
}

// Applied by every loader node. The release assertion scans archive names AND bytecode/resources.
val developmentCatalog = providers.gradleProperty("devCatalog").orNull == "true"
val catalogClasses = listOf("LabyCatalog", "LabyBrowse", "LabyWear", "LabyCompare", "ClientHarness\$LabyFrame")
tasks.withType<Jar>().configureEach {
    if (!developmentCatalog) catalogClasses.forEach { exclude("**/$it.class", "**/$it\$*.class") }
}
tasks.withType<ProcessResources>().configureEach {
    from(writeServiceDefault)
    inputs.property("devCatalog", developmentCatalog)
    if (!developmentCatalog) filesMatching("assets/quarkos_capes/lang/*.json") {
        filter { line -> if (line.contains("\"text.quarkos_capes.laby.")) "" else line }
    }
}
val releaseArchives = tasks.withType<org.gradle.api.tasks.bundling.AbstractArchiveTask>().matching { it.name == "jar" || it.name == "remapJar" }
val verifyReleaseJar = tasks.register("verifyReleaseJar") {
    group = "verification"
    description = "Verify release mode, service default, bundled notices, and absence of harness/automation/developer catalog code."
    dependsOn(releaseArchives)
    val archives = releaseArchives.map { it.archiveFile }
    inputs.files(archives)
    inputs.property("releaseBuild", releaseMode)
    inputs.property("devCatalog", developmentCatalog)
    inputs.property("allowLocalService", allowLocalService)
    inputs.property("serviceUrl", releaseServiceUrl)
    val isRelease = releaseMode
    val dev = developmentCatalog
    val localAllowed = allowLocalService
    val expectedService = releaseServiceUrl.get()
    val banned = catalogClasses.toList()
    doLast {
        check(isRelease) { "verifyReleaseJar requires a release build (-Prelease=true or releaseAll)" }
        for (archive in inputs.files.files) {
            verifyReleaseArchive(archive, expectedService, localAllowed, isRelease, dev, banned)
        }
    }
}
if (releaseMode) {
    tasks.named("build") { dependsOn(verifyReleaseJar) }
}
