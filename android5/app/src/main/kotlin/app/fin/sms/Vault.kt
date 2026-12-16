package app.fin.sms

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Base64
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypted backups to a folder you pick (phone storage or a cloud folder you already use).
 * File: "KHARCHA1" + 16-byte salt + 12-byte nonce + AES-256-GCM of the same zip of CSVs the plain backup uses.
 * The key comes from your passphrase (PBKDF2-HMAC-SHA256, 210,000 rounds). The phone keeps the key, not the
 * passphrase, in the app's private storage so the weekly backup doesn't have to ask.
 */
internal object Vault {
    private val MAGIC = "KHARCHA1".toByteArray()
    private const val ROUNDS = 210_000
    const val WEEK = 7L * 24 * 60 * 60 * 1000

    private fun key(pass: CharArray, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pass, salt, ROUNDS, 256)).encoded

    private fun seal(plain: ByteArray, key: ByteArray, salt: ByteArray): ByteArray {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        return MAGIC + salt + iv + c.doFinal(plain)
    }

    /** Null when the passphrase is wrong or the file isn't a Kharcha backup. */
    fun open(data: ByteArray, pass: CharArray): ByteArray? {
        if (data.size < 36 + 16 || !data.copyOfRange(0, 8).contentEquals(MAGIC)) return null
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key(pass, data.copyOfRange(8, 24)), "AES"), GCMParameterSpec(128, data.copyOfRange(24, 36)))
            c.doFinal(data, 36, data.size - 36)
        } catch (e: java.security.GeneralSecurityException) { null }
    }

    fun folder(c: Context): String = Store.prefs(c).getString("vault_tree", "")!!
    fun last(c: Context): Long = Store.prefs(c).getLong("vault_at", 0)
    fun on(c: Context): Boolean = folder(c).isNotEmpty() && Store.prefs(c).contains("vault_key")

    fun setUp(c: Context, tree: Uri, pass: CharArray) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        Store.prefs(c).edit().putString("vault_tree", tree.toString()).putString("vault_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("vault_key", Base64.encodeToString(key(pass, salt), Base64.NO_WRAP)).remove("vault_doc").apply()
    }

    fun turnOff(c: Context) = Store.prefs(c).edit().remove("vault_tree").remove("vault_salt").remove("vault_key").remove("vault_doc").remove("vault_at").apply()

    /** Writes the backup now. Returns null when it worked, else what went wrong. */
    fun backup(c: Context): String? {
        val p = Store.prefs(c)
        if (!on(c)) return "Backup isn't set up."
        return try {
            val zip = ByteArrayOutputStream()
            Backup.write(Store.state(c) ?: Local.blank(), zip)
            val data = seal(zip.toByteArray(), Base64.decode(p.getString("vault_key", ""), Base64.NO_WRAP), Base64.decode(p.getString("vault_salt", ""), Base64.NO_WRAP))
            val tree = Uri.parse(folder(c))
            var doc = p.getString("vault_doc", "")!!.takeIf { it.isNotEmpty() }?.let { Uri.parse(it) }
            val out = doc?.let { try { c.contentResolver.openOutputStream(it, "wt") } catch (e: Exception) { null } }
                ?: run {
                    doc = DocumentsContract.createDocument(c.contentResolver, DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)),
                        "application/octet-stream", "Kharcha backup.kbk") ?: return "Couldn't create the backup file in that folder."
                    c.contentResolver.openOutputStream(doc!!, "wt")
                } ?: return "Couldn't write to that folder."
            out.use { it.write(data) }
            p.edit().putString("vault_doc", doc.toString()).putLong("vault_at", System.currentTimeMillis()).apply()
            null
        } catch (e: Exception) { "Couldn't write the backup. Pick the folder again." }
    }

    /** Reads a backup file into finances ready for Store.restore, or null if the passphrase doesn't open it. */
    fun read(c: Context, file: Uri, pass: CharArray): org.json.JSONObject? {
        val data = c.contentResolver.openInputStream(file)?.use { it.readBytes() } ?: return null
        val plain = open(data, pass) ?: return null
        return try { Backup.read(ByteArrayInputStream(plain)) } catch (e: Exception) { null }
    }
}
