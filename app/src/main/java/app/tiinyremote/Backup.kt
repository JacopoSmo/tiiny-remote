package app.tiinyremote

import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Settings → Privacy and backup: everything of the app's (settings, chats, the Gallery, voices, Code projects, automations) as one
 * file, encrypted on the phone with a backup password the NAS never sees, kept by the NAS agent (the newest five).
 *
 * The file: "TRB1", the key's salt and rounds, then the zipped data in pieces of 1 MB, each sealed with AES-GCM (its
 * number and whether it's the last are sealed in too, so a piece can't be swapped, dropped or the end cut off).
 * Passwords and keys are stored encrypted with a key that never leaves this phone, so they travel in the backup as
 * plain text inside the encryption and are sealed again with the new phone's key when restored.
 */
object Backup {
    private val MAGIC = "TRB1".toByteArray()
    /**
     * How often the password is stirred into the key (PBKDF2-HMAC-SHA256): 600,000 since 5.8.84, as OWASP advises for
     * it (210,000 until then). Each backup carries its own number, so older ones open as before.
     */
    private const val ROUNDS = 600_000
    /** What a backup may ask for: under 100,000 it is damaged; over 2,000,000 a made-up file would only keep the phone working for minutes (5.8.84: 5,000,000). */
    internal fun roundsOk(rounds: Int) = rounds in 100_000..2_000_000
    private const val PIECE = 1 shl 20
    internal const val INCOMPLETE = "This backup is incomplete."

    /** The secrets, by preference file and key, that only this phone's key can read. */
    private val SECRETS = mapOf(
        "tiiny_remote" to listOf("api_key", "nas_password", "tiiny_password", "tavily_key", "auth_key"),
        "connectors" to listOf("imap_accounts", "imap_password", "ics_url", "nas_token", "ntfy_token", "ntfy_url"),
        "code" to listOf("gh_token"),
    )

