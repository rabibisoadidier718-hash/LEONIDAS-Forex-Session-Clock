package com.leonidas.forexsession

import android.content.SharedPreferences
import android.util.Base64
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Code PIN : seul un condensé salé est conservé. Verrouille l'écran, ne chiffre pas les données. */
object Pin {
    fun isSet(prefs: SharedPreferences): Boolean = prefs.getString("pin_hash", null) != null

    fun set(prefs: SharedPreferences, pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs.edit()
            .putString("pin_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("pin_hash", hash(pin, salt))
            .apply()
    }

    fun check(prefs: SharedPreferences, pin: String): Boolean {
        val salt = prefs.getString("pin_salt", null) ?: return false
        return pin.isNotEmpty() &&
            hash(pin, Base64.decode(salt, Base64.NO_WRAP)) == prefs.getString("pin_hash", null)
    }

    fun clear(prefs: SharedPreferences) {
        prefs.edit().remove("pin_hash").remove("pin_salt").apply()
    }

    private fun hash(pin: String, salt: ByteArray): String {
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
            .generateSecret(PBEKeySpec(pin.toCharArray(), salt, 20000, 160))
        return Base64.encodeToString(key.encoded, Base64.NO_WRAP)
    }
}
