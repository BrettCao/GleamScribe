package com.tianshu.miaoji

import android.content.Context
import android.security.NetworkSecurityPolicy
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import java.net.URI
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class ServiceSettings(val backendUrl: String, val hasVolcKey: Boolean)

internal class ServiceSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("service_settings_v1", Context.MODE_PRIVATE)

    fun load(): ServiceSettings = synchronized(lock) {
        ServiceSettings(prefs.getString("backend_url", "").orEmpty(), prefs.contains("volc_key"))
    }

    fun save(rawUrl: String, rawKey: String, clearKey: Boolean): ServiceSettings = synchronized(lock) {
        val url = normalizeBackendUrl(rawUrl)
        val apiKey = rawKey.trim()
        require(apiKey.length <= 512 && apiKey.all { it in '!'..'~' }) { "火山 API Key 格式无效" }
        require(url.isNotEmpty() || apiKey.isEmpty()) { "保存火山 API Key 前请填写后端地址" }
        val previous = load()
        val edit = prefs.edit().putString("backend_url", url)
        if (apiKey.isNotEmpty()) {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            cipher.updateAAD(url.toByteArray(Charsets.UTF_8))
            val data = cipher.doFinal(apiKey.toByteArray(Charsets.UTF_8))
            edit.putString("volc_key", JSONObject().put("iv", encode(cipher.iv)).put("data", encode(data)).toString())
        } else if (clearKey || previous.backendUrl != url) {
            edit.remove("volc_key")
        }
        check(edit.commit()) { "服务配置保存失败" }
        load()
    }

    fun volcApiKey(backendUrl: String): String = synchronized(lock) {
        check(backendUrl == load().backendUrl) { "后端地址已更改，请重试转写" }
        val encrypted = prefs.getString("volc_key", null) ?: return@synchronized ""
        runCatching {
            val saved = JSONObject(encrypted)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(saved.getString("iv"), Base64.NO_WRAP)))
            cipher.updateAAD(backendUrl.toByteArray(Charsets.UTF_8))
            String(cipher.doFinal(Base64.decode(saved.getString("data"), Base64.NO_WRAP)), Charsets.UTF_8)
        }.getOrElse { throw IllegalStateException("无法读取火山 API Key，请在服务配置中重新填写", it) }
    }

    private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return store.getKey(keyAlias, null) as? SecretKey
            ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build())
            }.generateKey()
    }

    companion object {
        private val lock = Any()
        private const val keyAlias = "shiguang.services.volc.v1"

        fun normalizeBackendUrl(raw: String): String {
            val value = raw.trim()
            if (value.isEmpty()) return ""
            val uri = runCatching { URI(value) }.getOrNull()
            val url = value.toHttpUrlOrNull()
            require(uri != null && url != null && uri.rawAuthority != null && uri.rawUserInfo == null &&
                (uri.rawPath.isEmpty() || uri.rawPath == "/") && uri.rawQuery == null && uri.rawFragment == null) {
                "请填写后端根地址，例如 https://notes.example.com"
            }
            require(url.isHttps || url.host in setOf("localhost", "127.0.0.1") &&
                NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted(url.host)) {
                "后端地址必须使用 HTTPS"
            }
            return url.toString().removeSuffix("/")
        }
    }
}
