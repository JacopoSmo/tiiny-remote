package app.tiinyremote

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypted chats (the chat's 🔒 Encrypt this chat): the chat file holds its messages encrypted with AES-GCM under a
 * key in the phone's keystore, which never leaves the phone. That protects the file outside the app (a backup, a copy
 * of the app's files): it can't be read anywhere else, nor after the phone's key is lost (some resets). On the phone
 * the app opens it after an unlock. What the Tiiny keeps of a chat (🗃) isn't touched. The chat's id is bound in
 * (GCM's associated data), so a sealed file can't pass for another chat.
 */
object ChatCrypt {
    private const val ALIAS = "tiiny_remote_chats"

    @Synchronized
    private fun key(create: Boolean): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        if (!create) throw IllegalStateException("The phone has no key for encrypted chats")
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

    /** Whether a chat file's content is an encrypted chat. */
    fun isEncrypted(o: JSONObject) = o.optBoolean("encrypted")

    /** [doc] (the whole chat) as an encrypted chat file: only its time and project stay readable (for History). */
    fun seal(doc: JSONObject, id: String): JSONObject {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(true)); updateAAD(id.toByteArray()) }
        val data = c.doFinal(doc.toString().toByteArray(Charsets.UTF_8))
        return JSONObject().put("encrypted", true).put("title", LOCKED_TITLE)
            .put("updated", doc.optLong("updated")).put("project", doc.optString("project"))
            .put("iv", Base64.encodeToString(c.iv, Base64.NO_WRAP)).put("data", Base64.encodeToString(data, Base64.NO_WRAP))
    }

    /** The chat inside an encrypted chat file; throws when the phone's key can't open it (lost, or another phone). */
    fun open(o: JSONObject, id: String): JSONObject {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, Base64.decode(o.getString("iv"), Base64.NO_WRAP)))
        c.updateAAD(id.toByteArray())
        return JSONObject(String(c.doFinal(Base64.decode(o.getString("data"), Base64.NO_WRAP)), Charsets.UTF_8))
    }

    const val LOCKED_TITLE = "🔒 Encrypted chat"
}
