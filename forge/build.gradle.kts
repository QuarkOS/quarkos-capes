import org.objectweb.asm.AnnotationVisitor
import org.objectweb.asm.ClassReader
import org.objectweb.asm.Type
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.commons.ClassRemapper
import org.objectweb.asm.commons.Remapper
import java.net.URI
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.util.zip.ZipFile

/**
 * Forge nodes for 1.20.1 (47.4.29), 1.21.1 (52.1.20), 1.21.4 (54.1.22),
 * 1.21.8 (58.1.26), and 1.21.11 (61.2.4).
 * Dev compiles official names. The 1.20.1 jar rewrites method and field calls to SRG.
 * Mixin targets stay official: the Forge installer loads Minecraft under official names.
 * Every node compiles the chiseled tree, not the Fabric checkout in src/.
 * Cloth Config Forge exists for 1.20.1 and 1.21.1. Later nodes draw the screen themselves.
 */

// Official names -> SRG. Invokes name the compile-time type, so the lookup walks that
// type's parents until it finds the declaration. Class names stay official.
private val forge1201Methods = HashMap<String, String>(120_000)
private val forge1201Fields = HashMap<String, String>(80_000)
private val forge1201Parents = HashMap<String, List<String>>(20_000)

private val forge1201DescriptorClass = Regex("L([^;]+);")
private val forge1201LinePrefix = Regex("^\\d+:\\d+:")

private fun proguardTypeToDescriptor(javaType: String): String {
    var arrayDims = 0
    var base = javaType
    while (base.endsWith("[]")) {
        arrayDims++
        base = base.substring(0, base.length - 2)
    }
    val primitive = when (base) {
        "void" -> "V"
        "boolean" -> "Z"
        "byte" -> "B"
        "char" -> "C"
        "short" -> "S"
        "int" -> "I"
        "long" -> "J"
        "float" -> "F"
        "double" -> "D"
        else -> "L${base.replace('.', '/')};"
    }
    return if (arrayDims == 0) primitive else "[".repeat(arrayDims) + primitive
}

private fun remapDescriptor(descriptor: String, classMap: Map<String, String>): String {
    return forge1201DescriptorClass.replace(descriptor) { match ->
        val cls = match.groupValues[1]
        "L${classMap[cls] ?: cls};"
    }
}

private fun generateForge1201SrgFile(mcpConfigZip: File, clientMappingsFile: File, outputFile: File) {
    val officialToObfClass = HashMap<String, String>(16_384)
    val obfToOfficialClass = HashMap<String, String>(16_384)

    // Pass 1: build official <-> obfuscated class map from Mojang ProGuard client mappings.
    clientMappingsFile.forEachLine(Charsets.UTF_8) { rawLine ->
        if (rawLine.isEmpty() || rawLine.startsWith("#") || rawLine.startsWith(" ")) return@forEachLine
        val arrow = rawLine.indexOf(" -> ")
        if (arrow < 0 || !rawLine.endsWith(":")) return@forEachLine
        val official = rawLine.substring(0, arrow).replace('.', '/')
        val obf = rawLine.substring(arrow + 4, rawLine.length - 1).replace('.', '/')
        officialToObfClass[official] = obf
        obfToOfficialClass[obf] = official
    }

    // Pass 2: build obfuscated -> official field and method tables.
    val obfFields = HashMap<String, String>(65_536)
    val obfMethods = HashMap<String, Pair<String, String>>(131_072)
    var currentObfClass: String? = null
    clientMappingsFile.forEachLine(Charsets.UTF_8) { rawLine ->
        if (rawLine.isEmpty() || rawLine.startsWith("#")) return@forEachLine
        if (!rawLine.startsWith(" ")) {
            val arrow = rawLine.indexOf(" -> ")
            currentObfClass = if (arrow >= 0 && rawLine.endsWith(":")) {
                rawLine.substring(arrow + 4, rawLine.length - 1).replace('.', '/')
            } else {
                null
            }
            return@forEachLine
        }
        val ownerObf = currentObfClass ?: return@forEachLine
        val trimmed = rawLine.trim()
        val arrow = trimmed.indexOf(" -> ")
        if (arrow < 0) return@forEachLine
        val left = trimmed.substring(0, arrow)
        val obfName = trimmed.substring(arrow + 4)
        val openParen = left.indexOf('(')
        if (openParen >= 0) {
            val closeParen = left.lastIndexOf(')')
            val prefix = forge1201LinePrefix.replaceFirst(left.substring(0, openParen), "")
            val space = prefix.indexOf(' ')
            val returnType = prefix.substring(0, space)
            val officialName = prefix.substring(space + 1)
            val paramsStr = left.substring(openParen + 1, closeParen)
            val officialDesc = buildString {
                append('(')
                if (paramsStr.isNotEmpty()) {
                    for (param in paramsStr.split(',')) {
                        append(proguardTypeToDescriptor(param))
                    }
                }
                append(')')
                append(proguardTypeToDescriptor(returnType))
            }
            val obfDesc = remapDescriptor(officialDesc, officialToObfClass)
            obfMethods["$ownerObf.$obfName$obfDesc"] = officialName to officialDesc
        } else {
            val space = left.indexOf(' ')
            if (space >= 0) {
                val officialName = left.substring(space + 1)
                obfFields["$ownerObf.$obfName"] = officialName
            }
        }
    }

    // Pass 3: join with MCPConfig config/joined.tsrg (obf -> srg) and emit official -> srg SRG lines.
    outputFile.parentFile.mkdirs()
    ZipFile(mcpConfigZip).use { zip ->
        val joinedEntry = zip.getEntry("config/joined.tsrg")
            ?: throw GradleException("config/joined.tsrg not found in ${mcpConfigZip.name}")
        outputFile.bufferedWriter(Charsets.UTF_8).use { writer ->
            var curObf: String? = null
            var curOfficial: String? = null
            zip.getInputStream(joinedEntry).bufferedReader(Charsets.UTF_8).forEachLine { line ->
                if (line.isEmpty() || line.startsWith("tsrg2 ") || line.startsWith("\t\t")) return@forEachLine
                if (!line.startsWith("\t")) {
                    val obfClass = line.substringBefore(' ')
                    curObf = obfClass
                    curOfficial = obfToOfficialClass[obfClass]
                    return@forEachLine
                }
                val ownerObf = curObf ?: return@forEachLine
                val ownerOfficial = curOfficial ?: return@forEachLine
                val parts = line.substring(1).split(' ')
                when (parts.size) {
                    3 -> {
                        val obfField = parts[0]
                        val srgField = parts[1]
                        val officialField = obfFields["$ownerObf.$obfField"] ?: obfField
                        writer.write("FD: $ownerOfficial/$officialField $ownerOfficial/$srgField\n")
                    }
                    4 -> {
                        val obfMethod = parts[0]
                        val obfDesc = parts[1]
                        val srgMethod = parts[2]
                        val mapped = obfMethods["$ownerObf.$obfMethod$obfDesc"]
                        val officialMethod = mapped?.first ?: obfMethod
                        val officialDesc = mapped?.second ?: remapDescriptor(obfDesc, obfToOfficialClass)
                        writer.write("MD: $ownerOfficial/$officialMethod $officialDesc $ownerOfficial/$srgMethod $officialDesc\n")
                    }
                }
            }
        }
    }
}