    private fun key(password: CharArray, salt: ByteArray, rounds: Int) = SecretKeySpec(
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(password, salt, rounds, 256)).encoded, "AES",
    )

    private class SealOut(private val out: DataOutputStream, private val key: SecretKeySpec, private val head: ByteArray, private val base: ByteArray) : OutputStream() {
        private val buf = ByteArray(PIECE)
        private var n = 0
        private var index = 0
        private fun seal(last: Boolean) {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, base + java.nio.ByteBuffer.allocate(4).putInt(index).array()))
            c.updateAAD(head + java.nio.ByteBuffer.allocate(5).putInt(index).put(if (last) 1 else 0).array())
            val ct = c.doFinal(buf, 0, n)
            out.writeByte(if (last) 1 else 0)
            out.writeInt(ct.size)
            out.write(ct)
            index++
            n = 0
        }
        override fun write(b: Int) { if (n == PIECE) seal(false); buf[n++] = b.toByte() }
        override fun write(b: ByteArray, off: Int, len: Int) {
            var o = off
            var l = len
            while (l > 0) {
                if (n == PIECE) seal(false)
                val k = minOf(l, PIECE - n)
                System.arraycopy(b, o, buf, n, k)
                n += k; o += k; l -= k
            }
        }
        override fun close() { seal(true); out.close() }
    }

    private class OpenIn(private val inp: DataInputStream, private val key: SecretKeySpec, private val head: ByteArray, private val base: ByteArray) : InputStream() {
        private var buf = ByteArray(0)
        private var pos = 0
        private var index = 0
        var ended = false
            private set
        private fun next(): Boolean {
            if (ended) return false
            // The file ends before its sealed end (5.8.112): said as that; it showed as a bare "EOFException".
            val last: Boolean
            val ct: ByteArray
            try {
                last = inp.readByte().toInt() == 1
                val len = inp.readInt()
                if (len < 16 || len > PIECE + 16) throw MediaException("This backup is damaged.")
                ct = ByteArray(len).also { inp.readFully(it) }
            } catch (e: java.io.EOFException) {
                throw MediaException(INCOMPLETE)
            }
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, base + java.nio.ByteBuffer.allocate(4).putInt(index).array()))
            c.updateAAD(head + java.nio.ByteBuffer.allocate(5).putInt(index).put(if (last) 1 else 0).array())
            buf = try {
                c.doFinal(ct)
            } catch (e: javax.crypto.AEADBadTagException) {
                throw MediaException(if (index == 0) "Wrong backup password." else "This backup is damaged.")
            }
            pos = 0
            index++
            ended = last
            return true
        }
        override fun read(): Int {
            while (pos >= buf.size) if (!next()) return -1
            return buf[pos++].toInt() and 0xFF
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            while (pos >= buf.size) if (!next()) return -1
            val k = minOf(len, buf.size - pos)
            System.arraycopy(buf, pos, b, off, k)
            pos += k
            return k
        }
    }

    private fun data(ctx: Context) = ctx.filesDir.parentFile!!

    /** Packs and encrypts everything into a file in the app's cache; [step] tells how far it got. */
    fun create(ctx: Context, password: CharArray, step: (String) -> Unit): File {
        GalleryList.of(File(ctx.filesDir, "results")).settle() // what the Gallery still had to write (5.9.5)
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val base = ByteArray(8).also { SecureRandom().nextBytes(it) }
        val head = MAGIC + java.nio.ByteBuffer.allocate(4).putInt(ROUNDS).array() + salt + base
        val out = File(ctx.cacheDir, "backup.trb")
        val dout = DataOutputStream(out.outputStream().buffered(1 shl 16))
        dout.write(head)
        ZipOutputStream(SealOut(dout, key(password, salt, ROUNDS), head, base)).use { zip ->
            zip.setLevel(1) // images and sound hardly shrink: quick beats small
            // The secrets, readable again on any phone (inside the encryption only).
            val secrets = JSONObject()
            for ((file, keys) in SECRETS) {
                val p = ctx.getSharedPreferences(file, Context.MODE_PRIVATE)
                val o = JSONObject()
                for (k in keys) Crypto.decrypt(p.getString(k, null))?.takeIf { it.isNotEmpty() }?.let { o.put(k, it) }
                secrets.put(file, o)
            }
            zip.putNextEntry(ZipEntry("secrets.json")); zip.write(secrets.toString().toByteArray()); zip.closeEntry()
            // When and on which phone, inside the encryption (5.8.22): the NAS's list could be changed, this can't, so
            // "Ready to restore" shows the backup's real date (an older backup passed off as the newest is seen).
            zip.putNextEntry(ZipEntry(MADE)); zip.write(JSONObject().put("time", System.currentTimeMillis())
                .put("phone", "${Build.MANUFACTURER} ${Build.MODEL}").toString().toByteArray()); zip.closeEntry()
            val root = data(ctx)
            // What went in, per folder (chats, results, voices…), for the log.
            val count = linkedMapOf<String, Pair<Int, Long>>()
            for (top in listOf("files", "shared_prefs")) {
                val dir = File(root, top)
                dir.walkTopDown().filter { it.isFile && it.name != GalleryList.BEFORE }.forEach { f ->
                    val rel = f.relativeTo(root).invariantSeparatorsPath
                    val part = if (top == "files") rel.substringAfter('/').substringBefore('/').let { if ('/' in rel.substringAfter('/')) it else "(app files)" } else "settings"
                    step(part)
                    // Sealed with this phone's key (an encrypted chat): opened, so it goes in readable only inside the
                    // backup's encryption, and is sealed again with the new phone's key on restore (5.8.21).
                    val open = PhoneSealed.open(rel, f)
                    if (open != null) {
                        zip.putNextEntry(ZipEntry("sealed/$rel")); zip.write(open.toByteArray(Charsets.UTF_8)); zip.closeEntry()
                    } else {
                        zip.putNextEntry(ZipEntry(rel))
                        f.inputStream().use { it.copyTo(zip, 1 shl 16) }
                        zip.closeEntry()
                    }
                    val (n, b) = count[part] ?: (0 to 0L)
                    count[part] = (n + 1) to (b + f.length())
                }
            }
            ApiLog.add("Backup packed: " + count.entries.joinToString(", ") { (k, v) -> "$k ${v.first} files ${mb(v.second)}" }, "Automate")
        }
        ApiLog.add("Backup encrypted: ${mb(out.length())}", "Automate")
        return out
    }

    /**
     * Decrypts and unpacks [file] into a waiting folder: everything is checked before anything of today's is
     * touched (a wrong password stops at the first piece). Then [swap] puts it in place.
     */
    fun unpack(ctx: Context, file: File, password: CharArray, step: (String) -> Unit): File {
        val inp = DataInputStream(file.inputStream().buffered(1 shl 16))
        val magic = ByteArray(4).also { inp.readFully(it) }
        if (!magic.contentEquals(MAGIC)) throw MediaException("This isn't a Tiiny Remote backup.")
        val rounds = inp.readInt()
        if (!roundsOk(rounds)) throw MediaException("This backup is damaged.")
        val salt = ByteArray(16).also { inp.readFully(it) }
        val base = ByteArray(8).also { inp.readFully(it) }
        val head = MAGIC + java.nio.ByteBuffer.allocate(4).putInt(rounds).array() + salt + base
        val stage = File(data(ctx), "restore_stage").apply { deleteRecursively(); mkdirs() }
        try {
            val open = OpenIn(inp, key(password, salt, rounds), head, base)
            ZipInputStream(open).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val name = e.name
                    val plain = name.removePrefix("sealed/")
                    // Only what a backup holds, and nothing that could lead outside the app's folder.
                    val ok = name == "secrets.json" || name == MADE || (plain.startsWith("files/") || plain.startsWith("shared_prefs/")) &&
                        ".." !in name.split('/') && !name.startsWith("/") && (plain == name || PhoneSealed.sealable(plain))
                    if (!ok || e.isDirectory) continue
                    val f = File(stage, name)
                    if (!f.canonicalPath.startsWith(stage.canonicalPath + File.separator)) continue
                    step(name.substringAfter('/').substringBefore('/'))
                    f.parentFile?.mkdirs()
                    // The passwords never lie on disk in plain text, not even while the restore waits for "Restore".
                    if (name == "secrets.json" || name != plain) f.writeText(Crypto.encrypt(zip.readBytes().toString(Charsets.UTF_8)))
                    else f.outputStream().use { zip.copyTo(it, 1 shl 16) }
                }
                // Read to the sealed end: a backup cut short (pieces missing at the end) is refused, not half restored.
                val rest = ByteArray(1 shl 16)
                while (open.read(rest, 0, rest.size) >= 0) Unit
                if (!open.ended) throw MediaException(INCOMPLETE)
            }
        } catch (e: Exception) {
            stage.deleteRecursively()
            throw e
        }
        return stage
    }

    /**
     * Replaces the app's data with the unpacked backup. The secrets wait, sealed with this phone's key, until the app
     * opens again (then [applySecrets]); the app must close right after this.
     */
    /** When the unpacked backup was made, and on which phone, as sealed inside it; null for one from before 5.8.22. */
    fun made(stage: File): Pair<Long, String>? = runCatching {
        JSONObject(File(stage, MADE).readText()).let { it.getLong("time") to it.optString("phone") }
    }.getOrNull()

    private const val MADE = "made.json"

    fun swap(ctx: Context, stage: File) {
        // Nothing of today's Gallery is written over the restored one (5.9.5: its list is written in the background).
        val gallery = GalleryList.of(File(ctx.filesDir, "results"))
        gallery.close(true)
        try { swapIn(ctx, stage) } catch (e: Exception) { gallery.close(false); throw e }
    }

    private fun swapIn(ctx: Context, stage: File) {
        val root = data(ctx)
        val secrets = File(stage, "secrets.json").takeIf { it.exists() }?.readText()?.let { Crypto.decrypt(it) }
        for (top in listOf("files", "shared_prefs")) {
            val from = File(stage, top)
            if (!from.exists()) continue
            val to = File(root, top)
            // The old one aside, the new one in, and only then the old one gone: interrupted in between, one of the two
            // is still whole (5.8.28; deleting first could lose both).
            val aside = File(root, "$top.before_restore").apply { deleteRecursively() }
            val moved = !to.exists() || to.renameTo(aside)
            if (!moved) to.deleteRecursively()
            // Where a move is refused it is copied beside its place first and moved in whole (5.8.112): copied straight
            // into place, a copy cut short by the app's end looked like the new data at the next start, and the old
            // data kept aside was deleted.
            val half = File(root, "$top.restoring").apply { deleteRecursively() }
            try {
                if (!from.renameTo(to)) {
                    from.copyRecursively(half, overwrite = true)
                    if (!half.renameTo(to)) throw java.io.IOException("The restored data couldn't be put in place.")
                }
            } catch (e: Exception) {
                half.deleteRecursively()
                to.deleteRecursively()
                if (aside.exists()) aside.renameTo(to)   // back as it was
                throw e
            }
            aside.deleteRecursively()
        }
        if (secrets != null) File(root, "files/.restore_secrets").writeText(Crypto.encrypt(secrets))
        // The opened chats, still sealed with this phone's key for the moment; sealed for good at the next start.
        File(stage, "sealed").takeIf { it.isDirectory }?.let { sealed ->
            val to = File(root, "files/.restore_sealed").apply { deleteRecursively() }
            if (!sealed.renameTo(to)) sealed.copyRecursively(to, overwrite = true)
        }
        stage.deleteRecursively()
    }

    /** At the start after a restore: the backup's passwords and keys, sealed again with this phone's key. */
    fun applySecrets(ctx: Context) {
        // A restore that ended between "old aside" and "new in": the old data comes back.
        for (top in listOf("files", "shared_prefs")) {
            // A copy that didn't finish (see swap): gone, so the old data comes back below.
            File(data(ctx), "$top.restoring").takeIf { it.exists() }?.deleteRecursively()
            val aside = File(data(ctx), "$top.before_restore")
            if (aside.exists()) { val to = File(data(ctx), top); if (!to.exists()) aside.renameTo(to) else aside.deleteRecursively() }
        }
        // A restore left waiting (the app closed while "Ready to restore" showed): its unpacked copy goes.
        File(data(ctx), "restore_stage").takeIf { it.exists() }?.deleteRecursively()
        // Encrypted chats from the backup: sealed with this phone's own key, in their place.
        File(ctx.filesDir, ".restore_sealed").takeIf { it.isDirectory }?.let { dir ->
            val root = data(ctx)
            dir.walkTopDown().filter { it.isFile }.forEach { f ->
                val rel = f.relativeTo(dir).invariantSeparatorsPath
                runCatching {
                    val text = Crypto.decrypt(f.readText()) ?: return@runCatching
                    PhoneSealed.seal(rel, text)?.let { b ->
                        val to = File(root, rel)
                        to.parentFile?.mkdirs()
                        File(to.parentFile, to.name + CodeSeal.tempSuffix()).apply { writeBytes(b); if (!renameTo(to)) { copyTo(to, overwrite = true); delete() } }
                    }
                }.onFailure { ApiLog.add("Restore: $rel couldn't be sealed again (${it.javaClass.simpleName})", "Automate", isProblem = true) }
            }
            dir.deleteRecursively()
        }
        val f = File(ctx.filesDir, ".restore_secrets")
        if (!f.exists()) return
        runCatching {
            val o = JSONObject(Crypto.decrypt(f.readText()) ?: "{}")
            for (file in o.keys()) {
                val p = ctx.getSharedPreferences(file, Context.MODE_PRIVATE).edit()
                val s = o.getJSONObject(file)
                for (k in s.keys()) if ((SECRETS[file] ?: emptyList()).contains(k)) p.putString(k, Crypto.encrypt(s.getString(k)))
                p.commit()
            }
        }
        f.delete()
    }

    fun mb(bytes: Long) = String.format(java.util.Locale.ROOT, "%.1f MB", bytes / 1048576.0)

    /** A name for a new backup: date and time, then the phone's model. */
    fun newName(): String = java.text.SimpleDateFormat("yyyy-MM-dd_HHmm", java.util.Locale.ROOT).format(java.util.Date()) +
        "_" + android.os.Build.MODEL.replace(Regex("[^A-Za-z0-9]+"), "-").take(24)

    data class Entry(val name: String, val size: Long, val time: Long)

    fun parseList(json: String): List<Entry> {
        val a = JSONObject(json).optJSONArray("backups") ?: JSONArray()
        return (0 until a.length()).map { a.getJSONObject(it) }.map { Entry(it.getString("name"), it.optLong("size"), it.optLong("time")) }
    }
}


