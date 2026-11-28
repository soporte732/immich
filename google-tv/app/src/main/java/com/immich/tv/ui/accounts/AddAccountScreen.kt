package com.immich.tv.ui.accounts

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.immich.tv.data.remote.PairingSessionInfo
import com.immich.tv.data.remote.QrPairingServer
import com.immich.tv.data.repository.AccountRepository
import com.immich.tv.ui.theme.ImmichColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class LoginMode {
    QR,
    PASSWORD,
    API_KEY
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun AddAccountScreen(
    accountRepository: AccountRepository,
    onAccountAdded: () -> Unit,
    onCancel: () -> Unit
) {
    val knownServers = remember { accountRepository.getKnownServerUrls() }

    var mode by remember { mutableStateOf(LoginMode.QR) }
    var serverUrl by remember { mutableStateOf(knownServers.firstOrNull() ?: "http://") }
    var label by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var isHidden by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var qrRefreshKey by remember { mutableIntStateOf(0) }
    var qrSession by remember { mutableStateOf<PairingSessionInfo?>(null) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var qrStatusMessage by remember { mutableStateOf<String?>(null) }
    var qrError by remember { mutableStateOf<String?>(null) }

    val scope = rememberCoroutineScope()

    DisposableEffect(mode, qrRefreshKey) {
        if (mode != LoginMode.QR) {
            qrSession = null
            qrBitmap = null
            qrError = null
            onDispose { }
        } else {
            qrError = null
            qrStatusMessage = "Esperando conexión desde tu celular..."
            val server = QrPairingServer(
                knownServers = knownServers,
                onSubmit = { payload ->
                    withContext(Dispatchers.Main) {
                        qrStatusMessage = "Validando credenciales con Immich..."
                    }
                    val result = if (payload.mode == "password") {
                        accountRepository.addAccountWithPassword(
                            serverUrl = payload.serverUrl,
                            email = payload.email,
                            password = payload.password,
                            customLabel = payload.label,
                            pin = payload.pin,
                            isHidden = payload.isHidden
                        )
                    } else {
                        accountRepository.addAccountWithApiKey(
                            serverUrl = payload.serverUrl,
                            apiKey = payload.apiKey,
                            customLabel = payload.label,
                            pin = payload.pin,
                            isHidden = payload.isHidden
                        )
                    }
                    withContext(Dispatchers.Main) {
                        result.onSuccess {
                            qrStatusMessage = "¡Cuenta conectada!"
                            onAccountAdded()
                        }.onFailure { err ->
                            qrStatusMessage = "Error: ${err.localizedMessage ?: "verifica tus datos e intenta de nuevo en tu celular"}"
                        }
                    }
                    result
                }
            )
            server.start(scope).onSuccess { info ->
                qrSession = info
                qrBitmap = QrCodeGenerator.generateBitmap(info.pairingUrl, 512)
            }.onFailure { err ->
                qrSession = null
                qrBitmap = null
                qrError = err.localizedMessage ?: "No se pudo iniciar el servidor QR local."
            }

            onDispose {
                server.stop()
            }
        }
    }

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
            .padding(horizontal = 64.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Conectar cuenta de Immich",
            color = ImmichColors.TextPrimary,
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(16.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ModeTabButton(
                label = "Código QR (Rápido)",
                selected = mode == LoginMode.QR,
                onClick = {
                    mode = LoginMode.QR
                    errorMessage = null
                }
            )
            ModeTabButton(
                label = "API Key",
                selected = mode == LoginMode.API_KEY,
                onClick = {
                    mode = LoginMode.API_KEY
                    errorMessage = null
                }
            )
            ModeTabButton(
                label = "Email y Contraseña",
                selected = mode == LoginMode.PASSWORD,
                onClick = {
                    mode = LoginMode.PASSWORD
                    errorMessage = null
                }
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        if (mode == LoginMode.QR) {
            Row(
                modifier = Modifier.width(760.dp),
                horizontalArrangement = Arrangement.spacedBy(32.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(264.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.White),
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = qrBitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Código QR para conectar cuenta",
                            modifier = Modifier.size(240.dp)
                        )
                    } else if (qrError != null) {
                        Text(
                            text = "Sin QR",
                            color = Color.Black,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    } else {
                        CircularProgressIndicator(color = ImmichColors.Primary)
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Inicia sesión desde tu celular",
                        color = ImmichColors.TextPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "1. Conecta tu celular a la misma red Wi-Fi que esta TV.",
                        color = ImmichColors.TextSecondary,
                        fontSize = 15.sp
                    )
                    Text(
                        text = "2. Escanea el código QR con la cámara de tu teléfono.",
                        color = ImmichColors.TextSecondary,
                        fontSize = 15.sp
                    )
                    Text(
                        text = "3. Pega tu API Key de solo lectura (o Email y Contraseña) y presiona Conectar TV.",
                        color = ImmichColors.TextSecondary,
                        fontSize = 15.sp
                    )

                    val info = qrSession
                    if (info != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Red local: http://${info.localIp}:${info.port} (expira en 5 min)",
                            color = ImmichColors.Secondary,
                            fontSize = 13.sp
                        )
                    }

                    if (qrError != null) {
                        Text(
                            text = qrError ?: "",
                            color = ImmichColors.Danger,
                            fontSize = 14.sp
                        )
                    } else if (qrStatusMessage != null) {
                        Text(
                            text = qrStatusMessage ?: "",
                            color = ImmichColors.Success,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { qrRefreshKey++ }) {
                            Text("Regenerar QR")
                        }
                        OutlinedButton(onClick = onCancel) {
                            Text("Cancelar")
                        }
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier.width(580.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (knownServers.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Servidores guardados",
                            color = ImmichColors.TextSecondary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(knownServers) { savedUrl ->
                                OutlinedButton(onClick = { serverUrl = savedUrl }) {
                                    Text(text = savedUrl, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }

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
                                text = "ej. http://192.168.0.150:2283",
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

                if (mode == LoginMode.PASSWORD) {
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
                            text = "Immich API Key (solo lectura recomendado)",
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

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "PIN del perfil (opcional, 4 dígitos)",
                        color = ImmichColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { input ->
                            pin = input.filter { it.isDigit() }.take(4)
                        },
                        placeholder = {
                            Text(
                                text = "Déjalo vacío si no quieres PIN",
                                color = ImmichColors.TextSecondary
                            )
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Visibilidad al iniciar",
                        color = ImmichColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                    if (isHidden) {
                        Button(onClick = { isHidden = false }) {
                            Text("Cuenta oculta: SÍ")
                        }
                    } else {
                        OutlinedButton(onClick = { isHidden = true }) {
                            Text("Cuenta oculta: NO")
                        }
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
                            if (pin.isNotEmpty() && pin.length != 4) {
                                errorMessage = "El PIN debe tener exactamente 4 dígitos."
                                return@Button
                            }
                            errorMessage = null
                            isLoading = true
                            scope.launch {
                                val result = if (mode == LoginMode.API_KEY) {
                                    accountRepository.addAccountWithApiKey(
                                        serverUrl = serverUrl,
                                        apiKey = apiKey,
                                        customLabel = label,
                                        pin = pin,
                                        isHidden = isHidden
                                    )
                                } else {
                                    accountRepository.addAccountWithPassword(
                                        serverUrl = serverUrl,
                                        email = email,
                                        password = password,
                                        customLabel = label,
                                        pin = pin,
                                        isHidden = isHidden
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
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ModeTabButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    if (selected) {
        Button(onClick = onClick) { Text(label) }
    } else {
        OutlinedButton(onClick = onClick) { Text(label) }
    }
}
