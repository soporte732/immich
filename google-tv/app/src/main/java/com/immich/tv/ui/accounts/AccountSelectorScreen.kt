package com.immich.tv.ui.accounts

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Card
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.immich.tv.domain.model.AccountProfile
import com.immich.tv.ui.theme.ImmichColors
import kotlinx.coroutines.delay

private sealed interface PinPromptState {
    data class Unlock(val account: AccountProfile, val error: String? = null) : PinPromptState
    data class VerifyBeforeEdit(val account: AccountProfile, val error: String? = null) : PinPromptState
    data class SetNewPin(val account: AccountProfile) : PinPromptState
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun AccountSelectorScreen(
    accounts: List<AccountProfile>,
    onSelectAccount: (AccountProfile) -> Unit,
    onAddAccount: () -> Unit,
    onDeleteAccount: (AccountProfile) -> Unit,
    onVerifyPin: (AccountProfile, String) -> Boolean,
    onSetAccountPin: (AccountProfile, String?) -> Unit,
    onToggleHidden: (AccountProfile, Boolean) -> Unit
) {
    var pinPrompt by remember { mutableStateOf<PinPromptState?>(null) }
    var showingHidden by remember { mutableStateOf(false) }

    BackHandler(enabled = showingHidden) {
        showingHidden = false
    }

    val displayedAccounts = remember(accounts, showingHidden) {
        if (showingHidden) {
            accounts.filter { it.isHidden }
        } else {
            accounts.filterNot { it.isHidden }
        }
    }

    val firstItemFocus = remember { FocusRequester() }

    LaunchedEffect(showingHidden, displayedAccounts.firstOrNull()?.id, pinPrompt == null) {
        if (pinPrompt == null) {
            delay(100)
            runCatching { firstItemFocus.requestFocus() }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(ImmichColors.BackgroundAccent, ImmichColors.Background)
                    )
                )
                .padding(horizontal = 56.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = "Immich TV",
                color = ImmichColors.Primary,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = when {
                    showingHidden && displayedAccounts.isEmpty() -> "Sin perfiles adicionales"
                    showingHidden -> "Perfiles"
                    displayedAccounts.isEmpty() -> "Conecta tu primera cuenta"
                    else -> "¿Qué cuenta quieres ver?"
                },
                color = ImmichColors.TextPrimary,
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(40.dp))

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                itemsIndexed(displayedAccounts, key = { _, acc -> acc.id }) { index, account ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val cardModifier = if (index == 0) {
                            Modifier
                                .width(230.dp)
                                .height(220.dp)
                                .focusRequester(firstItemFocus)
                        } else {
                            Modifier
                                .width(230.dp)
                                .height(220.dp)
                        }
                        Card(
                            onClick = {
                                if (account.hasPin) {
                                    pinPrompt = PinPromptState.Unlock(account)
                                } else {
                                    onSelectAccount(account)
                                }
                            },
                            modifier = cardModifier
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(ImmichColors.Surface)
                                    .border(1.dp, ImmichColors.Border, RoundedCornerShape(16.dp))
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(84.dp)
                                        .clip(CircleShape)
                                        .background(Color(account.accentColorHex).copy(alpha = 0.18f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(68.dp)
                                            .clip(CircleShape)
                                            .background(Color(account.accentColorHex)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = account.displayName.take(1).uppercase(),
                                            color = Color.White,
                                            fontSize = 30.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(16.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (account.hasPin) {
                                        Icon(
                                            imageVector = Icons.Default.Lock,
                                            contentDescription = "Protegido con PIN",
                                            tint = ImmichColors.Secondary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Text(
                                        text = account.displayName,
                                        color = ImmichColors.TextPrimary,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = account.email.ifBlank { account.serverUrl },
                                    color = ImmichColors.TextSecondary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = account.serverUrl,
                                    color = ImmichColors.TextSecondary.copy(alpha = 0.7f),
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = {
                                    pinPrompt = if (account.hasPin) {
                                        PinPromptState.VerifyBeforeEdit(account)
                                    } else {
                                        PinPromptState.SetNewPin(account)
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = if (account.hasPin) Icons.Default.Lock else Icons.Default.LockOpen,
                                    contentDescription = "Configurar PIN",
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(text = "PIN", fontSize = 11.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    onToggleHidden(account, !account.isHidden)
                                }
                            ) {
                                Icon(
                                    imageVector = if (account.isHidden) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                    contentDescription = if (account.isHidden) "Mostrar al inicio" else "Quitar del inicio",
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            OutlinedButton(onClick = { onDeleteAccount(account) }) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "Eliminar cuenta",
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                }

                item {
                    val addCardModifier = if (displayedAccounts.isEmpty()) {
                        Modifier
                            .width(230.dp)
                            .height(220.dp)
                            .focusRequester(firstItemFocus)
                    } else {
                        Modifier
                            .width(230.dp)
                            .height(220.dp)
                    }
                    Card(
                        onClick = onAddAccount,
                        modifier = addCardModifier
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(ImmichColors.SurfaceElevated)
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(76.dp)
                                    .clip(CircleShape)
                                    .background(ImmichColors.Primary.copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = "Agregar cuenta",
                                    tint = ImmichColors.Primary,
                                    modifier = Modifier.size(38.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = "Agregar cuenta",
                                color = ImmichColors.TextPrimary,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "QR, Email o API Key",
                                color = ImmichColors.TextSecondary,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }

        // Botón discreto en la parte baja: icono de Info para acceder a cuentas ocultas, o Volver
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(horizontal = 36.dp, vertical = 24.dp)
        ) {
            if (!showingHidden) {
                OutlinedButton(onClick = { showingHidden = true }) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = "Información",
                        tint = ImmichColors.TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else {
                OutlinedButton(onClick = { showingHidden = false }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Volver",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = "Volver", fontSize = 13.sp)
                }
            }
        }

        when (val prompt = pinPrompt) {
            is PinPromptState.Unlock -> {
                PinDialog(
                    title = "PIN de ${prompt.account.displayName}",
                    subtitle = "Ingresa tu PIN de 4 dígitos para entrar",
                    errorMessage = prompt.error,
                    onPinComplete = { code ->
                        if (onVerifyPin(prompt.account, code)) {
                            pinPrompt = null
                            onSelectAccount(prompt.account)
                        } else {
                            pinPrompt = prompt.copy(error = "PIN incorrecto. Intenta de nuevo.")
                        }
                    },
                    onDismiss = { pinPrompt = null }
                )
            }

            is PinPromptState.VerifyBeforeEdit -> {
                PinDialog(
                    title = "PIN actual de ${prompt.account.displayName}",
                    subtitle = "Ingresa el PIN actual para cambiarlo o quitarlo",
                    errorMessage = prompt.error,
                    onPinComplete = { code ->
                        if (onVerifyPin(prompt.account, code)) {
                            pinPrompt = PinPromptState.SetNewPin(prompt.account)
                        } else {
                            pinPrompt = prompt.copy(error = "PIN incorrecto.")
                        }
                    },
                    onDismiss = { pinPrompt = null }
                )
            }

            is PinPromptState.SetNewPin -> {
                PinDialog(
                    title = "Nuevo PIN para ${prompt.account.displayName}",
                    subtitle = "Elige un PIN de 4 dígitos",
                    showRemovePinOption = prompt.account.hasPin,
                    onPinComplete = { code ->
                        onSetAccountPin(prompt.account, code)
                        pinPrompt = null
                    },
                    onRemovePin = {
                        onSetAccountPin(prompt.account, null)
                        pinPrompt = null
                    },
                    onDismiss = { pinPrompt = null }
                )
            }

            null -> Unit
        }
    }
}
