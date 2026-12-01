package com.example.aralquest

import android.content.ContentValues
import android.database.sqlite.SQLiteConstraintException
import android.os.Build
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class UserAccount(val id: Long, val name: String, val email: String)
data class Registration(val account: UserAccount, val recoveryCode: String)

/** Device-local accounts. Passwords and recovery codes are salted and hashed, not stored as plaintext. */
class AccountStore(private val db: HistoryDb) {
    private val random = SecureRandom()
    private val iterations = 210_000
    private val defaultAlgorithm = if (Build.VERSION.SDK_INT >= 26) "PBKDF2WithHmacSHA256" else "PBKDF2WithHmacSHA1"

    private fun normalize(email: String) = email.trim().lowercase(Locale.ROOT)
    private fun salt() = Base64.encodeToString(ByteArray(16).also(random::nextBytes), Base64.NO_WRAP)
    private fun hash(secret: String, salt: String, algorithm: String, rounds: Int): String {
        val spec = PBEKeySpec(secret.toCharArray(), Base64.decode(salt, Base64.DEFAULT), rounds, 256)
        return try {
            Base64.encodeToString(SecretKeyFactory.getInstance(algorithm).generateSecret(spec).encoded, Base64.NO_WRAP)
        } finally { spec.clearPassword() }
    }

    private fun equal(a: String, b: String) = MessageDigest.isEqual(
        Base64.decode(a, Base64.DEFAULT), Base64.decode(b, Base64.DEFAULT))

    fun register(name: String, email: String, password: String): Registration {
        val normalized = normalize(email)
        val ps = salt()
        val rs = salt()
        val recovery = ByteArray(12).also(random::nextBytes).joinToString("") { "%02X".format(Locale.ROOT, it.toInt() and 255) }
        val values = ContentValues().apply {
            put("name", name.trim())
            put("email", normalized)
            put("password_hash", hash(password, ps, defaultAlgorithm, iterations))
            put("password_salt", ps)
            put("recovery_hash", hash(recovery, rs, defaultAlgorithm, iterations))
            put("recovery_salt", rs)
            put("algorithm", defaultAlgorithm)
            put("iterations", iterations)
        }
        val id = try { db.writableDatabase.insertOrThrow("accounts", null, values) }
        catch (e: SQLiteConstraintException) { throw IllegalArgumentException("An account with this email already exists on this phone.") }
        return Registration(UserAccount(id, name.trim(), normalized), recovery)
    }

    fun login(email: String, password: String): UserAccount? =
        db.readableDatabase.rawQuery(
            "SELECT id,name,email,password_hash,password_salt,algorithm,iterations FROM accounts WHERE email=?",
            arrayOf(normalize(email))).use { c ->
            if (!c.moveToFirst()) null
            else if (!equal(c.getString(3), hash(password, c.getString(4), c.getString(5), c.getInt(6)))) null
            else UserAccount(c.getLong(0), c.getString(1), c.getString(2))
        }

    fun get(id: Long): UserAccount? =
        db.readableDatabase.rawQuery("SELECT id,name,email FROM accounts WHERE id=?", arrayOf(id.toString())).use {
            if (it.moveToFirst()) UserAccount(it.getLong(0), it.getString(1), it.getString(2)) else null
        }

    fun changeName(id: Long, name: String) {
        db.writableDatabase.update("accounts", ContentValues().apply { put("name", name.trim()) },
            "id=?", arrayOf(id.toString()))
    }

    /** Verify the currently signed-in account before rotating its password hash and salt. */
    fun changePassword(id: Long, currentPassword: String, newPassword: String): Boolean {
        require(newPassword.length >= 8) { "Use at least 8 characters for your new password." }
        require(newPassword != currentPassword) { "Choose a different password." }
        val credential = db.readableDatabase.rawQuery(
            "SELECT password_hash,password_salt,algorithm,iterations FROM accounts WHERE id=?",
            arrayOf(id.toString())).use { c ->
            if (!c.moveToFirst()) return false
            PasswordCredential(c.getString(0), c.getString(1), c.getString(2), c.getInt(3))
        }
        if (!equal(credential.hash, hash(currentPassword, credential.salt, credential.algorithm, credential.rounds))) return false
        val newSalt = salt()
        val newHash = hash(newPassword, newSalt, credential.algorithm, credential.rounds)
        // Only password fields change: account ID, recovery code and quiz history are preserved.
        return db.writableDatabase.update("accounts", ContentValues().apply {
            put("password_hash", newHash)
            put("password_salt", newSalt)
        }, "id=? AND password_hash=? AND password_salt=?",
            arrayOf(id.toString(), credential.hash, credential.salt)) == 1
    }

    private data class PasswordCredential(val hash: String, val salt: String, val algorithm: String, val rounds: Int)

    fun resetPassword(email: String, recoveryCode: String, newPassword: String): Boolean {
        var id = -1L
        var algorithm = defaultAlgorithm
        var rounds = iterations
        db.readableDatabase.rawQuery(
            "SELECT id,recovery_hash,recovery_salt,algorithm,iterations FROM accounts WHERE email=?",
            arrayOf(normalize(email))).use { c ->
            if (!c.moveToFirst()) return false
            algorithm = c.getString(3)
            rounds = c.getInt(4)
            if (!equal(c.getString(1), hash(recoveryCode.trim().uppercase(Locale.ROOT), c.getString(2), algorithm, rounds))) return false
            id = c.getLong(0)
        }
        val ps = salt()
        return db.writableDatabase.update("accounts", ContentValues().apply {
            put("password_hash", hash(newPassword, ps, algorithm, rounds))
            put("password_salt", ps)
        }, "id=?", arrayOf(id.toString())) == 1
    }
}