private fun forge1201Load(srg: File, classpathJars: Collection<File>) {
    forge1201Methods.clear()
    forge1201Fields.clear()
    forge1201Parents.clear()
    if (!srg.isFile) {
        throw GradleException("Generated Forge 1.20.1 SRG mapping file not found: ${srg.absolutePath}")
    }
    srg.forEachLine { line ->
        when {
            line.startsWith("MD: ") -> {
                val parts = line.split(' ')
                val slash = parts[1].lastIndexOf('/')
                val srgSlash = parts[3].lastIndexOf('/')
                val owner = parts[1].substring(0, slash)
                val name = parts[1].substring(slash + 1)
                forge1201Methods["$owner.$name${parts[2]}"] = parts[3].substring(srgSlash + 1)
            }
            line.startsWith("FD: ") -> {
                val parts = line.split(' ')
                val slash = parts[1].lastIndexOf('/')
                val srgSlash = parts[2].lastIndexOf('/')
                val owner = parts[1].substring(0, slash)
                val name = parts[1].substring(slash + 1)
                forge1201Fields["$owner.$name"] = parts[2].substring(srgSlash + 1)
            }
        }
    }
    for (entryFile in classpathJars) {
        if (entryFile.isFile && entryFile.name.endsWith(".jar")) {
            ZipFile(entryFile).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (!entry.isDirectory && entry.name.endsWith(".class") &&
                        !entry.name.startsWith("META-INF/") && !entry.name.endsWith("module-info.class")) {
                        zip.getInputStream(entry).use { recordForge1201Parents(it.readBytes()) }
                    }
                }
            }
        } else if (entryFile.isDirectory) {
            entryFile.walkTopDown()
                .filter { it.isFile && it.name.endsWith(".class") && !it.name.endsWith("module-info.class") }
                .forEach { classFile -> recordForge1201Parents(classFile.readBytes()) }
        }
    }
}

private fun recordForge1201Parents(bytes: ByteArray) {
    val reader = ClassReader(bytes)
    forge1201Parents[reader.className] = listOfNotNull(reader.superName) + reader.interfaces.toList()
}

private fun forge1201Walk(owner: String): Sequence<String> = sequence {
    val seen = HashSet<String>()
    val queue = ArrayDeque<String>()
    queue.add(owner)
    while (queue.isNotEmpty()) {
        val type = queue.removeFirst()
        if (!seen.add(type)) continue
        yield(type)
        forge1201Parents[type]?.let { queue.addAll(it) }
    }
}

private fun forge1201Method(owner: String, name: String, descriptor: String): String {
    for (type in forge1201Walk(owner)) {
        forge1201Methods["$type.$name$descriptor"]?.let { return it }
    }
    return name
}

private fun forge1201Field(owner: String, name: String): String {
    for (type in forge1201Walk(owner)) {
        forge1201Fields["$type.$name"]?.let { return it }
    }
    return name
}

private val srgLeftovers = linkedSetOf<String>()

