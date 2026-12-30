package org.telegram.tlgen

import java.io.File

/**
 * Plugins register by the old Java simple name, not necessarily TL_<namespace>_<method>.
 * Derive exceptional spellings from the authoritative upstream rename table, including renamed layers.
 */
object LegacyHookNames {
    fun write(names: File, out: File) {
        val entries = sortedMapOf<String, String>()
        names.forEachLine { line ->
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("#")) return@forEachLine
            val (old, generated) = t.split(Regex("\\s+"), limit = 2)
            val stem = when {
                generated.startsWith("TLMethod_") -> generated.removePrefix("TLMethod_")
                generated.startsWith("TLGen_Update_") -> generated.removePrefix("TLGen_Update_")
                generated.startsWith("TLGen_Updates_") -> generated.removePrefix("TLGen_Updates_")
                else -> return@forEachLine
            }
            val legacy = old.substringAfterLast('.')
            // Always list layered types: getName() omits the layer suffix.
            if (legacy != "TL_$stem" || "_layer" in stem) {
                require(generated.all { it.isLetterOrDigit() || it == '_' })
                require(legacy.all { it.isLetterOrDigit() || it == '_' })
                entries.putIfAbsent(generated, legacy)
            }
        }
        val java = File(out, "app/exteraless/plugins/LegacyTlHookNames.java")
        java.parentFile.mkdirs()
        java.bufferedWriter().use { w ->
            w.appendLine("// Generated from Telegram's old_method_names.txt.")
            w.appendLine("package app.exteraless.plugins;")
            w.appendLine("final class LegacyTlHookNames {")
            w.appendLine("  static String resolve(String cls, String protocol) {")
            w.appendLine("    switch (cls) {")
            entries.forEach { (cls, legacy) -> w.appendLine("      case \"$cls\": return \"$legacy\";") }
            w.appendLine("      default: return \"TL_\" + protocol.replace('.', '_');")
            w.appendLine("    }")
            w.appendLine("  }")
            w.appendLine("}")
        }
    }
}