/**
 * Files sealed with this phone's key, which no other phone can open: encrypted chats. A backup carries them opened
 * (inside its own encryption) and a restore seals them again with the new phone's key (5.8.21).
 */
internal object PhoneSealed {
    private val CHAT = Regex("files/chats/([A-Za-z0-9_-]{1,80})\\.json")

    fun sealable(rel: String) = CHAT.matches(rel) || CodeSeal.sealable(rel)

    /** The file's content opened, when it's sealed and this phone can open it; null otherwise (it goes in as it is). */
    fun open(rel: String, f: File): String? {
        CHAT.matchEntire(rel)?.let { m ->
            if (f.length() > 64L shl 20) return null
            val o = runCatching { JSONObject(f.readText()) }.getOrNull() ?: return null
            if (!ChatCrypt.isEncrypted(o)) return null
            return runCatching { ChatCrypt.open(o, m.groupValues[1]).toString() }.getOrNull()
        }
        return CodeSeal.openForBackup(rel, f)
    }

    /** [text] sealed again with this phone's key, as the file at [rel] holds it. */
    fun seal(rel: String, text: String): ByteArray? {
        CHAT.matchEntire(rel)?.let { m -> return ChatCrypt.seal(JSONObject(text), m.groupValues[1]).toString().toByteArray(Charsets.UTF_8) }
        return CodeSeal.sealForRestore(rel, text)
    }
}