private fun rewriteForge1201MixinTargets(jar: File, srgFile: File, classpathJars: Collection<File>) {
    srgLeftovers.clear()
    forge1201Load(srgFile, classpathJars)
    // A screen or widget can inherit its Minecraft methods through a shared mod class.
    ZipFile(jar).use { zip ->
        zip.entries().asSequence().filter { it.name.startsWith("dev/quarkos/capes/") && it.name.endsWith(".class") }.forEach { entry ->
            zip.getInputStream(entry).use { recordForge1201Parents(it.readBytes()) }
        }
    }
    val temp = File(jar.parentFile, jar.name + ".srg")
    ZipInputStream(jar.inputStream()).use { input ->
        ZipOutputStream(temp.outputStream()).use { output ->
            var entry = input.nextEntry
            while (entry != null) {
                val data = input.readBytes()
                val next = when {
                    entry.name.startsWith("dev/quarkos/capes/") && entry.name.endsWith(".class") ->
                        rewriteQuarkosClass(entry.name, data)
                    entry.name == "META-INF/accesstransformer.cfg" -> String(data, Charsets.UTF_8)
                        .replace(" onCreate()V", " m_100972_()V")
                        .replace(" addRenderableWidget(", " m_142416_(")
                        .toByteArray(Charsets.UTF_8)
                    else -> data
                }
                val copy = ZipEntry(entry.name)
                copy.time = entry.time
                output.putNextEntry(copy)
                if (!entry.isDirectory) output.write(next)
                output.closeEntry()
                entry = input.nextEntry
            }
        }
    }
    if (!temp.renameTo(jar)) {
        temp.copyTo(jar, overwrite = true)
        temp.delete()
    }
    if (srgLeftovers.isNotEmpty()) {
        throw GradleException(
            "Forge 1.20.1 jar still calls official Minecraft names:\n" + srgLeftovers.joinToString("\n")
        )
    }
}

private fun forge1201Override(superName: String, interfaces: List<String>, name: String, descriptor: String): String {
    val fromSuper = forge1201Method(superName, name, descriptor)
    if (fromSuper != name) return fromSuper
    for (iface in interfaces) {
        val fromIface = forge1201Method(iface, name, descriptor)
        if (fromIface != name) return fromIface
    }
    return name
}

