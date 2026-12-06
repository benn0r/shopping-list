package ch.benn0r.shoppinglist.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import ch.benn0r.shoppinglist.model.AppStateSnapshot
import ch.benn0r.shoppinglist.model.ProviderKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Passwords, API keys and the Cloud session token, kept out of the JSON file. */
interface CredentialVault {
    fun read(provider: ProviderKind): String
    fun write(provider: ProviderKind, value: String)
}

/** Encrypted with a key in the Android Keystore, like the Apple app's Keychain entries. */
class EncryptedCredentialVault(context: Context) : CredentialVault {
    private val preferences: SharedPreferences by lazy {
        val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context, "provider-credentials", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    override fun read(provider: ProviderKind): String = preferences.getString(provider.name, "") ?: ""

    override fun write(provider: ProviderKind, value: String) {
        preferences.edit().apply {
            if (value.isEmpty()) remove(provider.name) else putString(provider.name, value)
        }.apply()
    }
}

class MemoryCredentialVault : CredentialVault {
    private val values = mutableMapOf<ProviderKind, String>()
    override fun read(provider: ProviderKind) = values[provider] ?: ""
    override fun write(provider: ProviderKind, value: String) {
        values[provider] = value
    }
}

/** Writes the state atomically (temporary file, then rename) and secrets only when they change. */
class StatePersistence(private val vault: CredentialVault) {
    private val mutex = Mutex()
    private val storedSecrets = mutableMapOf<ProviderKind, String>()

    suspend fun write(snapshot: AppStateSnapshot, secrets: Map<ProviderKind, String>, file: File) =
        mutex.withLock {
            withContext(Dispatchers.IO) {
                for ((provider, secret) in secrets) {
                    if (storedSecrets[provider] != secret) {
                        vault.write(provider, secret)
                        storedSecrets[provider] = secret
                    }
                }
                file.parentFile?.mkdirs()
                val temporary = File(file.parentFile, "${file.name}.tmp")
                temporary.writeText(Providers.json.encodeToString(AppStateSnapshot.serializer(), snapshot))
                if (!temporary.renameTo(file)) {
                    file.delete()
                    temporary.renameTo(file)
                }
            }
        }
}
