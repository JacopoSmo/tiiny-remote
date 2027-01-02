package app.tiinyremote

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Code projects and the chat projects' documents, sealed like encrypted chats while the app lock is on (5.8.21): each
 * file holds "TRS1", then AES-GCM under a key in the phone's keystore that never leaves it. A copy of the app's files
 * can't be read elsewhere. Turning the lock on seals what's there; off opens it again. Every read and write of these
 * files goes through here, so sealed and plain files both open.
 */
object CodeSeal {
    private const val ALIAS = "tiiny_remote_files"
    /** One write at a time, and the lock's conversion step (read, seal, write) never between a write's read and write. */
    private val LOCK = Any()
    private val MAGIC = "TRS1".toByteArray()

    /** New and changed files are sealed (the app lock is on). */
    @Volatile var on = false
        private set

    fun init(ctx: Context) {
        val lock = Store(ctx).load().appLock
        // Turned on by an older version (before 5.8.21), or a conversion cut short: finished now.
        val sealed = ctx.getSharedPreferences("code_seal", Context.MODE_PRIVATE).getBoolean("sealed", false)
        when {
            lock && !sealed -> { on = false; setOn(ctx, true) }
            // Turning the lock off was cut short (or a file couldn't be opened): tried again.
            !lock && sealed -> { on = true; setOn(ctx, false) }
            else -> on = lock
        }
        // App lock was on before 5.8.44: the automations' runs were still readable text; sealed now, once.
        if (lock && sealed) {
            val f = File(ctx.filesDir, RUNS)
            converter.execute {
                runCatching {
                    synchronized(LOCK) { if (on && f.isFile) f.readBytes().let { b -> if (!isSealed(b)) writeAs(f, b, true) } }
                }
            }
        }
    }

    @Synchronized
    private fun key(create: Boolean): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        if (!create) throw MediaException("This file is sealed with a key this phone doesn't have.")
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return g.generateKey()
    }

    fun isSealed(b: ByteArray) = b.size >= MAGIC.size + 12 + 16 && (MAGIC.indices).all { b[it] == MAGIC[it] }

    fun seal(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(true)) }
        return MAGIC + c.iv + c.doFinal(plain)
    }

    fun open(b: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, b, MAGIC.size, 12))
        return c.doFinal(b, MAGIC.size + 12, b.size - MAGIC.size - 12)
    }

    /** The file's content, opened if it's sealed. */
    fun read(f: File): ByteArray = f.readBytes().let { if (isSealed(it)) open(it) else it }

    fun readText(f: File): String = String(read(f), Charsets.UTF_8)

    /** Written whole (a copy, then moved into place), sealed while [on]. */
    // Sealed or not decided under the lock (5.8.22): a write can't slip in plain after the conversion passed its file.
    fun write(f: File, bytes: ByteArray) = synchronized(LOCK) { writeAs(f, bytes, on) }

    /** Written whole, sealed or not as [sealed] says (the lock's conversion uses this, not the switch's state now). */
    private fun writeAs(f: File, bytes: ByteArray, sealed: Boolean) = synchronized(LOCK) {
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + tempSuffix())
        try {
            tmp.writeBytes(if (sealed) seal(bytes) else bytes)
            if (!tmp.renameTo(f)) {
                f.delete()
                if (!tmp.renameTo(f)) tmp.copyTo(f, overwrite = true)
            }
        } finally {
            tmp.delete() // nothing left behind, whatever failed
        }
    }

    /** The one suffix of half-written copies (CodeSeal, Code's file list, a restore): ".part" and 9+ letters or digits. */
    fun tempSuffix() = ".part" + System.nanoTime().toString(36).padStart(9, '0')
    val TEMP = Regex(".+\\.part[0-9a-z]{9,}")

    /** One conversion at a time, in order: turning the lock on, off and on again quickly ends with the last choice. */
    private val converter = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "seal-files") }

    fun writeText(f: File, text: String) = write(f, text.toByteArray(Charsets.UTF_8))

    private fun roots(ctx: Context) = listOf(File(ctx.filesDir, "code"), File(ctx.filesDir, "projects"))

    /** Single files sealed like Code's: what automations ran and answered (5.8.44; it was readable text before). */
    const val RUNS = "automation_runs.json"
    private fun files(ctx: Context) = roots(ctx).flatMap { root -> root.walkTopDown().filter { it.isFile && !TEMP.matches(it.name) }.toList() } +
        listOfNotNull(File(ctx.filesDir, RUNS).takeIf { it.isFile })

    /** The app lock changed: every file is sealed (on) or opened (off), in the background; the count goes to the log. */
    fun setOn(ctx: Context, value: Boolean) {
        if (on == value) return
        on = value
        val app = ctx.applicationContext
        converter.execute {
            if (on != value) return@execute // switched back meanwhile: the later run does it
            var n = 0
            var failed = 0
            for (f in files(app)) {
                try {
                    synchronized(LOCK) {
                        val b = f.readBytes()
                        if (isSealed(b) != value) {
                            writeAs(f, if (value) b else open(b), value)
                            n++
                        }
                    }
                } catch (e: Exception) {
                    failed++
                }
            }
            if (failed == 0) app.getSharedPreferences("code_seal", Context.MODE_PRIVATE).edit().putBoolean("sealed", value).apply()
            if (n > 0 || failed > 0) ApiLog.add(
                "App lock ${if (value) "on: $n files sealed (Code, projects, automations' runs)" else "off: $n files opened (Code, projects, automations' runs)"}" +
                    if (failed > 0) " ($failed couldn't be)" else "", "Settings", isProblem = failed > 0,
            )
        }
    }

    private fun mine(rel: String) = rel.startsWith("files/code/") || rel.startsWith("files/projects/") || rel == "files/$RUNS"

    /** Kept sealed always: the whole texts of long chat attachments (5.8.21). */
    private fun alwaysSealed(rel: String) = rel.startsWith("files/attachments/")

    fun sealable(rel: String) = mine(rel) || alwaysSealed(rel)

    /** A backup: a sealed file goes in opened (as Base64, inside the backup's own encryption). */
    fun openForBackup(rel: String, f: File): String? {
        if (!sealable(rel)) return null
        if (f.length() > 64L shl 20) {
            // Only a sealed one is said (5.8.112: a plain file over 64 MB got the same line); its first bytes tell.
            val head = runCatching { f.inputStream().use { s -> ByteArray(64).let { it.copyOf(s.read(it).coerceAtLeast(0)) } } }.getOrDefault(ByteArray(0))
            if (!isSealed(head)) return null
            ApiLog.add("Backup: ${LogWords.file(rel)} (Code, projects, attachments) is over 64 MB, so it goes in sealed with this phone's key (it opens only here)", "Automate", isProblem = true)
            return null
        }
        val b = f.readBytes()
        if (!isSealed(b)) return null
        return runCatching { Base64.encodeToString(open(b), Base64.NO_WRAP) }.getOrElse {
            ApiLog.add("Backup: ${LogWords.file(rel)} (Code, projects, attachments) couldn't be opened (${it.javaClass.simpleName}), so it goes in sealed", "Automate", isProblem = true)
            null
        }
    }

    /** A restore: sealed again with this phone's key. */
    fun sealForRestore(rel: String, text: String): ByteArray? =
        if (!sealable(rel)) null else seal(Base64.decode(text, Base64.NO_WRAP))
}