private fun rewriteQuarkosClass(name: String, bytes: ByteArray): ByteArray {
    val internal = name.removeSuffix(".class")
    var superName = "java/lang/Object"
    val interfaces = ArrayList<String>()
    val methods = ArrayList<Pair<String, String>>()
    ClassReader(bytes).accept(object : ClassVisitor(Opcodes.ASM9) {
        override fun visit(
            version: Int, access: Int, className: String, signature: String?,
            superInternal: String?, ifaces: Array<out String>?
        ) {
            if (superInternal != null) superName = superInternal
            if (ifaces != null) interfaces.addAll(ifaces)
        }

        override fun visitMethod(
            access: Int, methodName: String?, descriptor: String?, signature: String?, exceptions: Array<out String>?
        ): MethodVisitor? {
            if (methodName != null && descriptor != null && !methodName.startsWith("<")) {
                methods.add(methodName to descriptor)
            }
            return null
        }
    }, ClassReader.SKIP_CODE or ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
    val overrides = HashMap<String, String>()
    for ((methodName, descriptor) in methods) {
        val mapped = forge1201Override(superName, interfaces, methodName, descriptor)
        if (mapped != methodName) overrides["$methodName$descriptor"] = mapped
    }
    val remapper = object : Remapper() {
        override fun mapMethodName(owner: String, methodName: String, descriptor: String): String {
            if (owner == internal) overrides["$methodName$descriptor"]?.let { return it }
            return forge1201Method(owner, methodName, descriptor)
        }

        override fun mapFieldName(owner: String, fieldName: String, descriptor: String): String {
            return forge1201Field(owner, fieldName)
        }
    }
    val reader = ClassReader(bytes)
    val writer = ClassWriter(0)
    reader.accept(ClassRemapper(writer, remapper), 0)
    val remapped = writer.toByteArray()
    val finished = if (name.contains("/mixin/")) rewriteMixinAnnotations(remapped) else remapped
    ClassReader(finished).accept(object : ClassVisitor(Opcodes.ASM9) {
        override fun visitMethod(
            access: Int, methodName: String?, descriptor: String?, signature: String?, exceptions: Array<out String>?
        ): MethodVisitor {
            return object : MethodVisitor(Opcodes.ASM9) {
                override fun visitMethodInsn(
                    opcode: Int, owner: String, called: String, desc: String, isInterface: Boolean
                ) {
                    noteOfficial(name, owner, called, desc)
                }

                override fun visitFieldInsn(opcode: Int, owner: String, field: String, desc: String) {
                    noteOfficial(name, owner, field, desc)
                }
            }
        }
    }, 0)
    return finished
}

private fun noteOfficial(from: String, owner: String, member: String, descriptor: String) {
    if (member.startsWith("m_") || member.startsWith("f_") || member.startsWith("<")) return
    if (!owner.startsWith("net/minecraft/") && !owner.startsWith("com/mojang/blaze3d/") && !owner.startsWith("com/mojang/math/")) {
        return
    }
    val expected = if (descriptor.startsWith("(")) forge1201Method(owner, member, descriptor) else forge1201Field(owner, member)
    if (expected != member) srgLeftovers.add("$from -> $owner.$member$descriptor (srg $expected)")
}

/** Mixin annotations name the runtime method. Forge 1.20.1's installer jar is SRG and loads no refmap. */
private fun rewriteMixinAnnotations(bytes: ByteArray): ByteArray {
    val targets = ArrayList<String>()
    ClassReader(bytes).accept(object : ClassVisitor(Opcodes.ASM9) {
        override fun visitAnnotation(descriptor: String?, visible: Boolean): AnnotationVisitor? {
            if (descriptor != "Lorg/spongepowered/asm/mixin/Mixin;") return null
            return object : AnnotationVisitor(Opcodes.ASM9) {
                override fun visit(name: String?, value: Any?) {
                    if (value is Type) targets.add(value.internalName)
                }

                override fun visitArray(name: String?): AnnotationVisitor {
                    return object : AnnotationVisitor(Opcodes.ASM9) {
                        override fun visit(elementName: String?, value: Any?) {
                            when (value) {
                                is Type -> targets.add(value.internalName)
                                is String -> if (value.contains('/')) targets.add(value)
                            }
                        }
                    }
                }
            }
        }
    }, ClassReader.SKIP_CODE)
    val reader = ClassReader(bytes)
    val writer = ClassWriter(0)
    reader.accept(object : ClassVisitor(Opcodes.ASM9, writer) {
        override fun visitAnnotation(descriptor: String?, visible: Boolean): AnnotationVisitor? {
            val visitor = super.visitAnnotation(descriptor, visible)
            return if (descriptor == "Lorg/spongepowered/asm/mixin/Mixin;") visitor else rewriteAnnotation(visitor, targets)
        }

        override fun visitMethod(
            access: Int, name: String?, descriptor: String?, signature: String?, exceptions: Array<out String>?
        ): MethodVisitor {
            val method = super.visitMethod(access, name, descriptor, signature, exceptions)
            return object : MethodVisitor(Opcodes.ASM9, method) {
                override fun visitAnnotation(descriptor: String?, visible: Boolean): AnnotationVisitor? {
                    return rewriteAnnotation(super.visitAnnotation(descriptor, visible), targets)
                }
            }
        }
    }, 0)
    return writer.toByteArray()
}

private fun rewriteAnnotation(visitor: AnnotationVisitor?, targets: List<String>): AnnotationVisitor? {
    if (visitor == null) return null
    return object : AnnotationVisitor(Opcodes.ASM9, visitor) {
        override fun visit(name: String?, value: Any?) {
            super.visit(name, if (value is String) forge1201AnnotationValue(value, targets) else value)
        }

        override fun visitAnnotation(name: String?, descriptor: String?): AnnotationVisitor? {
            return rewriteAnnotation(super.visitAnnotation(name, descriptor), targets)
        }

        override fun visitArray(name: String?): AnnotationVisitor? {
            return rewriteAnnotation(super.visitArray(name), targets)
        }
    }
}

private val forge1201Member = Regex("^L([^;]+);([^(:]+)\\((.*)\\)(.*)$")
private val forge1201FieldRef = Regex("^L([^;]+);([^:]+):(.*)$")
private val forge1201Named = Regex("^([^(/\\s]+)\\((.*)\\)(.*)$")
private val forge1201Simple = Regex("^[A-Za-z_][A-Za-z0-9_]*$")

private fun forge1201AnnotationValue(value: String, targets: List<String>): String {
    forge1201Member.matchEntire(value)?.let { match ->
        val owner = match.groupValues[1]
        val name = match.groupValues[2]
        val descriptor = "(${match.groupValues[3]})${match.groupValues[4]}"
        val mapped = forge1201Method(owner, name, descriptor)
        if (owner.startsWith("net/minecraft/") && mapped == name) {
            throw GradleException("Forge 1.20.1 mixin target has no SRG name: $value")
        }
        return if (mapped == name) value else "L$owner;$mapped$descriptor"
    }
    forge1201FieldRef.matchEntire(value)?.let { match ->
        val owner = match.groupValues[1]
        val name = match.groupValues[2]
        val mapped = forge1201Field(owner, name)
        if (owner.startsWith("net/minecraft/") && mapped == name) {
            throw GradleException("Forge 1.20.1 mixin field has no SRG name: $value")
        }
        return if (mapped == name) value else "L$owner;$mapped:${match.groupValues[3]}"
    }
    forge1201Named.matchEntire(value)?.let { match ->
        if (targets.isEmpty()) return value
        val name = match.groupValues[1]
        val descriptor = "(${match.groupValues[2]})${match.groupValues[3]}"
        val mapped = targets.map { forge1201Method(it, name, descriptor) }.toSet()
        if (mapped.size != 1) {
            throw GradleException("Forge 1.20.1 mixin $value on $targets maps to $mapped")
        }
        val srg = mapped.first()
        if (srg == name && targets.any { it.startsWith("net/minecraft/") }) {
            throw GradleException("Forge 1.20.1 mixin target has no SRG name: $value on $targets")
        }
        return if (srg == name) value else "$srg$descriptor"
    }
    if (!forge1201Simple.matches(value) || targets.isEmpty()) return value
    val methods = targets.flatMap { forge1201Names(it, value) }.toSet()
    if (methods.size > 1) {
        throw GradleException("Forge 1.20.1 mixin name $value on $targets is ambiguous: $methods")
    }
    if (methods.size == 1) return methods.first()
    val fields = targets.map { forge1201Field(it, value) }.filter { it != value }.toSet()
    if (fields.size == 1) return fields.first()
    return value
}

private fun forge1201Names(owner: String, name: String): Set<String> {
    val out = LinkedHashSet<String>()
    for (type in forge1201Walk(owner)) {
        val prefix = "$type.$name("
        for ((key, srg) in forge1201Methods) {
            if (key.startsWith(prefix)) out.add(srg)
        }
    }
    return out
}

buildscript {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        maven("https://maven.minecraftforge.net/")
        maven("https://maven.fabricmc.net/")
    }
    dependencies {
        classpath("net.minecraftforge.gradle:net.minecraftforge.gradle.gradle.plugin:7.0.40")
    }
}