/**
 * 📅 Weekly backup to the NAS (5.8.21, off unless turned on): at night, while charging, on the home Wi-Fi, with the
 * backup password remembered on this phone (sealed with its keystore key). Checked once a day; it backs up when the
 * last one is six days old or more.
 */
object AutoBackup {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("auto_backup", Context.MODE_PRIVATE)
    fun on(ctx: Context) = prefs(ctx).getBoolean("on", false)
    fun last(ctx: Context) = prefs(ctx).getLong("last", 0L)
    fun lastError(ctx: Context): String? = prefs(ctx).getString("error", null)

    fun set(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("on", on).apply()
        schedule(ctx)
    }

    fun schedule(ctx: Context) {
        val wm = androidx.work.WorkManager.getInstance(ctx.applicationContext)
        if (on(ctx)) wm.enqueueUniquePeriodicWork(
            "auto-backup", androidx.work.ExistingPeriodicWorkPolicy.KEEP,
            androidx.work.PeriodicWorkRequestBuilder<AutoBackupWorker>(1, java.util.concurrent.TimeUnit.DAYS)
                .setConstraints(
                    androidx.work.Constraints.Builder()
                        .setRequiredNetworkType(androidx.work.NetworkType.UNMETERED)
                        .setRequiresCharging(true)
                        .setRequiresDeviceIdle(true)
                        .build(),
                ).build(),
        ) else wm.cancelUniqueWork("auto-backup")
    }

