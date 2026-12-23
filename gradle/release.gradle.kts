import java.util.zip.ZipFile
import java.util.Properties

// The rules live in src/test/.../ReleaseServicePolicy.java so the unit test and this check cannot drift.
fun validateReleaseService(value: String, allowLocal: Boolean) {
            val source = rootProject.file("src/test/java/dev/quarkos/capes/release/ReleaseServicePolicy.java")
            val dir = rootProject.layout.buildDirectory.dir("policy-classes").get().asFile
            val classFile = dir.resolve("dev/quarkos/capes/release/ReleaseServicePolicy.class")
            val lockFile = dir.resolve(".compile.lock")
            dir.mkdirs()
            // Parallel nodes share one Gradle JVM: a FileChannel lock alone throws OverlappingFileLockException.
            synchronized("quarkos-capes-policy-compile".intern()) { java.nio.channels.FileChannel.open(
                lockFile.toPath(),
                java.nio.file.StandardOpenOption.CREATE,
                java.nio.file.StandardOpenOption.WRITE
            ).use { channel ->
                channel.lock().use {
                    if (!classFile.isFile || classFile.lastModified() < source.lastModified()) {
                        // Any JDK 21+ javac works (--release 21); Linux CI path first, then configured installs.
                        val homes = mutableListOf("/usr/lib/jvm/java-21-openjdk-amd64")
                        (providers.gradleProperty("org.gradle.java.installations.paths").orNull ?: "")
                            .split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { homes.add(it) }
                        System.getenv("JAVA_HOME")?.let { homes.add(it) }
                        homes.add(System.getProperty("java.home"))
                        val javac = homes.flatMap { listOf(java.io.File(it, "bin/javac"), java.io.File(it, "bin/javac.exe")) }
                            .firstOrNull { it.isFile && it.canExecute() }
                        check(javac != null) { "Java 21 javac is required to check the service URL" }
                        val process = ProcessBuilder(
                            javac.absolutePath, "--release", "21", "-encoding", "UTF-8", "-d", dir.absolutePath, source.absolutePath
                        ).redirectErrorStream(true).start()
                        val log = process.inputStream.bufferedReader().readText()
                        check(process.waitFor() == 0) { "ReleaseServicePolicy did not compile:\n$log" }
                    }
                }
            } }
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

val urlPattern = Regex("""https?://(\[[0-9A-Fa-f:]+\]|[A-Za-z0-9.-]+)(?::\d+)?(?:/[A-Za-z0-9._~:/?#\[\]@!$&'*+,;=%-]*|\b)""")
val nonContactedMetadataUrlPrefix = "https://github.com/QuarkOS/quarkos-capes"

fun normalizeHost(raw: String): String =
    raw.lowercase().removePrefix("[").removeSuffix("]").trimEnd('.')

fun isValidScannedHost(host: String): Boolean =
    host == "localhost" || host.contains(':') || (host.contains('.') && host.all { it.isLetterOrDigit() || it == '.' || it == '-' })

fun documentedPrivacyHosts(privacyDoc: java.io.File): Set<String> {
    check(privacyDoc.isFile) { "Missing privacy disclosure document: ${privacyDoc.absolutePath}" }
    val text = privacyDoc.readText(Charsets.UTF_8)
    val hosts = linkedSetOf<String>()
    for (match in urlPattern.findAll(text)) {
        val url = match.value
        if (url.startsWith(nonContactedMetadataUrlPrefix)) continue
        val host = normalizeHost(match.groupValues[1])
        if (isValidScannedHost(host)) hosts.add(host)
    }
    return hosts
}

fun isAllowedNonContactedUrl(entryName: String, url: String, host: String, localAllowed: Boolean): Boolean {
    if (url.startsWith(nonContactedMetadataUrlPrefix)) return true
    // ClientSettings migrates legacy local default URLs without contacting them.
    if (entryName == "dev/quarkos/capes/client/local/ClientSettings.class" && (host == "127.0.0.1" || host == "localhost")) {
        return true
    }
    // Non-release dev builds include harness probes bound to loopback; release jars exclude client/harness/.
    if (entryName.startsWith("dev/quarkos/capes/client/harness/") && (host == "127.0.0.1" || host == "localhost")) {
        return true
    }
    if (localAllowed && entryName == "quarkos_capes-service.properties" && (host == "127.0.0.1" || host == "localhost" || host == "::1")) {
        return true
    }
    return false
}

fun verifyReleaseArchive(archive: java.io.File, expectedService: String, localAllowed: Boolean,
                          dev: Boolean, banned: List<String>, privacyDoc: java.io.File) {
            val documentedHosts = documentedPrivacyHosts(privacyDoc)
            ZipFile(archive).use { zip ->
                val serviceEntry = zip.getEntry("quarkos_capes-service.properties")
                check(serviceEntry != null) { "Missing service default in ${archive.name}" }
                val properties = Properties()
                zip.getInputStream(serviceEntry).reader(Charsets.UTF_8).use { properties.load(it) }
                val actualService = properties.getProperty("serviceUrl", "")
                check(actualService == expectedService) { "Stale service default in ${archive.name}: $actualService" }
                validateReleaseService(actualService, localAllowed)
                val serviceHost = normalizeHost(java.net.URI.create(actualService).host ?: "")
                check(serviceHost in documentedHosts || isAllowedNonContactedUrl("quarkos_capes-service.properties", actualService, serviceHost, localAllowed)) {
                    "Undocumented service host in ${archive.name} (quarkos_capes-service.properties): $serviceHost (not in docs/PRIVACY.md)"
                }
                for (notice in listOf("NOTICE", "Apache-2.0.txt", "Cloth-Config-LGPL-3.0.md", "GPL-3.0.txt", "OkHttp-PublicSuffix-NOTICE.txt", "MPL-2.0.txt")) {
                    check(zip.getEntry("META-INF/licenses/$notice") != null) { "Missing $notice in ${archive.name}" }
                }
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    val data = zip.getInputStream(entry).use { it.readBytes().toString(Charsets.ISO_8859_1) }
                    check(dev || (banned.none { entry.name.contains(it) || data.contains(it) }
                            && !data.contains("text.quarkos_capes.laby."))) {
                        "Developer catalog found in ${archive.name}: ${entry.name}"
                    }
                    // Scan compiled mod classes and mod resources; skip nested dependency jars, images, and third-party license texts.
                    if (entry.name.endsWith(".jar") || entry.name.endsWith(".png") || entry.name.startsWith("META-INF/licenses/")) {
                        continue
                    }
                    for (match in urlPattern.findAll(data)) {
                        val url = match.value
                        val host = normalizeHost(match.groupValues[1])
                        if (!isValidScannedHost(host)) continue
                        if (isAllowedNonContactedUrl(entry.name, url, host, localAllowed)) continue
                        check(host in documentedHosts) {
                            "Undocumented host '$host' in ${archive.name} (${entry.name}): $url is not disclosed in docs/PRIVACY.md"
                        }
                    }
                }
            }
}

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
    description = "Verify release service default, bundled notices, host parity against docs/PRIVACY.md, and absence of developer catalog code."
    dependsOn(releaseArchives)
    val archives = releaseArchives.map { it.archiveFile }
    val privacyDoc = rootProject.file("docs/PRIVACY.md")
    inputs.files(archives)
    inputs.file(privacyDoc)
    inputs.property("devCatalog", developmentCatalog)
    inputs.property("allowLocalService", allowLocalService)
    inputs.property("serviceUrl", releaseServiceUrl)
    val dev = developmentCatalog
    val localAllowed = allowLocalService
    val expectedService = releaseServiceUrl.get()
    val banned = catalogClasses.toList()
    doLast {
        for (archive in inputs.files.files) {
            if (archive == privacyDoc) continue
            verifyReleaseArchive(archive, expectedService, localAllowed, dev, banned, privacyDoc)
        }
    }
}
tasks.named("build") { dependsOn(verifyReleaseJar) }