data class EmbeddedJar(val group: String, val artifact: String, val version: String, val range: String, val fileName: String)

data class ForgeNode(
    val forgeCoordinate: String,
    val forgeDep: String,
    val packMeta: String,
    val cloth: String?,
)

val modVersion = "1.0.0"
val releaseBuild = providers.gradleProperty("release").orNull == "true" ||
    gradle.startParameter.taskNames.any { it.substringAfterLast(':') == "releaseAll" }

fun quarkosUrl(name: String): String {
    val value = providers.gradleProperty("quarkos.$name").orNull?.trim().orEmpty()
    if (value.isEmpty()) {
        throw GradleException("Set quarkos.$name in gradle.properties")
    }
    return value
}

fun clothRange(version: String): String {
    val parts = version.split('.')
    return "[$version,${parts[0]}.${parts[1].toInt() + 1})"
}

fun legacyPack(format: Int): String = """
{
  "pack": {
    "description": "Quark's Capes",
    "pack_format": $format
  }
}
""".trimIndent() + "\n"

fun modernPack(major: Int, minor: Int): String = """
{
  "pack": {
    "description": "Quark's Capes",
    "pack_format": $major,
    "supported_formats": [64, 94],
    "min_format": [64, 0],
    "max_format": [94, 1]
  }
}
""".trimIndent() + "\n"

val minecraftVersion = project.name
val forgeNode = when (minecraftVersion) {
    "1.20.1" -> ForgeNode("1.20.1-47.4.29", "47.4.29", legacyPack(15), "11.1.136")
    "1.21.1" -> ForgeNode("1.21.1-52.1.20", "52.1.20", legacyPack(34), "15.0.140")
    "1.21.4" -> ForgeNode("1.21.4-54.1.22", "54.1.22", legacyPack(46), null)
    "1.21.8" -> ForgeNode("1.21.8-58.1.26", "58.1.26", legacyPack(64), null)
    "1.21.11" -> ForgeNode("1.21.11-61.2.4", "61.2.4", modernPack(75, 0), null)
    else -> null
}