    /** Packs, encrypts and sends one backup; the same steps as "Back up now". */
    fun run(app: Context, c: Connectors, pw: CharArray, step: (String) -> Unit = {}, progress: (Float) -> Unit = {}): Long {
      return synchronized(this) {
        // One at a time: "Back up now" and the weekly one share the file in the cache.
        val file = File(app.cacheDir, "backup.trb")
        try {
            Backup.create(app, pw) { step("Packing: $it") }
            step("Sending to the NAS")
            NasAgent.uploadBackup(c, Backup.newName(), file, progress)
            file.length()
        } finally {
            file.delete() // also when sending failed: no copy left lying in the cache
            pw.fill('\u0000')
        }
      }
    }

    /** The weekly backup is on but this phone has no backup password it can read (a restore from another phone). */
    internal const val NO_PASSWORD_HERE = "no backup password is remembered on this phone (one remembered on another phone can't be read here): set one in Settings → Privacy and backup"

    internal fun done(ctx: Context, error: String?) {
        prefs(ctx).edit().apply { if (error == null) putLong("last", System.currentTimeMillis()).remove("error") else putString("error", error) }.apply()
    }
}

class AutoBackupWorker(ctx: Context, params: androidx.work.WorkerParameters) : androidx.work.CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        if (!AutoBackup.on(app) || System.currentTimeMillis() - AutoBackup.last(app) < 6 * 86_400_000L) return Result.success()
        val s = Store(app).load()
        val c = AutoStore(app).connectors()
        val pw = Store(app).backupPassword()
        // While the phone is idle and charging (Android's night, in practice), at home (the Tiiny's network), with the
        // NAS agent and a remembered password; else the next day.
        // None remembered here (5.8.22): after a restore onto another phone the remembered one can't be opened, so it's said.
        if (pw == null) {
            AutoBackup.done(app, AutoBackup.NO_PASSWORD_HERE)
            return Result.success()
        }
        if (!c.nasReady || Vpn.onHomeNetwork(app, s.tiinyUrl, s.tiinyUrlAlt) != true) return Result.success()
        // A password from before 5.8.21 shorter than 12: not used for backups that run by themselves (Settings asks for a new one).
        if (pw.length < 12) {
            AutoBackup.done(app, "the remembered backup password is shorter than 12 characters: set a new one in Settings → Privacy and backup")
            return Result.success()
        }
        return try {
            Background.set(app, "backup", "Backing up to the NAS")
            // Android stops background work after 10 minutes: a backup that takes longer is finished all the same, not
            // broken off with half a file sent (5.8.28). A weekly one started again before 6 days are over ends at the top.
            val size = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.NonCancellable) { AutoBackup.run(app, c, pw.toCharArray()) }
            AutoBackup.done(app, null)
            ApiLog.add("Weekly backup: sent to the NAS (${Backup.mb(size)}, encrypted)" + if (isStopped) "; it took longer than Android's 10 minutes for background work" else "", "Automate")
            Result.success()
        } catch (e: Exception) {
            val why = e.message ?: e.javaClass.simpleName
            AutoBackup.done(app, why)
            ApiLog.add("Weekly backup failed: $why", "Automate", isProblem = true)
            Result.success()
        } finally {
            Background.set(app, "backup", null)
        }
    }
}
