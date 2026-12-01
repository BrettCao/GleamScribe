package com.tianshu.miaoji

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ServiceSettingsPage(
    store: ServiceSettingsStore,
    saved: ServiceSettings,
    scope: CoroutineScope,
    onSaved: (ServiceSettings) -> Unit,
) {
    var url by remember(saved) { mutableStateOf(saved.backendUrl) }
    var apiKey by remember(saved) { mutableStateOf("") }
    var clearKey by remember(saved) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    val changedServer = runCatching { ServiceSettingsStore.normalizeBackendUrl(url) }.getOrNull() != saved.backendUrl
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = url,
            onValueChange = { url = it; error = ""; status = "" },
            label = { Text("后端地址") },
            placeholder = { Text("https://notes.example.com") },
            supportingText = { Text("账号、云端配置和语音转写使用此服务。") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            singleLine = true,
            enabled = !saving,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it; clearKey = false; error = ""; status = "" },
            label = { Text("火山语音 API Key") },
            supportingText = {
                Text(when {
                    saved.hasVolcKey && changedServer -> "更换后端会清除旧密钥。可在这里填写新密钥。"
                    clearKey -> "保存后将移除本机密钥，并使用后端配置。"
                    saved.hasVolcKey -> "已保存本机密钥。填写新密钥可替换。"
                    else -> "选填。留空时使用后端配置的密钥。"
                })
            },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true,
            enabled = !saving,
            modifier = Modifier.fillMaxWidth(),
        )
        Text("转写时，所填密钥会发送给上方配置的后端。请使用你信任的服务。", style = MaterialTheme.typography.bodySmall)
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        if (status.isNotEmpty()) Text(status)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !saving, onClick = {
                saving = true
                error = ""
                status = ""
                val draftUrl = url
                val draftKey = apiKey
                val removeKey = clearKey
                scope.launch {
                    val result = withContext(Dispatchers.IO) { runCatching { store.save(draftUrl, draftKey, removeKey) } }
                    saving = false
                    result.onSuccess {
                        url = it.backendUrl
                        apiKey = ""
                        clearKey = false
                        onSaved(it)
                        status = "服务配置已保存"
                    }.onFailure {
                        error = if (it is IllegalArgumentException || it is IllegalStateException) {
                            it.message ?: "服务配置保存失败"
                        } else "服务配置保存失败"
                    }
                }
            }) { Text(if (saving) "保存中…" else "保存") }
            if (saved.hasVolcKey && !changedServer) {
                TextButton(enabled = !saving, onClick = { apiKey = ""; clearKey = !clearKey; error = ""; status = "" }) {
                    Text(if (clearKey) "撤销移除" else "移除本机密钥")
                }
            }
        }
    }
}