if (forgeNode == null) {
    tasks.configureEach {
        if (name != "build") {
            enabled = false
        }
    }
    tasks.named("build") {
        group = "build"
        description = "This Forge node has no Minecraft Forge build."
        notCompatibleWithConfigurationCache("Refuses a Forge jar for an unmapped Minecraft version.")
        setDependsOn(emptyList<Any>())
        enabled = true
        val reason = "No Forge coordinate is configured for Minecraft $minecraftVersion."
        doFirst {
            throw GradleException(reason)
        }
    }
} else {
    val node = forgeNode
    apply(plugin = "java")
    apply(plugin = "net.minecraftforge.gradle")

    version = "$modVersion+$minecraftVersion"
    base.archivesName.set("quarkos_capes-forge")

    java {
        toolchain {
            languageVersion.set(JavaLanguageVersion.of(21))
        }
    }

    val minecraftExt = extensions.getByName("minecraft")
    val fg = extensions.getByName("fg")
    val forgeMinecraft = minecraftExt as net.minecraftforge.gradle.MinecraftExtensionForProject
    forgeMinecraft.mappings("official", minecraftVersion)
    val accessTransformer = rootProject.file("src/main/resources/META-INF/accesstransformer.cfg")
    forgeMinecraft.accessTransformers.from(accessTransformer)
    val runs = (minecraftExt as groovy.lang.GroovyObject).getProperty("runs")
        as org.gradle.api.NamedDomainObjectContainer<net.minecraftforge.gradle.SlimeLauncherOptions>
    val runDir = rootProject.layout.projectDirectory.dir("run/forge/$minecraftVersion")
    runs.configureEach {
        workingDir.set(runDir)
        systemProperty("forge.logging.console.level", "info")
        args("--mixin.config=quarkos_capes.mixins.json")
    }
    val sourceSets = extensions.getByType(org.gradle.api.tasks.SourceSetContainer::class.java)
    val mainSource = sourceSets.named("main")
    val chiseledMain = layout.buildDirectory.dir("generated/stonecutter/main")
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
    gradle.projectsEvaluated {
        val main = mainSource.get()
        main.java.setSrcDirs(listOf(chiseledMain.get().dir("java").asFile, devFlagsDir.get().asFile))
        main.resources.setSrcDirs(listOf(chiseledMain.get().dir("resources").asFile))
        main.output.setResourcesDir(main.java.destinationDirectory)
    }
    tasks.named("compileJava") {
        dependsOn("stonecutterGenerate")
        dependsOn(writeDevFlags)
    }
    tasks.named("processResources") { dependsOn("stonecutterGenerate") }
    runs.register("client") {
        mods {
            register("quarkos_capes") {
                source(mainSource.get())
            }
        }
    }

    repositories {
        forgeMinecraft.mavenizer(this)
        maven((fg as net.minecraftforge.gradle.ForgeGradleExtension).forgeMaven)
        maven((fg as net.minecraftforge.gradle.ForgeGradleExtension).minecraftLibsMaven)
        maven("https://maven.minecraftforge.net/")
        maven("https://maven.shedaniel.me/") { name = "Shedaniel" }
        mavenCentral()
    }

    val jarjarDir = layout.buildDirectory.dir("generated/jarjar")
    val embedJars = configurations.create("embedJars") {
        isCanBeResolved = true
        isCanBeConsumed = false
        isTransitive = false
    }
    fun embed(notation: String) {
        val dependency = dependencies.create(notation) as org.gradle.api.artifacts.ModuleDependency
        dependency.isTransitive = false
        dependencies.add("implementation", dependency)
        dependencies.add("embedJars", dependency.copy())
    }
    embed("com.squareup.okhttp3:okhttp:3.14.9")
    embed("com.squareup.okio:okio:1.17.5")
    val clothVersion = node.cloth
    if (clothVersion != null) {
        embed("me.shedaniel.cloth:cloth-config-forge:$clothVersion")
    }
    val mixinExtrasVersion = if (minecraftVersion == "1.20.1" || minecraftVersion == "1.21.1") "0.5.0" else null
    if (mixinExtrasVersion != null) {
        embed("io.github.llamalad7:mixinextras-forge:$mixinExtrasVersion")
    }
    val embeddedJars = buildList {
        add(EmbeddedJar("com.squareup.okhttp3", "okhttp", "3.14.9", "[3.14.9,3.15)", "okhttp-3.14.9.jar"))
        add(EmbeddedJar("com.squareup.okio", "okio", "1.17.5", "[1.17.5,1.18)", "okio-1.17.5.jar"))
        if (clothVersion != null) {
            add(EmbeddedJar("me.shedaniel.cloth", "cloth-config-forge", clothVersion, clothRange(clothVersion), "cloth-config-forge-$clothVersion-forge.jar"))
        }
        if (mixinExtrasVersion != null) {
            add(EmbeddedJar("io.github.llamalad7", "mixinextras-forge", mixinExtrasVersion, "[$mixinExtrasVersion,)", "mixinextras-forge-$mixinExtrasVersion.jar"))
        }
    }
    val embeddedNames = embeddedJars.associate { it.artifact to it.fileName }
    val embeddedMetadata = embeddedJars.joinToString(",\n") { item ->
        """
                    {
                      "identifier": {
                        "group": "${item.group}",
                        "artifact": "${item.artifact}"
                      },
                      "version": {
                        "range": "${item.range}",
                        "artifactVersion": "${item.version}"
                      },
                      "path": "META-INF/jarjar/${item.fileName}",
                      "isObfuscated": false
                    }
                """.trimIndent()
    }.let { "{\n  \"jars\": [\n$it\n  ]\n}\n" }
    val prepareJarJar = tasks.register("prepareJarJar") {
        inputs.files(embedJars)
        inputs.property("metadata", embeddedMetadata)
        outputs.dir(jarjarDir)
        doLast {
            val dir = jarjarDir.get().asFile
            dir.mkdirs()
            val files = inputs.files.files
            for ((artifact, fileName) in embeddedNames) {
                files.single { it.name.startsWith(artifact + "-") }.copyTo(dir.resolve(fileName), overwrite = true)
            }
            dir.resolve("metadata.json").writeText(embeddedMetadata)
        }
    }

    dependencies {
        add("implementation", forgeMinecraft.dependency("net.minecraftforge:forge:${node.forgeCoordinate}"))
        add("annotationProcessor", "org.spongepowered:mixin:0.8.7:processor")
        if (mixinExtrasVersion != null) {
            add("compileOnly", "io.github.llamalad7:mixinextras-common:$mixinExtrasVersion")
            add("annotationProcessor", "io.github.llamalad7:mixinextras-common:$mixinExtrasVersion")
        }
        add("testImplementation", platform("org.junit:junit-bom:5.13.4"))
        add("testImplementation", "org.junit.jupiter:junit-jupiter")
        add("testRuntimeOnly", "org.junit.platform:junit-platform-launcher")
    }

    val forgePack = layout.buildDirectory.dir("generated/forge-pack")
    val packMetadata = node.packMeta
    val writeForgePack = tasks.register("writeForgePack") {
        outputs.dir(forgePack)
        doLast {
            val file = forgePack.get().asFile.resolve("pack.mcmeta")
            file.parentFile.mkdirs()
            file.writeText(packMetadata)
        }
    }

    tasks.named<ProcessResources>("processResources") {
        dependsOn(writeForgePack)
        val clothDependency = if (node.cloth != null) {
            """
[[dependencies.quarkos_capes]]
modId = "cloth_config"
mandatory = true
versionRange = "${clothRange(node.cloth)}"
ordering = "AFTER"
side = "CLIENT"
"""
        } else {
            ""
        }
        val clothNote = if (node.cloth != null) {
            " This jar bundles Cloth Config by shedaniel (LGPL-3.0-only) with Jar-in-Jar."
        } else {
            ""
        }
        val props = mapOf(
            "version" to "$modVersion+$minecraftVersion",
            "forge_dep" to node.forgeDep,
            "forge_spec" to node.forgeDep.substringBefore('.'),
            "minecraft" to minecraftVersion,
            "cloth_dependency" to clothDependency,
            "cloth_note" to clothNote,
            "homepage" to quarkosUrl("homepage"),
            "source" to quarkosUrl("source"),
            "issues" to quarkosUrl("issues"),
        )
        inputs.property("forge_dep", node.forgeDep)
        inputs.property("minecraft", minecraftVersion)
        inputs.property("homepage", props.getValue("homepage"))
        inputs.property("source", props.getValue("source"))
        inputs.property("issues", props.getValue("issues"))
        inputs.property("cloth_note", clothNote)
        inputs.property("releaseBuild", releaseBuild)
        inputs.property("mixinJava", if (minecraftVersion == "1.20.1") "JAVA_17" else "JAVA_21")
        filesMatching("META-INF/mods.toml") {
            expand(props)
        }
        val legacyCapeMixin = minecraftVersion != "1.21.11"
        filesMatching("quarkos_capes.mixins.json") {
            filter { line ->
                var next = if (legacyCapeMixin) line.replace("ElytraTextureMixin\"", "ElytraTextureMixin121\"") else line
                if (releaseBuild) {
                    next = next.replace(", \"ShotCameraMixin\", \"ShotSkinMixin\"", "")
                }
                if (minecraftVersion == "1.20.1") {
                    next = next.replace("JAVA_21", "JAVA_17")
                }
                next
            }
        }
        exclude("fabric.mod.json")
        exclude("**/*.accesswidener")
        exclude("META-INF/neoforge.mods.toml")
        from(forgePack)
        from(rootProject.file("LICENSE")) {
            rename { "LICENSE_quarkos_capes" }
        }
    }

    val forge1201SrgFile = layout.buildDirectory.file("generated/forge1201/mcp-srg.srg")
    val generateForge1201SrgMappings = if (minecraftVersion == "1.20.1") {
        val mcpConfig1201 = configurations.create("mcpConfig1201") {
            isCanBeResolved = true
            isCanBeConsumed = false
            isTransitive = false
        }
        dependencies {
            add("mcpConfig1201", "de.oceanlabs.mcp:mcp_config:1.20.1-20230612.114412@zip")
        }
        val clientMappingsUrl = "https://piston-data.mojang.com/v1/objects/6c48521eed01fe2e8ecdadbd5ae348415f3c47da/client.txt"
        val clientMappingsSha1 = "6c48521eed01fe2e8ecdadbd5ae348415f3c47da"
        val clientMappingsFile = layout.buildDirectory.file("generated/forge1201/client.txt")
        val downloadForge1201ClientMappings = tasks.register("downloadForge1201ClientMappings") {
            inputs.property("url", clientMappingsUrl)
            inputs.property("sha1", clientMappingsSha1)
            outputs.file(clientMappingsFile)
            val outFile = clientMappingsFile
            doLast {
                val bytes = URI(clientMappingsUrl).toURL().openStream().use { it.readBytes() }
                val actualSha1 = MessageDigest.getInstance("SHA-1").digest(bytes)
                    .joinToString("") { "%02x".format(it.toInt() and 0xff) }
                if (actualSha1 != clientMappingsSha1) {
                    throw GradleException(
                        "Mojang 1.20.1 client mappings SHA-1 mismatch: expected $clientMappingsSha1, got $actualSha1"
                    )
                }
                val dest = outFile.get().asFile
                dest.parentFile.mkdirs()
                dest.writeBytes(bytes)
            }
        }
        tasks.register("generateForge1201SrgMappings") {
            dependsOn(downloadForge1201ClientMappings)
            inputs.files(mcpConfig1201)
            inputs.file(clientMappingsFile)
            outputs.file(forge1201SrgFile)
            val mcpConfigFiles = mcpConfig1201
            val mappingsIn = clientMappingsFile
            val srgOut = forge1201SrgFile
            doLast {
                generateForge1201SrgFile(
                    mcpConfigFiles.singleFile,
                    mappingsIn.get().asFile,
                    srgOut.get().asFile
                )
            }
        }
    } else {
        null
    }

    tasks.named<Jar>("jar") {
        dependsOn(prepareJarJar)
        doFirst {
            if (minecraftVersion == "1.20.1") {
                delete(layout.buildDirectory.dir("classes/java/main/META-INF/jarjar"))
            }
        }
        from(jarjarDir) {
            into("META-INF/jarjar")
        }
        manifest {
            attributes["MixinConfigs"] = "quarkos_capes.mixins.json"
        }
        if (minecraftVersion == "1.20.1") {
            val srgTask = generateForge1201SrgMappings!!
            val srgOut = forge1201SrgFile
            val compileClasspath = configurations.named("compileClasspath")
            dependsOn(srgTask)
            inputs.file(srgOut)
            inputs.files(compileClasspath)
            doLast {
                rewriteForge1201MixinTargets(
                    archiveFile.get().asFile,
                    srgOut.get().asFile,
                    compileClasspath.get().files
                )
            }
        }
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

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
    }

    tasks.withType<JavaExec>().configureEach {
        val labyShots = providers.gradleProperty("labyShots").orNull == "true"
        val cloakOnly = providers.gradleProperty("cloakOnly").orNull == "true"
        val harness = providers.gradleProperty("harness").orNull == "true"
        val captures = rootProject.file("build/captures/forge/$minecraftVersion").absolutePath
        systemProperty("quarkos_capes.captures", captures)
        systemProperty("quarkos_capes.loader", "forge")
        systemProperty("quarkos_capes.timeoutScale", "8")
        if (harness || cloakOnly || labyShots) {
            systemProperty("quarkos_capes.harness", "true")
        }
        if (labyShots) {
            systemProperty("quarkos_capes.labyShots", "true")
            systemProperty("CAPES_DEV_CATALOG", "true")
            environment("CAPES_DEV_CATALOG", "true")
        }
        val labyCompare = providers.gradleProperty("labyCompare").orNull == "true"
        if (labyCompare) {
            systemProperty("quarkos_capes.harness", "true")
            systemProperty("quarkos_capes.labyCompare", "true")
            systemProperty("CAPES_DEV_CATALOG", "true")
            environment("CAPES_DEV_CATALOG", "true")
            systemProperty(
                "quarkos_capes.captures",
                rootProject.file("build/laby-compare-raw/forge/$minecraftVersion").absolutePath
            )
            systemProperty(
                "quarkos_capes.compare",
                rootProject.file("build/captures/forge/$minecraftVersion").absolutePath
            )
        }
        if (cloakOnly) {
            systemProperty("quarkos_capes.cloakOnly", "true")
        }
        providers.gradleProperty("shots").orNull?.let {
            systemProperty("quarkos_capes.captures", it)
            systemProperty("quarkos_capes.compare", it)
        }
        for (key in listOf("only", "guiScale", "width", "height", "serverUrl", "linkCode")) {
            providers.gradleProperty(key).orNull?.let { systemProperty("quarkos_capes.$key", it) }
        }
        for (key in listOf("QUARKOS_CAPES_BENCH", "QUARKOS_CAPES_BENCH_PLAYERS")) {
            providers.gradleProperty(key).orNull?.let { systemProperty(key, it) }
        }
        systemProperty("quarkos_capes.serverUrl", providers.gradleProperty("serverUrl").orElse("http://127.0.0.1:8787").get())
        if (providers.gradleProperty("only").orNull in listOf("flows", "ui")) systemProperty("quarkos_capes.harness", "true")
        for (key in listOf("CAPES_DEV_AUTH", "CAPES_DEV_AUTH_SECRET")) {
            System.getenv(key)?.let { environment(key, it) }
        }
        environment("LIBGL_ALWAYS_SOFTWARE", "1")
        environment("MESA_GL_VERSION_OVERRIDE", "3.3")
        val display = providers.gradleProperty("display").orNull ?: System.getenv("DISPLAY")
        val xauth = providers.gradleProperty("xauth").orNull ?: System.getenv("XAUTHORITY")
        if (!display.isNullOrBlank()) {
            environment("DISPLAY", display)
        }
        if (!xauth.isNullOrBlank()) {
            environment("XAUTHORITY", xauth)
        }
        if (name == "runClient") {
            if (minecraftVersion == "1.20.1") {
                dependsOn(prepareJarJar)
            }
            val flows = providers.gradleProperty("only").orNull == "flows"
            val flowUser = providers.gradleProperty("username").orElse("CapeFlow").get()
            val flowUuid = providers.gradleProperty("uuid").orNull ?: UUID.nameUUIDFromBytes("OfflinePlayer:$flowUser".toByteArray()).toString()
            doFirst {
                if (flows) {
                    val updated = mutableListOf<String>()
                    var skip = false
                    for (arg in args) {
                        if (skip) { skip = false; continue }
                        if (arg == "--username" || arg == "--uuid") { skip = true; continue }
                        updated.add(arg)
                    }
                    updated.addAll(listOf("--username", flowUser, "--uuid", flowUuid))
                    args = updated
                }
                val eula = workingDir.resolve("eula.txt")
                eula.parentFile?.mkdirs()
                eula.writeText("eula=true\n")
                if (minecraftVersion == "1.20.1") {
                    val dest = layout.buildDirectory.dir("classes/java/main/META-INF/jarjar").get().asFile
                    dest.mkdirs()
                    copy {
                        from(jarjarDir)
                        into(dest)
                    }
                }
            }
        }
    }
}
apply(from = rootProject.file("gradle/strip-module-info.gradle.kts"))
apply(from = rootProject.file("gradle/release.gradle.kts"))
