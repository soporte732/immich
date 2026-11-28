package com.immich.tv.ui.accounts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.immich.tv.data.repository.AccountRepository
import com.immich.tv.ui.theme.ImmichColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun AddAccountScreen(
    accountRepository: AccountRepository,
    onAccountAdded: () -> Unit,
    onCancel: () -> Unit
) {
    var useApiKey by remember { mutableStateOf(false) }
    var serverUrl by remember { mutableStateOf("http://") }
    var label by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val scope = rememberCoroutineScope()

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = ImmichColors.Primary,
        unfocusedBorderColor = ImmichColors.TextSecondary.copy(alpha = 0.5f),
        focusedContainerColor = ImmichColors.SurfaceElevated,
        unfocusedContainerColor = ImmichColors.Surface,
        focusedTextColor = ImmichColors.TextPrimary,
        unfocusedTextColor = ImmichColors.TextPrimary,
        focusedLabelColor = ImmichColors.Primary,
        unfocusedLabelColor = ImmichColors.TextSecondary,
        focusedPlaceholderColor = ImmichColors.TextSecondary.copy(alpha = 0.7f),
        unfocusedPlaceholderColor = ImmichColors.TextSecondary.copy(alpha = 0.7f),
        cursorColor = ImmichColors.Primary
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ImmichColors.Background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 80.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Conectar cuenta de Immich",
            color = ImmichColors.TextPrimary,
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(16.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (!useApiKey) {
                Button(onClick = { useApiKey = false }) { Text("Email y Contraseña") }
                OutlinedButton(onClick = { useApiKey = true }) { Text("API Key") }
            } else {
                OutlinedButton(onClick = { useApiKey = false }) { Text("Email y Contraseña") }
                Button(onClick = { useApiKey = true }) { Text("API Key") }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        Column(
            modifier = Modifier.width(560.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "URL del servidor",
                    color = ImmichColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                )
                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = { serverUrl = it },
                    placeholder = {
                        Text(
                            text = "ej. http://192.168.1.50:2283",
                            color = ImmichColors.TextSecondary
                        )
                    },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Nombre del perfil (opcional)",
                    color = ImmichColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                )
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    placeholder = {
                        Text(
                            text = "ej. Casa / Personal",
                            color = ImmichColors.TextSecondary
                        )
                    },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (!useApiKey) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Correo electrónico (Email)",
                        color = ImmichColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        placeholder = {
                            Text(
                                text = "tu@correo.com",
                                color = ImmichColors.TextSecondary
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Contraseña",
                        color = ImmichColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        placeholder = {
                            Text(
                                text = "••••••••",
                                color = ImmichColors.TextSecondary
                            )
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Immich API Key",
                        color = ImmichColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        placeholder = {
                            Text(
                                text = "Pega tu API Key de Immich",
                                color = ImmichColors.TextSecondary
                            )
                        },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (errorMessage != null) {
                Text(
                    text = errorMessage ?: "",
                    color = ImmichColors.Danger,
                    fontSize = 14.sp
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        color = ImmichColors.Primary,
                        modifier = Modifier.height(28.dp).width(28.dp)
                    )
                }
                OutlinedButton(
                    onClick = onCancel,
                    enabled = !isLoading
                ) {
                    Text("Cancelar")
                }
                Button(
                    onClick = {
                        if (serverUrl.isBlank() || serverUrl == "http://") {
                            errorMessage = "Ingresa la URL de tu servidor Immich."
                            return@Button
                        }
                        errorMessage = null
                        isLoading = true
                        scope.launch {
                            val result = if (useApiKey) {
                                accountRepository.addAccountWithApiKey(
                                    serverUrl = serverUrl,
                                    apiKey = apiKey,
                                    customLabel = label
                                )
                            } else {
                                accountRepository.addAccountWithPassword(
                                    serverUrl = serverUrl,
                                    email = email,
                                    password = password,
                                    customLabel = label
                                )
                            }
                            isLoading = false
                            result.onSuccess {
                                onAccountAdded()
                            }.onFailure { err ->
                                errorMessage = "Error de conexión: ${err.localizedMessage ?: "verifica URL y credenciales"}"
                            }
                        }
                    },
                    enabled = !isLoading
                ) {
                    Text("Conectar")
                }
            }
        }
    }
}
